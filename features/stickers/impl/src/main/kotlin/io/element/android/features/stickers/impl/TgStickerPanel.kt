/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.stickers.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.components.tg.TgSearchField
import io.element.android.libraries.imagepacks.api.ImagePackImage
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrixmedia.api.MediaRequestData
import io.element.android.libraries.ui.strings.CommonStrings

private data class StickerSection(val title: String, val packIndex: Int?, val images: List<ImagePackImage>, val icon: Int? = null)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TgStickerPanel(
    state: StickerPickerState,
    onStickerClick: (ImagePackImage) -> Unit,
    modifier: Modifier = Modifier,
    onSearchFocusChange: (Boolean) -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val packs = state.packs
    val favorites = state.favoriteStickers
    val sections = buildList {
        if (favorites.isNotEmpty()) add(StickerSection(stringResource(R.string.larpgram_stickers_favorites), null, favorites,
            io.element.android.compound.R.drawable.ic_compound_favourite))
        if (state.recentStickers.isNotEmpty()) add(StickerSection(stringResource(R.string.larpgram_stickers_recent), null, state.recentStickers,
            io.element.android.compound.R.drawable.ic_compound_history))
        packs.forEachIndexed { index, pack ->
            add(StickerSection(pack.displayName.orEmpty().ifBlank { stringResource(R.string.larpgram_stickers_pack_number, index + 1) }, index, pack.stickers))
        }
    }
    val matches = if (query.isBlank()) sections else sections.filter { it.packIndex != null }.map { section ->
        section.copy(images = section.images.filter { image ->
            section.title.contains(query, true) || image.bestDescription.contains(query, true) || image.shortcode.contains(query, true)
        })
    }.filter { it.images.isNotEmpty() }
    val starts = sections.runningFold(0) { start, section -> start + 1 + section.images.size }.dropLast(1)
    val grid = rememberLazyGridState()
    val searchFocusCallback by rememberUpdatedState(onSearchFocusChange)
    DisposableEffect(Unit) { onDispose { searchFocusCallback(false) } }
    val current by remember(starts) { derivedStateOf { starts.indexOfLast { it <= grid.firstVisibleItemIndex } } }
    val accent = ElementTheme.colors.iconAccentPrimary

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f).height(44.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                itemsIndexed(sections) { index, section ->
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (query.isBlank() && index == current) accent.copy(alpha = 0.18f) else Color.Transparent)
                            .clickable(onClickLabel = section.title) { query = ""; grid.requestScrollToItem(starts[index]) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (section.icon != null) Icon(section.icon, section.title, Modifier.size(20.dp), accent)
                        else StickerImage(section.images.first(), Modifier.size(30.dp))
                    }
                }
            }
            Box(
                Modifier.size(39.dp).clip(RoundedCornerShape(10.dp)).background(ElementTheme.colors.bgSubtleSecondary)
                    .clickable { state.eventSink(StickerPickerEvents.ShowImport) },
                contentAlignment = Alignment.Center,
            ) { Icon(CompoundIcons.Plus(), stringResource(R.string.larpgram_stickers_add_pack), Modifier.size(19.dp), accent) }
        }
        TgSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.larpgram_stickers_search),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).onFocusChanged { searchFocusCallback(it.isFocused) },
        )
        if (state.isLoading || matches.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.isLoading) CircularProgressIndicator()
                else Text(stringResource(if (query.isBlank()) R.string.larpgram_stickers_empty else CommonStrings.common_no_results))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.fillMaxSize(),
                state = grid,
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                matches.forEachIndexed { index, section ->
                    item(key = "sticker_header_$index", span = { GridItemSpan(maxLineSpan) }) {
                        Text(section.title, Modifier.padding(vertical = 5.dp), style = ElementTheme.typography.fontBodySmMedium,
                            color = ElementTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    items(section.images.size, key = { "sticker_${index}_$it" }) { imageIndex ->
                        val image = section.images[imageIndex]
                        val isFavorite = favorites.any { it.url == image.url }
                        Box(
                            Modifier.aspectRatio(1f).clip(RoundedCornerShape(9.dp))
                                .background(accent.copy(alpha = 0.10f))
                                .combinedClickable(
                                    onClick = {
                                        val packIndex = section.packIndex ?: packs.indexOfFirst { pack -> pack.stickers.any { it.url == image.url } }
                                        if (packIndex >= 0) state.eventSink(StickerPickerEvents.SelectPack(packIndex))
                                        onStickerClick(image)
                                    },
                                    onLongClick = { state.eventSink(StickerPickerEvents.ToggleFavorite(image.url)) },
                                    onLongClickLabel = stringResource(if (isFavorite) R.string.larpgram_stickers_remove_favorite else R.string.larpgram_stickers_add_favorite),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            StickerImage(image, Modifier.fillMaxSize().padding(4.dp))
                            if (isFavorite) {
                                Icon(io.element.android.compound.R.drawable.ic_compound_favourite, null,
                                    Modifier.align(Alignment.TopEnd).padding(2.dp).size(12.dp), accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StickerImage(
    sticker: ImagePackImage,
    modifier: Modifier = Modifier,
) {
    AsyncImage(
        modifier = modifier,
        model = MediaRequestData(
            source = MediaSource(url = sticker.url),
            kind = MediaRequestData.Kind.Content,
        ),
        contentDescription = sticker.bestDescription,
        contentScale = ContentScale.Fit,
    )
}
