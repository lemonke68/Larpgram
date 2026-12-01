/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.emoji.impl.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.zacsweers.metro.ContributesBinding
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.emojibasebindings.Emoji
import io.element.android.libraries.designsystem.components.tg.TgSearchField
import io.element.android.libraries.designsystem.text.toSp
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.SearchBarResultState
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.emoji.api.picker.EmojiKeyboardRenderer
import io.element.android.libraries.emoji.api.picker.EmojiKeyboardSection
import io.element.android.libraries.emoji.api.picker.EmojiPickerState
import io.element.android.libraries.emoji.impl.R
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.persistentSetOf

@ContributesBinding(SessionScope::class)
class DefaultEmojiKeyboardRenderer : EmojiKeyboardRenderer {
    @Composable
    override fun Render(
        state: EmojiPickerState,
        onSelectEmoji: (Emoji) -> Unit,
        onSearchFocusChange: (Boolean) -> Unit,
        modifier: Modifier,
        customSections: List<EmojiKeyboardSection>,
        onImportPack: (() -> Unit)?,
    ) {
        if (state is DefaultEmojiPickerState) {
            TgEmojiKeyboard(state, onSelectEmoji, onSearchFocusChange, modifier, customSections, onImportPack)
        }
    }
}

@Composable
internal fun TgEmojiKeyboard(
    state: DefaultEmojiPickerState,
    onSelectEmoji: (Emoji) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    customSections: List<EmojiKeyboardSection> = emptyList(),
    onImportPack: (() -> Unit)? = null,
) {
    val categories = state.categories
    val sectionSizes = categories.map { it.emojis.size } + customSections.map { it.items.size }
    val sectionStarts = sectionSizes.runningFold(0) { start, size -> start + 1 + size }.dropLast(1)
    val gridState = rememberLazyGridState()
    val currentSection by remember(sectionStarts) {
        derivedStateOf { sectionStarts.indexOfLast { it <= gridState.firstVisibleItemIndex } }
    }
    var skinPickerEmoji by remember { mutableStateOf<Emoji?>(null) }
    val accent = ElementTheme.colors.iconAccentPrimary
    val searchFocusCallback by rememberUpdatedState(onSearchFocusChange)
    DisposableEffect(Unit) { onDispose { searchFocusCallback(false) } }
    val query = state.searchQuery.text.toString()
    val searching = query.isNotBlank()

    fun jumpTo(index: Int) {
        state.searchQuery.edit { replace(0, length, "") }
        gridState.requestScrollToItem(sectionStarts[index])
    }

    Column(modifier) {
        if (customSections.any { it.items.isNotEmpty() } || onImportPack != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f).height(44.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(customSections) { index, section ->
                        val item = section.items.firstOrNull() ?: return@itemsIndexed
                        val selected = !searching && index + categories.size == currentSection
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable(onClickLabel = section.name) { jumpTo(index + categories.size) },
                            contentAlignment = Alignment.Center,
                        ) { item.content(Modifier.size(28.dp)) }
                    }
                }
                if (onImportPack != null) {
                    Box(
                        Modifier.size(39.dp).clip(RoundedCornerShape(10.dp)).background(ElementTheme.colors.bgSubtleSecondary)
                            .clickable(onClick = onImportPack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(CompoundIcons.Plus(), stringResource(R.string.emoji_keyboard_add_pack), Modifier.size(19.dp), accent)
                    }
                }
            }
        }
        TgSearchField(
            value = query,
            onValueChange = { value -> state.searchQuery.edit { replace(0, length, value) } },
            placeholder = stringResource(R.string.emoji_picker_search_placeholder),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).onFocusChanged { searchFocusCallback(it.isFocused) },
        )
        val renderEmoji: @Composable (Emoji) -> Unit = { item ->
            EmojiItem(
                modifier = Modifier.aspectRatio(1f),
                item = item,
                isSelected = false,
                onSelectEmoji = onSelectEmoji,
                onLongPress = { skinPickerEmoji = it },
                skinPickerEmoji = skinPickerEmoji,
                onDismissSkinPicker = { skinPickerEmoji = null },
                emojiSize = 25.dp.toSp(),
                selectedSkinUnicodes = persistentSetOf(),
                hasSelectedSkin = false,
            )
        }
        LazyVerticalGrid(
            modifier = Modifier.fillMaxSize(),
            state = gridState,
            columns = GridCells.Adaptive(minSize = 44.dp),
            contentPadding = PaddingValues(start = 7.dp, end = 7.dp, bottom = 8.dp),
        ) {
            if (searching) {
                val resultState = state.searchResults
                val results = (resultState as? SearchBarResultState.Results)?.results.orEmpty()
                val matching = customSections.flatMap { section ->
                    section.items.filter { section.name.contains(query, true) || it.searchText.contains(query, true) }
                }
                if (resultState is SearchBarResultState.Results && results.isEmpty() && matching.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(stringResource(CommonStrings.common_no_results), Modifier.padding(16.dp), color = ElementTheme.colors.textSecondary)
                    }
                }
                items(results.size, key = { results[it].unicode }) { renderEmoji(results[it]) }
                items(matching.size, key = { "custom_result_$it" }) { CustomEmojiTile(matching[it]) }
            } else {
                categories.forEachIndexed { index, category ->
                    item(key = "emoji_header_$index", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeading(stringResource(category.titleId))
                    }
                    items(category.emojis.size, key = { "emoji_${index}_$it" }) { renderEmoji(category.emojis[it]) }
                }
                customSections.forEachIndexed { index, section ->
                    item(key = "custom_header_$index", span = { GridItemSpan(maxLineSpan) }) { SectionHeading(section.name) }
                    items(section.items.size, key = { "custom_${index}_$it" }) { CustomEmojiTile(section.items[it]) }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Text(
        text = title,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp),
        style = ElementTheme.typography.fontBodySmMedium,
        color = ElementTheme.colors.textSecondary,
    )
}

@Composable
private fun CustomEmojiTile(item: io.element.android.libraries.emoji.api.picker.EmojiKeyboardItem) {
    Box(Modifier.aspectRatio(1f).clickable(onClick = item.onSelect), contentAlignment = Alignment.Center) {
        item.content(Modifier.size(30.dp))
    }
}
