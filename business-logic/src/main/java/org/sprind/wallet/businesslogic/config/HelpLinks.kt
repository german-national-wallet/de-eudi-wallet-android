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

package org.sprind.wallet.businesslogic.config

import org.sprind.wallet.businesslogic.config.SettingsLinks.Companion.BLANK_PAGE

/**
 * The help pages the "?" buttons across the app open in the app's own web view.
 *
 * @property firstSteps the getting started guide.
 * @property faqSetup the FAQ section on setting up the wallet and the digital ID.
 * @property faqDeviceChangeAndLoss the FAQ section on changing or losing the device.
 * @property faqDataProtectionAndSecurity the FAQ section on data protection and security.
 * @property faqErrorMessages the FAQ section on error messages and troubleshooting.
 */
data class HelpLinks(
    val firstSteps: LocalizedUrl = LocalizedUrl(en = BLANK_PAGE, de = BLANK_PAGE),
    val faqSetup: LocalizedUrl = LocalizedUrl(en = BLANK_PAGE, de = BLANK_PAGE),
    val faqDeviceChangeAndLoss: LocalizedUrl = LocalizedUrl(en = BLANK_PAGE, de = BLANK_PAGE),
    val faqDataProtectionAndSecurity: LocalizedUrl = LocalizedUrl(en = BLANK_PAGE, de = BLANK_PAGE),
    val faqErrorMessages: LocalizedUrl = LocalizedUrl(en = BLANK_PAGE, de = BLANK_PAGE),
)
