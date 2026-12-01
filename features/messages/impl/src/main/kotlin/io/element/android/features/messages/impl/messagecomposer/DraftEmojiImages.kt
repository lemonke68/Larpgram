/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.element.android.libraries.imagepacks.api.ImagePack
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrixmedia.api.MediaRequestData

@Composable
internal fun rememberDraftEmojiImages(text: CharSequence, packs: List<ImagePack>): Map<String, Drawable?> {
    if (packs.isEmpty() || ":tg_" !in text) return emptyMap()
    val byToken = packs.flatMap { it.emoticons }.associateBy { customEmojiToken(it.shortcode) }
    val tokens = emojiToken.findAll(text).map { it.value }.distinct().filter { it in byToken }.toList()
    val context = LocalContext.current
    val size = with(LocalDensity.current) { 32.dp.roundToPx() }
    return tokens.associateWith { token ->
        val url = byToken.getValue(token).url
        key(token, url) {
            val drawable by produceState<Drawable?>(null, url, size) {
                val request = ImageRequest.Builder(context)
                    .data(MediaRequestData(MediaSource(url = url), MediaRequestData.Kind.Content))
                    .size(size)
                    .build()
                val result = SingletonImageLoader.get(context).execute(request)
                value = (result as? SuccessResult)?.image?.asDrawable(context.resources)
            }
            drawable
        }
    }
}
