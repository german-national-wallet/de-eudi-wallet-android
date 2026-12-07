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
package org.sprind.wallet.flags.models

import kotlinx.serialization.KSerializer
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import timber.log.Timber

/**
 * Decodes each feature on its own and skips the ones that cannot be decoded (no value,
 * a value that does not match its type, an unknown type), so one invalid entry does not
 * drop all the others. Skipped flags keep their in-app default.
 */
internal object SkippingFeatureListSerializer : KSerializer<List<FeatureFlagOverride>> {
    private val featureSerializer = PolymorphicSerializer(FeatureFlagOverride::class)
    private val delegate = ListSerializer(featureSerializer)

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: List<FeatureFlagOverride>) =
        delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<FeatureFlagOverride> {
        val jsonDecoder = decoder as JsonDecoder
        val skippedKeys = mutableListOf<String>()
        val features = jsonDecoder.decodeJsonElement().jsonArray.mapNotNull { element ->
            try {
                jsonDecoder.json.decodeFromJsonElement(featureSerializer, element)
            } catch (e: IllegalArgumentException) {
                skippedKeys += element.keyOrUnknown()
                null
            }
        }
        if (skippedKeys.isNotEmpty()) {
            Timber.e("Feature flags skipped, invalid entries: $skippedKeys")
        }
        return features
    }

    private fun JsonElement.keyOrUnknown(): String =
        ((this as? JsonObject)?.get("key") as? JsonPrimitive)?.contentOrNull ?: "unknown"
}