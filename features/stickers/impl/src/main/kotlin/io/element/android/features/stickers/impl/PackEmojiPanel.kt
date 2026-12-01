/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.stickers.impl

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.imagepacks.api.ImagePack
import io.element.android.libraries.imagepacks.api.ImagePackImage

@Composable
fun PackEmojiPanel(
    packs: List<ImagePack>,
    onSelect: (ImagePackImage) -> Unit,
    modifier: Modifier = Modifier,
    onImport: (() -> Unit)? = null,
    standardPicker: @Composable (Modifier) -> Unit,
) {
    if (packs.isEmpty() && onImport == null) {
        standardPicker(modifier)
        return
    }

    var showPacks by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier) {
        TextButton(
            text = stringResource(if (showPacks) R.string.larpgram_emoji_standard else R.string.larpgram_emoji_custom),
            onClick = { showPacks = !showPacks },
        )
        if (showPacks) {
            if (onImport != null) {
                TextButton(text = stringResource(R.string.larpgram_emoji_import_title), onClick = onImport)
            }
            LazyVerticalGrid(columns = GridCells.Adaptive(40.dp), modifier = Modifier.weight(1f)) {
                packs.forEach { pack ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = pack.displayName.orEmpty().ifBlank { stringResource(R.string.larpgram_emoji_custom) },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    val images = pack.emoticons
                    items(images.size) { index ->
                        val image = images[index]
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clickable(onClick = { onSelect(image) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            StickerImage(sticker = image, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        } else {
            Box(modifier = Modifier.weight(1f)) { standardPicker(Modifier.fillMaxSize()) }
        }
    }
}
