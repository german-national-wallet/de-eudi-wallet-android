/*
 * Copyright (c) 2023 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.corelogic.controller


import android.util.Log
import eu.europa.ec.businesslogic.BuildConfig
import eu.europa.ec.eudi.wallet.logging.Logger
import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.businesslogic.controller.log.RecentLogsBuffer
import org.sprind.wallet.businesslogic.controller.log.RecentLogsTree
import org.sprind.wallet.businesslogic.util.RedactedKeys

interface WalletCoreLogController : Logger

/**
 * @param recentLogsBuffer Where wallet-core's records go for a diagnostic report, or null when the
 * build keeps no recent logs.
 */
class WalletCoreLogControllerImpl(
    private val logController: LogController,
    private val recentLogsBuffer: RecentLogsBuffer?,
    private val flavor: String = BuildConfig.FLAVOR,
) : WalletCoreLogController {
    private val logTag = "WalletCoreLogController"

    // wallet-core's records reach the diagnostic report only filtered and redacted, see addToReport.
    override fun log(record: Logger.Record) {
        val tag = record.sourceClassName?.takeLast(23) ?: logTag
        RecentLogsTree.excluding { logRecord(tag, record) }
        recentLogsBuffer?.let { addToReport(it, tag, record) }
    }

    private fun addToReport(buffer: RecentLogsBuffer, tag: String, record: Logger.Record) {
        val priority = when (record.level) {
            Logger.LEVEL_ERROR -> Log.ERROR
            Logger.LEVEL_INFO -> Log.INFO
            Logger.LEVEL_DEBUG -> Log.DEBUG
            else -> return
        }
        if (priority < RedactedKeys.minimumLibraryLogPriority(flavor)) return
        val message = record.thrown?.let { "${record.message}: $it" } ?: record.message
        // Redacted already here, so no unredacted wallet-core line sits in the buffer; the export
        // applies the same rule again to the app's own lines.
        buffer.append(priority = priority, tag = tag, message = RedactedKeys.redactedFreeText(message, flavor))
    }

    private fun logRecord(tag: String, record: Logger.Record) {
        when (record.level) {
            Logger.LEVEL_ERROR -> record.thrown?.let { logController.e(tag, it) }
                ?: logController.e(tag) { record.message }

            Logger.LEVEL_INFO -> logController.i(tag) { record.message }

            Logger.LEVEL_DEBUG -> logController.d(tag) { record.message }
            Logger.OFF -> {
                /* Nothing to log */
            }
        }
    }
}