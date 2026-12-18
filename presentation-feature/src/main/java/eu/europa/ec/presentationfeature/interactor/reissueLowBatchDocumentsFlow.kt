package eu.europa.ec.presentationfeature.interactor

import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.corelogic.controller.WalletCorePresentationController
import eu.europa.ec.corelogic.model.DisclosedDocumentDomain
import eu.europa.ec.corelogic.model.isPid
import eu.europa.ec.corelogic.model.toDocumentIdentifier
import eu.europa.ec.eudi.wallet.document.DocumentId
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import org.sprind.wallet.corelogic.controller.ReissuanceTracker
import org.sprind.wallet.corelogic.controller.ReissueDocumentPartialState
import org.sprind.wallet.corelogic.model.PID_REISSUE_BEFORE_EXPIRY
import org.sprind.wallet.corelogic.model.expiresBefore
import org.sprind.wallet.corelogic.model.isReissuablePid
import kotlin.time.Clock
import kotlin.time.Duration

private const val REISSUE_FLOW_LOG_TAG = "reissueLowBatch"

// Keeps the association between a failing document and its reissuance error
private data class DocumentIdToFailure(
    val documentId: DocumentId,
    val failure: ReissueDocumentPartialState.Failure,
)

// Used to collect the attempted documents and failures during reissuance
private class ReissuanceProcessStates(
    val attempted: MutableSet<DocumentId> = mutableSetOf(),
    val failures: MutableList<DocumentIdToFailure> = mutableListOf()
)

private fun selectDocumentsToReissue(
    disclosedDocuments: List<DisclosedDocumentDomain>,
    walletCoreDocumentsController: WalletCoreDocumentsController,
): Flow<IssuedDocument> = flow {
    if (disclosedDocuments.isEmpty())
        return@flow

    val issuedDocumentsById = walletCoreDocumentsController
        .getAllIssuedDocuments().associateBy { it.id }

    val issuedDisclosedDocument = disclosedDocuments
        .mapNotNull { issuedDocumentsById[it.documentId] }

    // Emit all low batch, eligible for re-issuance, non-PID documents
    emitAll(
        issuedDisclosedDocument
            .asFlow()
            .filter {
                it.hasLowBatch() && it.isEligibleForReissue() && !it.toDocumentIdentifier().isPid
            }
    )

    // Stop here is no PID was disclosed
    if (issuedDisclosedDocument.none { it.toDocumentIdentifier().isPid }) {
        return@flow
    }

    val pids = issuedDocumentsById.values.filter { it.toDocumentIdentifier().isPid }
    val expiryThreshold = Clock.System.now() + PID_REISSUE_BEFORE_EXPIRY
    if (pids.none { it.hasLowBatch() || it.expiresBefore(expiryThreshold) }) {
        return@flow
    }

    emitAll(pids.asFlow())
}

private fun WalletCoreDocumentsController.reissueZippingWithId(document: IssuedDocument) =
    this.reissueDocument(document).map { document.id to it }

/**
 * Evaluates the just-presented documents and reissues any whose one-time-use batch has fallen to
 * [eu.europa.ec.corelogic.model.DocumentIdentifier.minAvailableCredentials] or fewer.
 *
 * A PID is the exception: its two formats are refreshed as a unit, also when they expire within
 * [PID_REISSUE_BEFORE_EXPIRY].
 *
 * Shared by both presentation interactors because the flow completes on different screens depending
 * on the credential's secure area: PID presentations (RWSCA/PIN, no device auth) finish on the
 * request screen, while presentations needing an Android Keystore unlock finish on the loading
 * screen. Both must be able to trigger the refresh while the rWSCA PIN session is still open.
 */
internal fun reissueLowBatchDocumentsFlow(
    walletCorePresentationController: WalletCorePresentationController,
    walletCoreDocumentsController: WalletCoreDocumentsController,
    reissuanceTracker: ReissuanceTracker,
    logController: LogController,
): Flow<PresentationLoadingReissuePartialState> =
    reissueDocumentsFlow(
        documents = selectDocumentsToReissue(
            walletCorePresentationController.disclosedDocuments.orEmpty(),
            walletCoreDocumentsController
        ),
        walletCoreDocumentsController = walletCoreDocumentsController,
        reissuanceTracker = reissuanceTracker,
        logController = logController,
        onReissued = { oldId, newIds ->
            walletCorePresentationController.replaceDisclosedDocumentId(oldId, newIds, logController)
        },
    )

/**
 * Re-issues every PID the wallet holds, both formats as a unit, before a presentation that found
 * them expired or used up (spec 22, steps 014 and 017). Needs the rWSCA PIN session.
 */
internal fun reissuePidsFlow(
    walletCoreDocumentsController: WalletCoreDocumentsController,
    reissuanceTracker: ReissuanceTracker,
    logController: LogController,
): Flow<PresentationLoadingReissuePartialState> =
    reissueDocumentsFlow(
        documents = flow {
            emitAll(walletCoreDocumentsController.getAllIssuedDocuments().filter { it.isReissuablePid }.asFlow())
        },
        walletCoreDocumentsController = walletCoreDocumentsController,
        reissuanceTracker = reissuanceTracker,
        logController = logController,
        onReissued = { _, _ -> },
    )

private fun reissueDocumentsFlow(
    documents: Flow<IssuedDocument>,
    walletCoreDocumentsController: WalletCoreDocumentsController,
    reissuanceTracker: ReissuanceTracker,
    logController: LogController,
    onReissued: (oldId: DocumentId, newIds: List<DocumentId>) -> Unit,
): Flow<PresentationLoadingReissuePartialState> =
    flow {
        // Also covers the gaps before and between the documents' own re-issuances.
        val refresh = reissuanceTracker.begin()
        try {
            emitAll(reissueEach(documents, walletCoreDocumentsController, logController, onReissued))
        } finally {
            reissuanceTracker.end(refresh)
        }
    }

private fun reissueEach(
    documents: Flow<IssuedDocument>,
    walletCoreDocumentsController: WalletCoreDocumentsController,
    logController: LogController,
    onReissued: (oldId: DocumentId, newIds: List<DocumentId>) -> Unit,
): Flow<PresentationLoadingReissuePartialState> =
    flow {
        val states = documents
            .flatMapConcat(walletCoreDocumentsController::reissueZippingWithId)
            .onEach { (documentId, partialState) ->
                when (partialState) {
                    is ReissueDocumentPartialState.InProgress -> {
                        logController.d(REISSUE_FLOW_LOG_TAG) { "Re-issuing ${documentId}" }
                    }

                    is ReissueDocumentPartialState.Success -> {
                        logController.d(REISSUE_FLOW_LOG_TAG) { "Re-issued ${documentId}" }
                        onReissued(documentId, partialState.documentIds)
                    }

                    is ReissueDocumentPartialState.UserAuthRequired -> emit(
                        PresentationLoadingReissuePartialState.UserAuthenticationRequired(
                            crypto = partialState.crypto,
                            resultHandler = partialState.resultHandler
                        )
                    )

                    else -> Unit
                }
            }
            .fold(ReissuanceProcessStates()) { states, value ->
                val (documentId, state) = value
                // Every emission means the document was selected and attempted.
                // Success is expected unless something failed.
                states.attempted.add(documentId)
                if (state is ReissueDocumentPartialState.Failure) {
                    states.failures.add(
                        DocumentIdToFailure(
                            documentId = documentId,
                            failure = state
                        )
                    )
                }
                states
            }

        when {
            states.failures.isNotEmpty() -> {
                val error = states.failures.joinToString(separator = "; ") {
                    "${it.documentId}: ${it.failure.errorMessage}"
                }
                emit(
                    PresentationLoadingReissuePartialState.Failure(
                        error = error,
                        refreshRejected = states.failures.any { it.failure.refreshRejected },
                    )
                )
            }

            states.attempted.isNotEmpty() -> {
                emit(PresentationLoadingReissuePartialState.Success)
            }

            else -> {
                emit(PresentationLoadingReissuePartialState.NotNeeded)
            }
        }
    }

// Re-issuance stores a new document and deletes the old one; the success screen looks documents up by these ids.
private fun WalletCorePresentationController.replaceDisclosedDocumentId(
    oldId: DocumentId,
    newIds: List<DocumentId>,
    logController: LogController,
) {
    val newId = newIds.singleOrNull()
    if (newId == null) {
        logController.w(REISSUE_FLOW_LOG_TAG) {
            "Re-issuing $oldId returned ${newIds.size} documents instead of one; disclosed id left as is"
        }
        return
    }
    val documents = disclosedDocuments
    if (documents == null) {
        logController.w(REISSUE_FLOW_LOG_TAG) { "No disclosed documents to point at the re-issued $oldId" }
        return
    }
    documents.indices
        .filter { documents[it].documentId == oldId }
        .forEach { documents[it] = documents[it].copy(documentId = newId) }
}

private fun IssuedDocument.isEligibleForReissue(): Boolean =
    toDocumentIdentifier().eligibleForReissue

private suspend fun IssuedDocument.hasLowBatch(): Boolean =
    credentialsCount() <= toDocumentIdentifier().minAvailableCredentials

/** Why a re-issuance did not complete. */
internal data class ReissueFailure(
    val message: String,
    /** The issuer refused the refresh token; retrying cannot help. */
    val refreshRejected: Boolean = false,
)

/**
 * Collects this re-issuance flow within [timeout]. Finding nothing to re-issue counts as success
 * unless [nothingToReissueIsFailure].
 *
 * @return why it failed or timed out, or `null` if it succeeded
 */
internal suspend fun Flow<PresentationLoadingReissuePartialState>.awaitReissue(
    label: String,
    logController: LogController,
    genericErrorMessage: String,
    timeout: Duration = REISSUE_TIMEOUT,
    nothingToReissueIsFailure: Boolean = false,
): ReissueFailure? {
    return try {
        var failure: ReissueFailure? = null
        val completed = withTimeoutOrNull(timeout) {
            collect { state ->
                when (state) {
                    is PresentationLoadingReissuePartialState.Failure -> {
                        failure = ReissueFailure(state.error, state.refreshRejected)
                    }

                    is PresentationLoadingReissuePartialState.UserAuthenticationRequired -> {
                        // PID reissue is authorized by the open rWSCA PIN session, so this
                        // device-biometric branch is not expected here. Cancel it rather than
                        // hang waiting for a prompt that will never be shown.
                        logController.d(REISSUE_FLOW_LOG_TAG) { "Unexpected device auth during reissue; cancelling" }
                        state.resultHandler.onAuthenticationError()
                    }

                    PresentationLoadingReissuePartialState.NotNeeded -> if (nothingToReissueIsFailure) {
                        failure = ReissueFailure("$label found nothing to re-issue")
                    }

                    PresentationLoadingReissuePartialState.Success -> Unit
                }
            }
        }

        if (completed == null) {
            ReissueFailure("$label timed out after $timeout").also {
                logController.d(REISSUE_FLOW_LOG_TAG) { it.message }
            }
        } else {
            failure?.also { logController.d(REISSUE_FLOW_LOG_TAG) { "$label failed: ${it.message}" } }
        }
    } catch (e: CancellationException) {
        // Preserve structured concurrency: never swallow cancellation of the caller's scope.
        throw e
    } catch (e: Exception) {
        ReissueFailure(e.localizedMessage ?: genericErrorMessage).also {
            logController.d(REISSUE_FLOW_LOG_TAG) { "$label threw: ${it.message}" }
        }
    }
}
