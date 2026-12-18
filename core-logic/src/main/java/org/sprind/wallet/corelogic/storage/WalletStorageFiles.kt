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

package org.sprind.wallet.corelogic.storage

import android.content.Context
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.eudi.wallet.EudiWalletConfig
import java.io.File

/**
 * The encrypted Multipaz storage database holding documents, keys and the activity log. Its
 * existence is what [org.sprind.wallet.corelogic.platformauth.PlatformAuthInvariant] takes as
 * "the wallet holds data", so the path is defined once here for both uses.
 */
fun walletStorageDatabaseFile(context: Context): File =
    context.noBackupFilesDir.resolve("${EudiWalletConfig.DEFAULT_DOCUMENT_MANAGER_IDENTIFIER}.bin")

// The file name `DPopConfig.Default.make` in wallet-core gives its storage, under noBackupFilesDir.
private const val LEGACY_DPOP_METADATA = "dpop_metadata"

/**
 * Deletes the plaintext DPoP key metadata database that wallet-core's default DPoP config used to
 * write (WD-5587). Its only content was provisional DPoP keys, which are never reused after the
 * issuance that created them, so there is nothing to migrate into the encrypted storage.
 *
 * The database held only the secure area's records (per alias: algorithm, user-authentication and
 * StrongBox settings, attestation chain), no key material: the keys are generated inside Android
 * Keystore and cannot be exported. They stay in the Keystore, with no record pointing at them,
 * until the app is uninstalled. This is accepted: nothing reads them any more, and only this app
 * can use them.
 *
 * A file that cannot be deleted is logged, as it leaves the plaintext data on the device.
 *
 * Remove this, and its call in `Application.onCreate`, once `CURRENT_APP_DATA_VERSION` is raised
 * above 13: that wipes every older install, so none can still hold the file.
 */
fun deleteLegacyDpopMetadata(noBackupFilesDir: File, logController: LogController) {
    // Besides the database, SQLite may leave its journal, WAL and shared-memory files.
    listOf("", "-journal", "-wal", "-shm").forEach {
        val file = noBackupFilesDir.resolve(LEGACY_DPOP_METADATA + it)
        if (file.exists() && !file.delete()) {
            logController.e(TAG) { "Could not delete the legacy DPoP metadata file ${file.name}" }
        }
    }
}

private const val TAG = "WalletStorageFiles"
