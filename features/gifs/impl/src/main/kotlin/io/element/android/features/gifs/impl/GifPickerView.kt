/*
 * Copyright (c) 2026 Larpgram.
 * Модуль форка: гифки через свой прокси к Tenor.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.gifs.impl

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import io.element.android.libraries.designsystem.theme.components.Icon
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.gifs.impl.R
import io.element.android.libraries.designsystem.components.tg.TgSearchField
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton

/** Поиск гифок и сетка результатов. */
@Composable
fun GifPickerView(
    state: GifPickerState,
    onGifClick: (Gif) -> Unit,
    modifier: Modifier = Modifier,
    // Правка форка: вкладка «GIF» панели Telegram — сетка тянется на всю высоту панели, а фокус
    // поиска сообщается наверх (пока ищем, панель не закрывается от поднятой клавиатуры).
    fillHeight: Boolean = false,
    onSearchFocusChange: (Boolean) -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth()) {
        val contentModifier = if (fillHeight) Modifier.weight(1f) else Modifier.height(PICKER_HEIGHT)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            TgSearchField(
                value = state.query,
                onValueChange = { state.eventSink(GifPickerEvents.QueryChanged(it)) },
                placeholder = stringResource(R.string.larpgram_gifs_search),
                modifier = Modifier.weight(1f).onFocusChanged { onSearchFocusChange(it.isFocused) },
            )
            if (fillHeight) {
                listOf(
                    Triple("happy", R.string.larpgram_gifs_happy, io.element.android.compound.R.drawable.ic_compound_reaction),
                    Triple("love", R.string.larpgram_gifs_love, R.drawable.ic_larpgram_picker_heart),
                    Triple("surprised", R.string.larpgram_gifs_surprise, R.drawable.ic_larpgram_picker_sparkles),
                ).forEach { (query, label, icon) ->
                    val selected = state.query == query
                    val accent = ElementTheme.colors.iconAccentPrimary
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (selected) accent.copy(alpha = 0.18f) else ElementTheme.colors.bgSubtleSecondary)
                            .clickable { state.eventSink(GifPickerEvents.QueryChanged(if (selected) "" else query)) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, stringResource(label), Modifier.size(18.dp), if (selected) accent else ElementTheme.colors.iconSecondary) }
                }
            }
        }

        when {
            state.isLoading && state.recentGifs.isEmpty() -> CenteredBox(contentModifier) { CircularProgressIndicator() }
            state.hasFailed && state.recentGifs.isEmpty() -> CenteredBox(contentModifier) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.larpgram_gifs_error),
                        color = ElementTheme.colors.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(
                        text = stringResource(R.string.larpgram_gifs_retry),
                        onClick = { state.eventSink(GifPickerEvents.Retry) },
                    )
                }
            }
            state.isEmpty -> CenteredBox(contentModifier) {
                Text(
                    text = stringResource(
                        if (state.query.isBlank()) R.string.larpgram_gifs_recent_empty else R.string.larpgram_gifs_nothing_found
                    ),
                    color = ElementTheme.colors.textSecondary,
                )
            }
            else -> GifGrid(state = state, onGifClick = onGifClick, modifier = contentModifier)

        }
    }
}

@Composable
private fun CenteredBox(
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun GifGrid(
    state: GifPickerState,
    onGifClick: (Gif) -> Unit,
    modifier: Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(GRID_COLUMNS),
        modifier = modifier
            .fillMaxWidth(),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val (title, results) = if (state.query.isBlank()) {
            R.string.larpgram_gifs_recent to state.recentGifs
        } else {
            R.string.larpgram_gifs_results to state.gifs
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(title), color = ElementTheme.colors.textSecondary, style = ElementTheme.typography.fontBodySmMedium)
        }
        items(results, key = { gif -> "$title:${gif.id}" }) { gif ->
            AsyncImage(
                model = gif.previewUrl,
                contentDescription = gif.description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.aspectRatio(1.32f).clip(RoundedCornerShape(8.dp)).clickable { onGifClick(gif) },
            )
        }
    }
}

private const val GRID_COLUMNS = 3
private val PICKER_HEIGHT = 320.dp
