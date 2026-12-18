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

import eu.europa.ec.businesslogic.controller.log.LogController
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WalletStorageFilesTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val logController = mockk<LogController>(relaxed = true)

    @Test
    fun `deleteLegacyDpopMetadata removes the plaintext database and its sqlite sidecars`() {
        val legacy = listOf("dpop_metadata", "dpop_metadata-journal", "dpop_metadata-wal", "dpop_metadata-shm")
            .map { temporaryFolder.newFile(it) }

        deleteLegacyDpopMetadata(temporaryFolder.root, logController)

        legacy.forEach { assertFalse(it.exists(), "${it.name} should be deleted") }
        verify(exactly = 0) { logController.e(any(), any<() -> String>()) }
    }

    @Test
    fun `deleteLegacyDpopMetadata leaves other files alone and tolerates a missing database`() {
        val wallet = temporaryFolder.newFile("EudiWalletDocumentManager.bin")

        deleteLegacyDpopMetadata(temporaryFolder.root, logController)

        assertTrue(wallet.exists())
        verify(exactly = 0) { logController.e(any(), any<() -> String>()) }
    }

    @Test
    fun `deleteLegacyDpopMetadata logs a file it cannot delete and still deletes the others`() {
        // A non-empty directory cannot be deleted with File.delete.
        temporaryFolder.newFolder("dpop_metadata").resolve("blocker").writeText("x")
        val journal = temporaryFolder.newFile("dpop_metadata-journal")

        deleteLegacyDpopMetadata(temporaryFolder.root, logController)

        assertFalse(journal.exists())
        verify(exactly = 1) { logController.e(any(), any<() -> String>()) }
    }
}
