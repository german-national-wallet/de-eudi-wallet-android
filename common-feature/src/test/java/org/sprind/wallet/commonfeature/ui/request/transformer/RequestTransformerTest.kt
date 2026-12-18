/*
 * Copyright (c) 2026 European Commission
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.sprind.wallet.commonfeature.ui.request.transformer

import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.request.model.DocumentPayloadDomain
import eu.europa.ec.commonfeature.ui.request.model.ExpandedUiItem
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentClaim
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.commonfeature.ui.request.transformer.RequestTransformer
import eu.europa.ec.commonfeature.util.generateUniqueFieldId
import eu.europa.ec.corelogic.extension.toNamespacedPath
import eu.europa.ec.eudi.sdjwt.vc.ClaimPathElement
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import eu.europa.ec.eudi.wallet.document.format.DocumentData
import eu.europa.ec.eudi.wallet.document.format.DocumentFormat
import eu.europa.ec.eudi.wallet.document.format.MsoMdocClaim
import eu.europa.ec.eudi.wallet.document.format.MsoMdocData
import eu.europa.ec.eudi.wallet.document.format.MsoMdocFormat
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcClaim
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcData
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcFormat
import eu.europa.ec.eudi.wallet.document.metadata.IssuerMetadata
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.uilogic.component.ListItemTrailingContentData
import eu.europa.ec.uilogic.component.wrap.CheckboxData
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.multipaz.claim.JsonClaim
import org.multipaz.credential.Credential
import org.multipaz.document.Document
import org.multipaz.presentment.CredentialMatchSourceOpenID4VP
import org.multipaz.presentment.CredentialPresentmentSetOptionMemberMatch
import org.multipaz.request.JsonRequestedClaim
import org.multipaz.request.MdocRequestedClaim
import org.multipaz.request.RequestedClaim
import java.util.Locale

private const val PID_DOCTYPE = "eu.europa.ec.eudi.pid.1"
private const val PID_DE_NAMESPACE = "eu.europa.ec.eudi.pid.de.1"
private const val PID_VCT = "urn:eudi:pid:de:1"
private const val DOCUMENT_ID = "document-id"

class RequestTransformerTest {

    @Mock
    private lateinit var resourceProvider: ResourceProvider

    private lateinit var closeable: AutoCloseable

    private val transformer = RequestTransformer()

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(resourceProvider.getString(R.string.request_collapsed_supporting_text))
            .thenReturn("View details")
    }

    @After
    fun after() {
        closeable.close()
    }

    @Test
    fun `transformToUiItems exposes requested and total claim counts for each document`() {
        val pid = documentPayloadDomain(
            docName = "PID",
            docId = "pid-id",
            documentType = DocumentType.PID,
            requestedClaimNames = listOf("Family name", "Address"),
            requestedClaimsCount = 6,
            totalClaimsCount = 10,
        )
        val eaa = documentPayloadDomain(
            docName = "EAA",
            docId = "eaa-id",
            documentType = DocumentType.EAA,
            requestedClaimNames = listOf("Degree"),
            totalClaimsCount = 4,
        )

        val actual = transformer.transformToUiItems(
            documentsDomain = listOf(pid, eaa),
            resourceProvider = resourceProvider,
        )

        // PID
        assertEquals(2, actual.size)
        assertEquals(6, actual[0].requestedClaimsCount)
        assertEquals(10, actual[0].totalClaimsCount)
        assertEquals(2, actual[0].expandedUiItems.size)
        // EAA
        assertEquals(1, actual[1].requestedClaimsCount)
        assertEquals(4, actual[1].totalClaimsCount)
        assertEquals(1, actual[1].expandedUiItems.size)
    }

    @Test
    fun `transformToDomainItems counts requested and total disclosable leaves on the same basis`() {
        val address = sdJwtClaim(
            "address", children = listOf(sdJwtClaim("street_address"), sdJwtClaim("locality"))
        )
        val document = issuedDocument(
            format = SdJwtVcFormat(PID_VCT),
            data = mock<SdJwtVcData> {
                on { claims } doReturn listOf(
                    sdJwtClaim("family_name"),
                    sdJwtClaim("given_name"),
                    address,
                    sdJwtClaim("exp", selectivelyDisclosable = false),
                )
            },
        )
        // `address` overlaps `address.locality`; `exp` is not selectively disclosable.
        val requested = listOf(
            listOf("family_name"), listOf("address"), listOf("address", "locality"), listOf("exp"),
        ).map { JsonRequestedClaim(vctValues = listOf(PID_VCT), claimPath = jsonPath(it)) }

        val payload = transformToDomainItems(document, requested).single()

        assertEquals(3, payload.requestedClaimsCount)
        assertEquals(4, payload.totalClaimsCount)
    }

    @Test
    fun `transformToDomainItems counts mdoc data elements`() {
        val document = issuedDocument(
            format = MsoMdocFormat(PID_DOCTYPE),
            data = mock<MsoMdocData> {
                on { claims } doReturn listOf("family_name", "given_name").map {
                    MsoMdocClaim(PID_DOCTYPE, it, "value", byteArrayOf(), null)
                }
                on { nameSpaces } doReturn mapOf(PID_DOCTYPE to listOf("family_name", "given_name"))
            },
        )
        val requested = listOf(
            MdocRequestedClaim(
                docType = PID_DOCTYPE,
                namespaceName = PID_DOCTYPE,
                dataElementName = "family_name",
                intentToRetain = false,
            )
        )

        val payload = transformToDomainItems(document, requested).single()

        assertEquals(1, payload.requestedClaimsCount)
        assertEquals(2, payload.totalClaimsCount)
    }

    @Test
    fun `transformToDomainItems labels mdoc PID claims from the issuer metadata by namespace and element`() {
        val metadata = pidMetadata(
            metadataClaim(listOf(PID_DOCTYPE, "family_name"), "Family name"),
            metadataClaim(listOf(PID_DE_NAMESPACE, "birth_name"), "Birth name"),
            metadataClaim(listOf(PID_DE_NAMESPACE, "academic_title"), "Doctoral degree"),
        )

        val payload = transformToDomainItems(
            germanPidMdoc(issuerMetadata = metadata),
            germanPidRequest(),
        ).single()

        assertEquals(
            mapOf(
                "academic_title" to "Doctoral degree",
                "birth_name" to "Birth name",
                "family_name" to "Family name",
            ),
            payload.docClaimsDomain.associate { it.elementIdentifier to it.readableName },
        )
    }

    @Test
    fun `transformToDomainItems labels mdoc PID claims from issuer metadata with bare element paths`() {
        val metadata = pidMetadata(
            metadataClaim(listOf("family_name"), "Family name"),
            metadataClaim(listOf("birth_name"), "Birth name"),
            metadataClaim(listOf("academic_title"), "Doctoral degree"),
        )

        val payload = transformToDomainItems(
            germanPidMdoc(issuerMetadata = metadata),
            germanPidRequest(),
        ).single()

        assertEquals(
            mapOf(
                "academic_title" to "Doctoral degree",
                "birth_name" to "Birth name",
                "family_name" to "Family name",
            ),
            payload.docClaimsDomain.associate { it.elementIdentifier to it.readableName },
        )
    }

    @Test
    fun `transformToDomainItems prefers the namespaced metadata path and skips blank labels`() {
        whenever(resourceProvider.getString(R.string.pid_issuance_data_consent_label_title))
            .thenReturn("Doktorgrad")
        val metadata = pidMetadata(
            metadataClaim(listOf("family_name"), "Bare family name"),
            metadataClaim(listOf("birth_name"), "Bare birth name"),
            metadataClaim(listOf(PID_DOCTYPE, "family_name"), "Family name"),
            metadataClaim(listOf(PID_DE_NAMESPACE, "birth_name"), "Birth name"),
            metadataClaim(listOf(PID_DE_NAMESPACE, "academic_title"), " "),
        )

        val payload = transformToDomainItems(
            germanPidMdoc(issuerMetadata = metadata),
            germanPidRequest(),
        ).single()

        assertEquals(
            mapOf(
                "academic_title" to "Doktorgrad",
                "birth_name" to "Birth name",
                "family_name" to "Family name",
            ),
            payload.docClaimsDomain.associate { it.elementIdentifier to it.readableName },
        )
    }

    @Test
    fun `transformToDomainItems labels German mdoc PID claims from strings without issuer metadata`() {
        whenever(resourceProvider.getString(R.string.pid_issuance_data_consent_label_title))
            .thenReturn("Doktorgrad")
        whenever(resourceProvider.getString(R.string.pid_presentation_data_consent_label_birth_name))
            .thenReturn("Geburtsname")
        whenever(resourceProvider.getString(R.string.pid_presentation_data_consent_label_name))
            .thenReturn("Name")

        val payload = transformToDomainItems(germanPidMdoc(issuerMetadata = null), germanPidRequest()).single()

        assertEquals(
            mapOf(
                "academic_title" to "Doktorgrad",
                "birth_name" to "Geburtsname",
                "family_name" to "Name",
            ),
            payload.docClaimsDomain.associate { it.elementIdentifier to it.readableName },
        )
    }

    @Test
    fun `createDisclosedDocuments resolves SD-JWT claims by identity not by value`() {
        // German PID: both `address.country` and `issuing_country` render as the same country
        // code "DE". A value-based lookup would route address.country's disclosure to the
        // issuing_country path. The fix uses itemId (elementIdentifier + docId).
        //
        // transformToDomainItems sorts docClaimsDomain by readableName.lowercase(), so we
        // replicate that ordering here (issuing_country "Ausstellendes Land" sorts before
        // address.country "Land") to faithfully reproduce the original bug.
        val docId = "pid-sd-jwt-id"
        val claims = listOf(
            requestDocumentClaim(
                elementIdentifier = "address.country",
                readableName = "Land",
                value = "DE",
                path = listOf("address", "country"),
            ),
            requestDocumentClaim(
                elementIdentifier = "issuing_country",
                readableName = "Ausstellendes Land",
                value = "DE",
                path = listOf("issuing_country"),
            ),
            requestDocumentClaim(
                elementIdentifier = "family_name",
                readableName = "Familienname",
                value = "MUSTERMANN",
                path = listOf("family_name"),
            ),
        ).sortedBy { it.readableName.lowercase() }
        val payload = sdJwtPayload(docId = docId, claims = claims)

        val uiItems = transformer.transformToUiItems(
            documentsDomain = listOf(payload),
            resourceProvider = resourceProvider,
        )

        // Check every claim; all three should be selected.
        val allChecked = checkAll(uiItems.first())

        val disclosed = transformer.createDisclosedDocuments(allChecked)

        assertEquals(1, disclosed.size)
        val doc = disclosed.first()
        assertEquals(docId, doc.documentId)

        val paths = doc.disclosedClaims.map { it.toNamespacedPath() }
        assertTrue(
            "address.country disclosure must use the nested address path, got $paths",
            paths.any { it == listOf("address", "country") },
        )
        assertTrue(
            "issuing_country disclosure must use its own path, got $paths",
            paths.any { it == listOf("issuing_country") },
        )
        assertTrue(
            "family_name disclosure must use its own path, got $paths",
            paths.any { it == listOf("family_name") },
        )
        assertEquals(3, paths.size)
    }

    @Test
    fun `createDisclosedDocuments resolves only the selected claim when values collide`() {
        // Selecting only address.country must NOT produce an issuing_country disclosure,
        // even though both share the value "DE". Claims are sorted by readableName.lowercase()
        // (as transformToDomainItems does), so issuing_country sorts before address.country
        // and a value-based lookup would return issuing_country for the address.country row.
        val docId = "pid-sd-jwt-id"
        val claims = listOf(
            requestDocumentClaim(
                elementIdentifier = "address.country",
                readableName = "Land",
                value = "DE",
                path = listOf("address", "country"),
            ),
            requestDocumentClaim(
                elementIdentifier = "issuing_country",
                readableName = "Ausstellendes Land",
                value = "DE",
                path = listOf("issuing_country"),
            ),
        ).sortedBy { it.readableName.lowercase() }
        val payload = sdJwtPayload(docId = docId, claims = claims)

        val uiItems = transformer.transformToUiItems(
            documentsDomain = listOf(payload),
            resourceProvider = resourceProvider,
        )

        // Check ONLY address.country.
        val addressCountryId = generateUniqueFieldId("address.country", docId)
        val onlyAddressCountry = checkOnly(uiItems.first(), addressCountryId)

        val disclosed = transformer.createDisclosedDocuments(onlyAddressCountry)

        val paths = disclosed.first().disclosedClaims.map { it.toNamespacedPath() }
        assertEquals(1, paths.size)
        assertEquals(listOf("address", "country"), paths.single())
    }

    @Test
    fun `createDisclosedDocuments resolves MSO-MDOC claims by identity not by value`() {
        // Same value-collision scenario for the mDOC path: both `resident_country` and
        // `issuing_country` render as "DE". The emitted claim must carry the
        // elementIdentifier of the row the user actually checked.
        val docId = "pid-mdoc-id"
        val claims = listOf(
            requestDocumentClaim(
                elementIdentifier = "resident_country",
                readableName = "Wohnsitzland",
                value = "DE",
                namespace = PID_DOCTYPE,
            ),
            requestDocumentClaim(
                elementIdentifier = "issuing_country",
                readableName = "Ausstellendes Land",
                value = "DE",
                namespace = PID_DOCTYPE,
            ),
        ).sortedBy { it.readableName.lowercase() }
        val payload = DocumentPayloadDomain(
            docName = "PID",
            docId = docId,
            documentType = DocumentType.PID,
            docNamespace = PID_DOCTYPE, // MSO-MDOC
            requestedClaimsCount = claims.size,
            totalClaimsCount = claims.size,
            docClaimsDomain = claims,
        )

        val uiItems = transformer.transformToUiItems(
            documentsDomain = listOf(payload),
            resourceProvider = resourceProvider,
        )

        // Check only resident_country.
        val residentCountryId = generateUniqueFieldId("resident_country", docId)
        val onlyResidentCountry = checkOnly(uiItems.first(), residentCountryId)

        val disclosed = transformer.createDisclosedDocuments(onlyResidentCountry)

        val items = disclosed.first().disclosedClaims.filterIsInstance<MdocRequestedClaim>()
        assertEquals(1, items.size)
        assertEquals(PID_DOCTYPE, items.single().namespaceName)
        assertEquals("resident_country", items.single().dataElementName)
    }

    /**
     * OpenID4VP §6.4.1: a Credential Query without `claims` asks for a presentation carrying no
     * selectively disclosable claim. Such a document reaches the consent screen with no rows, so
     * it has none to tick - it must still be disclosed, otherwise it drops out of the presentment
     * selection and leaves the verifier's `credential_sets` unsatisfied.
     */
    @Test
    fun `createDisclosedDocuments keeps a document the verifier requested without naming claims`() {
        val docId = "diploma-id"
        val payload = DocumentPayloadDomain(
            docName = "University Diploma",
            docId = docId,
            documentType = DocumentType.EAA,
            docNamespace = null, // SD-JWT VC
            requestedClaimsCount = 0,
            totalClaimsCount = 9,
            docClaimsDomain = emptyList(),
        )

        val uiItems = transformer.transformToUiItems(
            documentsDomain = listOf(payload),
            resourceProvider = resourceProvider,
        )
        assertTrue(
            "A claimless query must not produce claim rows",
            uiItems.single().expandedUiItems.isEmpty(),
        )

        val disclosed = transformer.createDisclosedDocuments(uiItems)

        assertEquals(1, disclosed.size)
        assertEquals(docId, disclosed.single().documentId)
        assertEquals(emptySet<RequestedClaim>(), disclosed.single().disclosedClaims)
    }

    /**
     * The counterpart of the case above: rows *were* offered and the user cleared every one of
     * them. That is a deliberate opt-out, so the document must not be disclosed at all.
     */
    @Test
    fun `createDisclosedDocuments drops a document whose rows the user cleared`() {
        val docId = "pid-sd-jwt-id"
        val payload = sdJwtPayload(
            docId = docId,
            claims = listOf(
                requestDocumentClaim(
                    elementIdentifier = "family_name",
                    readableName = "Familienname",
                    value = "MUSTERMANN",
                ),
            ),
        )

        val uiItems = transformer.transformToUiItems(
            documentsDomain = listOf(payload),
            resourceProvider = resourceProvider,
        )
        val noneChecked = checkOnly(uiItems.first(), itemId = "nothing-matches-this")

        assertEquals(emptyList<Any>(), transformer.createDisclosedDocuments(noneChecked))
    }

    private fun checkAll(item: RequestDocumentItemUi): List<RequestDocumentItemUi> {
        return listOf(
            item.copy(
                expandedUiItems = item.expandedUiItems.map { expandedItem ->
                    expandedItem.withChecked(checked = true)
                }
            )
        )
    }

    private fun checkOnly(
        item: RequestDocumentItemUi,
        itemId: String,
    ): List<RequestDocumentItemUi> {
        return listOf(
            item.copy(
                expandedUiItems = item.expandedUiItems.map { expandedItem ->
                    expandedItem.withChecked(checked = expandedItem.uiItem.itemId == itemId)
                }
            )
        )
    }

    private fun ExpandedUiItem.withChecked(checked: Boolean): ExpandedUiItem =
        copy(
            uiItem = uiItem.copy(
                trailingContentData = ListItemTrailingContentData.Checkbox(
                    checkboxData = CheckboxData(
                        isChecked = checked,
                        enabled = true,
                        onCheckedChange = null,
                    )
                )
            )
        )

    private fun sdJwtPayload(
        docId: String,
        claims: List<RequestDocumentClaim>,
    ): DocumentPayloadDomain = DocumentPayloadDomain(
        docName = "PID",
        docId = docId,
        documentType = DocumentType.PID,
        docNamespace = null, // SD-JWT VC
        requestedClaimsCount = claims.size,
        totalClaimsCount = claims.size,
        docClaimsDomain = claims,
    )

    private fun documentPayloadDomain(
        docName: String,
        docId: String,
        documentType: DocumentType,
        requestedClaimNames: List<String>,
        requestedClaimsCount: Int = requestedClaimNames.size,
        totalClaimsCount: Int,
    ): DocumentPayloadDomain {
        return DocumentPayloadDomain(
            docName = docName,
            docId = docId,
            documentType = documentType,
            docNamespace = "namespace",
            requestedClaimsCount = requestedClaimsCount,
            totalClaimsCount = totalClaimsCount,
            docClaimsDomain = requestedClaimNames.mapIndexed { index, readableName ->
                requestDocumentClaim(
                    elementIdentifier = "claim_$index",
                    readableName = readableName,
                    namespace = "namespace",
                )
            },
        )
    }

    private fun transformToDomainItems(
        document: IssuedDocument,
        requested: List<RequestedClaim>,
    ): List<DocumentPayloadDomain> = runBlocking {
        whenever(resourceProvider.getLocale()).thenReturn(Locale.ENGLISH)
        val walletDocument = mock<Document> { on { identifier } doReturn DOCUMENT_ID }
        val credential = mock<Credential> { on { this.document } doReturn walletDocument }
        transformer.transformToDomainItems(
            storageDocuments = listOf(document),
            resourceProvider = resourceProvider,
            requestMatches = listOf(
                CredentialPresentmentSetOptionMemberMatch(
                    credential = credential,
                    claims = requested.associateWith { mock<JsonClaim>() },
                    source = mock<CredentialMatchSourceOpenID4VP>(),
                    transactionData = emptyList(),
                )
            ),
            logController = mock<LogController>(),
        ).getOrThrow()
    }

    private fun germanPidMdoc(issuerMetadata: IssuerMetadata?): IssuedDocument {
        val elements = listOf(
            PID_DOCTYPE to "family_name",
            PID_DE_NAMESPACE to "birth_name",
            PID_DE_NAMESPACE to "academic_title",
        )
        return issuedDocument(
            format = MsoMdocFormat(PID_DOCTYPE),
            data = mock<MsoMdocData> {
                on { claims } doReturn elements.map { (nameSpace, element) ->
                    MsoMdocClaim(nameSpace, element, "value", byteArrayOf(), null)
                }
                on { nameSpaces } doReturn elements.groupBy({ it.first }, { it.second })
            },
            issuerMetadata = issuerMetadata,
        )
    }

    private fun germanPidRequest(): List<RequestedClaim> =
        listOf(
            PID_DOCTYPE to "family_name",
            PID_DE_NAMESPACE to "birth_name",
            PID_DE_NAMESPACE to "academic_title",
        ).map { (nameSpace, element) ->
            MdocRequestedClaim(
                docType = PID_DOCTYPE,
                namespaceName = nameSpace,
                dataElementName = element,
                intentToRetain = false,
            )
        }

    private fun pidMetadata(vararg claims: IssuerMetadata.Claim) = IssuerMetadata(
        documentConfigurationIdentifier = "pid-mso-mdoc_4",
        display = emptyList(),
        claims = claims.toList(),
        credentialIssuerIdentifier = "https://issuer.example",
        issuerDisplay = null,
    )

    private fun metadataClaim(path: List<String>, name: String) = IssuerMetadata.Claim(
        path = path,
        display = listOf(IssuerMetadata.Claim.Display(name = name, locale = Locale.ENGLISH)),
    )

    private fun issuedDocument(
        format: DocumentFormat,
        data: DocumentData,
        issuerMetadata: IssuerMetadata? = null,
    ) = mock<IssuedDocument> {
        on { id } doReturn DOCUMENT_ID
        on { name } doReturn "PID"
        on { this.format } doReturn format
        on { this.data } doReturn data
        on { this.issuerMetadata } doReturn issuerMetadata
        onBlocking { credentialsCount() } doReturn 1
    }

    private fun sdJwtClaim(
        name: String,
        selectivelyDisclosable: Boolean = true,
        children: List<SdJwtVcClaim> = emptyList(),
    ) = SdJwtVcClaim(
        pathElement = ClaimPathElement.Claim(name),
        value = if (children.isEmpty()) "value" else children.associate { it.claimName to it.value },
        rawValue = "value",
        issuerMetadata = null,
        selectivelyDisclosable = selectivelyDisclosable,
        children = children,
    )

    private fun jsonPath(segments: List<String>) = JsonArray(segments.map { JsonPrimitive(it) })

    private fun requestDocumentClaim(
        elementIdentifier: String,
        readableName: String,
        value: String = "value",
        path: List<String> = listOf(elementIdentifier),
        namespace: String? = null,
    ): RequestDocumentClaim {
        val requestedClaim: RequestedClaim = if (namespace != null) {
            MdocRequestedClaim(
                docType = PID_DOCTYPE,
                namespaceName = namespace,
                dataElementName = elementIdentifier,
                intentToRetain = false,
            )
        } else {
            JsonRequestedClaim(
                vctValues = listOf(PID_VCT),
                claimPath = JsonArray(path.map { JsonPrimitive(it) }),
            )
        }
        return RequestDocumentClaim(
            elementIdentifier = elementIdentifier,
            requestedClaim = requestedClaim,
            value = value,
            readableName = readableName,
            isRequired = true,
            isAvailable = true,
            path = requestedClaim.toNamespacedPath(),
            withoutDetailLabel = readableName,
            labelValue = value,
        )
    }
}
