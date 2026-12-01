/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.emoji.api.picker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import io.element.android.emojibasebindings.Emoji

/**
 * Правка форка: клавиатура эмодзи как в Telegram — панель на месте экранной клавиатуры. Одна
 * вертикальная лента с разделами по категориям (недавние первыми) и ряд импортированных
 * наборов сверху.
 *
 * Данные — то же [EmojiPickerState], что у пикера реакций.
 */
data class EmojiKeyboardItem(val searchText: String, val onSelect: () -> Unit, val content: @Composable (Modifier) -> Unit)

data class EmojiKeyboardSection(val name: String, val items: List<EmojiKeyboardItem>)

@Immutable
interface EmojiKeyboardRenderer {
    @Composable
    fun Render(
        state: EmojiPickerState,
        onSelectEmoji: (Emoji) -> Unit,
        onSearchFocusChange: (Boolean) -> Unit,
        modifier: Modifier = Modifier,
        customSections: List<EmojiKeyboardSection> = emptyList(),
        onImportPack: (() -> Unit)? = null,
    )
}

object NoOpEmojiKeyboardRenderer : EmojiKeyboardRenderer {
    @Composable
    override fun Render(
        state: EmojiPickerState,
        onSelectEmoji: (Emoji) -> Unit,
        onSearchFocusChange: (Boolean) -> Unit,
        modifier: Modifier,
        customSections: List<EmojiKeyboardSection>,
        onImportPack: (() -> Unit)?,
    ) = Unit
}
