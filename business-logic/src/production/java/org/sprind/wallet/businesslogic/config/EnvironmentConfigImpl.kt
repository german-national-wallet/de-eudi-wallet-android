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

import eu.europa.ec.businesslogic.config.EnvironmentConfig
import eu.europa.ec.businesslogic.config.LogConfig
import eu.europa.ec.businesslogic.config.LogConfigImpl
import org.koin.core.annotation.Single

internal class EnvironmentConfigImpl(override val logConfig: LogConfig) :
    WalletBackendEnvironmentConfig() {

    override val serverHostURL: String
        get() = "https://production.wallet-backend.example.invalid"

    override val responseSigningCrlUrl: String
        get() = "http://production.mdvm-crl.example.invalid/crl/ca_wp_nw_01.crl"

    override val pidIssuerSpec
        get() = PidIssuerSpec.PRODUCTION

    override val otelServiceName: String
        get() = "prod-android"
}

@Single
fun provideLogConfig(): LogConfig = LogConfigImpl()

@Single
fun provideEnvironmentConfig(logConfig: LogConfig): EnvironmentConfig =
    EnvironmentConfigImpl(logConfig)
