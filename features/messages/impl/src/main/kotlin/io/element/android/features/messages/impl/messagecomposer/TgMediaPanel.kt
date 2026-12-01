/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import android.os.Build
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusRequester
import io.element.android.libraries.designsystem.components.tg.LocalTgSearchFocusRequester
import io.element.android.compound.R as CompoundR
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.libraries.androidutils.ui.showKeyboard
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.Text

/** Правка форка: вкладки панели Telegram под полем ввода. */
enum class TgMediaPanelTab(@StringRes val titleRes: Int?, val fixedTitle: String? = null) {
    Emoji(R.string.larpgram_media_panel_emoji),
    Gif(null, fixedTitle = "GIF"),
    Stickers(R.string.larpgram_media_panel_stickers),
}

/**
 * Правка форка: состояние панели эмодзи/GIF/стикеров, которая в Telegram встаёт на место
 * экранной клавиатуры (`ChatActivityEnterView` + `EmojiView`).
 *
 * Высота панели = высота клавиатуры (последняя виденная, включая полосу навигации). Пока
 * клавиатура уезжает или выезжает, видимая часть панели = высота клавиатуры − текущий отступ
 * клавиатуры, поэтому поле ввода не прыгает ни при открытии панели, ни при возврате клавиатуры.
 */
@Stable
class TgMediaPanelController internal constructor(initialKeyboardHeightPx: Int) {
    var isVisible by mutableStateOf(false)
        internal set
    var tab by mutableStateOf(TgMediaPanelTab.Emoji)

    /** Пока в панели в фокусе поиск (GIF), клавиатура её не закрывает. */
    var isSearchFocused by mutableStateOf(false)

    /**
     * Открыт диалог поверх панели (добавление стикерпака). Клавиатура поднимается ради его поля,
     * поэтому панель не сжимается и не закрывается, пока он открыт.
     */
    private var dialogOpenState by mutableStateOf(false)
    var isDialogOpen: Boolean
        get() = dialogOpenState
        set(value) {
            if (dialogOpenState && !value) isForeignKeyboardClosing = true
            dialogOpenState = value
        }

    /** Клавиатура поднята не ради поля ввода чата — панель на неё не реагирует. */
    internal val isKeyboardForeign: Boolean get() = isSearchFocused || isDialogOpen || isForeignKeyboardClosing

    internal var isForeignKeyboardClosing by mutableStateOf(false)
        private set
    private var imeWentDown = false

    internal var keyboardHeightPx by mutableIntStateOf(initialKeyboardHeightPx)

    internal fun open() {
        imeWentDown = false
        isVisible = true
    }

    internal fun selectTab(selected: TgMediaPanelTab) {
        // Исчезновение поиска при смене вкладки ещё не означает фокус в композере.
        // До закрытия его IME сохраняем принадлежность клавиатуры панели.
        isForeignKeyboardClosing = isForeignKeyboardClosing || isSearchFocused
        tab = selected
        isSearchFocused = false
    }

    internal fun onImeChanged(ime: Int) {
        if (!isVisible) return
        if (isForeignKeyboardClosing && ime < keyboardHeightPx / 2) isForeignKeyboardClosing = false
        if (isKeyboardForeign) {
            imeWentDown = true
        } else if (ime < keyboardHeightPx / 2) {
            imeWentDown = true
        } else if (imeWentDown && ime >= keyboardHeightPx * 9 / 10) {
            close()
        }
    }

    fun close() {
        isVisible = false
        isSearchFocused = false
        isForeignKeyboardClosing = false
        imeWentDown = false
    }
}

/**
 * Правка форка: вернуть клавиатуру кнопкой «Клавиатура» при открытой панели. `View.showKeyboard()`
 * до Android 11 зовёт `showSoftInput(корневой ComposeView, SHOW_IMPLICIT)`, и IME такой запрос
 * молча игнорирует (Honor, Android 10). Показываем на поле ввода в фокусе, после прохода фокуса,
 * явным запросом пользователя (флаг 0).
 */
internal fun View.showKeyboardOnFocusedInput() {
    post {
        val target = findFocus() ?: this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            target.showKeyboard()
        } else {
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(target, 0)
        }
    }
}

/** Последняя высота клавиатуры за жизнь процесса, чтобы не начинать каждый чат с догадки. */
private var lastKeyboardHeightPx = 0

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun rememberTgMediaPanelController(): TgMediaPanelController {
    val density = LocalDensity.current
    val navBar = WindowInsets.navigationBars.getBottom(density)
    val fallback = lastKeyboardHeightPx.takeIf { it > 0 } ?: (navBar + with(density) { DEFAULT_KEYBOARD_HEIGHT.roundToPx() })
    val controller = remember { TgMediaPanelController(fallback) }

    // Высота клавиатуры: цель анимации IME, как только она больше нуля.
    val imeTarget = WindowInsets.imeAnimationTarget.getBottom(density)
    LaunchedEffect(imeTarget) {
        if (imeTarget > navBar + with(density) { MIN_KEYBOARD_HEIGHT.roundToPx() }) {
            controller.keyboardHeightPx = imeTarget
            lastKeyboardHeightPx = imeTarget
        }
    }

    // Клавиатура выехала обратно (тап в поле, кнопка клавиатуры) — панель уходит. Считаем только
    // подъём после того, как клавиатура уже опускалась при открытой панели, иначе панель закрылась
    // бы в тот же момент, когда её открыли поверх ещё не уехавшей клавиатуры.
    val imeInsets = WindowInsets.ime
    LaunchedEffect(controller.isVisible) {
        if (!controller.isVisible) return@LaunchedEffect
        snapshotFlow { imeInsets.getBottom(density) to controller.isKeyboardForeign }.collect { (ime, _) ->
            controller.onImeChanged(ime)
        }
    }

    BackHandler(enabled = controller.isVisible) { controller.close() }
    return controller
}

/** Сколько места панель занимает сейчас (0, если закрыта). */
@Composable
fun TgMediaPanelController.visibleHeight(): Dp {
    if (!isVisible) return 0.dp
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    if (isKeyboardForeign) {
        return with(density) {
            val fullHeight = keyboardHeightPx.toDp()
            if ((isSearchFocused || isForeignKeyboardClosing) && ime > 0) minOf(fullHeight, 160.dp) else fullHeight
        }
    }
    return with(density) { (keyboardHeightPx - ime).coerceAtLeast(0).toDp() }
}

/**
 * Панель под полем ввода: содержимое вкладки, снизу пилюля вкладок «Эмодзи / GIF / Стикеры» и
 * стирание на вкладке эмодзи. Цвета — `chat_emojiPanelBackground` / `chat_emojiPanelIcon*`
 * Telegram, верхние углы 29dp (`ChatInputViewsContainer.INPUT_KEYBOARD_RADIUS`).
 */
@Composable
fun TgMediaPanel(
    controller: TgMediaPanelController,
    onBackspace: () -> Unit,
    emojiContent: @Composable (Modifier) -> Unit,
    gifContent: (@Composable (Modifier) -> Unit)?,
    stickerContent: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val height = controller.visibleHeight()
    if (height <= 0.dp) return
    val isLight = ElementTheme.isLightTheme
    val background = if (isLight) Color.White else Color(0xFF202230)
    val field = if (isLight) Color(0xFFF0EDF7) else Color(0xFF272936)
    val selected = if (isLight) Color(0xFFE9E0FA) else Color(0xFF352A50)
    val accent = if (isLight) Color(0xFF5737A7) else Color(0xFFD5C6FF)
    val searchRequester = remember { FocusRequester() }
    val tabs = buildList {
        add(TgMediaPanelTab.Emoji)
        if (stickerContent != null) add(TgMediaPanelTab.Stickers)
        if (gifContent != null) add(TgMediaPanelTab.Gif)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(topStart = PANEL_RADIUS, topEnd = PANEL_RADIUS))
            .background(background),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = 6.dp),
        ) {
            val contentModifier = Modifier.fillMaxSize()
            CompositionLocalProvider(LocalTgSearchFocusRequester provides searchRequester) {
                when (controller.tab) {
                    TgMediaPanelTab.Emoji -> emojiContent(contentModifier)
                    TgMediaPanelTab.Gif -> gifContent?.invoke(contentModifier)
                    TgMediaPanelTab.Stickers -> stickerContent?.invoke(contentModifier)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            IconButton(onClick = {
                searchRequester.requestFocus()
                keyboardController?.show()
            }) {
                Icon(CompoundIcons.Search(), stringResource(R.string.larpgram_media_panel_search), Modifier.size(19.dp))
            }
            Row(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(field).padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tabs.forEach { tab ->
                    val isSelected = tab == controller.tab
                    val color = if (isSelected) accent else ElementTheme.colors.textSecondary
                    Row(
                        modifier = Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) selected else Color.Transparent)
                            .clickable {
                                controller.selectTab(tab)
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = when (tab) {
                            TgMediaPanelTab.Emoji -> CompoundR.drawable.ic_compound_reaction
                            TgMediaPanelTab.Stickers -> CompoundR.drawable.ic_compound_sticker
                            TgMediaPanelTab.Gif -> R.drawable.ic_larpgram_picker_gif
                        }
                        Icon(icon, null, Modifier.size(15.dp), color)
                        Text(tab.titleRes?.let { stringResource(it) } ?: tab.fixedTitle.orEmpty(),
                            style = ElementTheme.typography.fontBodySmMedium, color = color, maxLines = 1)
                    }
                }
            }
            IconButton(onClick = onBackspace, enabled = controller.tab == TgMediaPanelTab.Emoji) {
                Icon(CompoundIcons.Backspace(), stringResource(R.string.larpgram_media_panel_backspace), Modifier.size(19.dp))
            }
        }
        Box(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

private val PANEL_RADIUS = 24.dp
private val DEFAULT_KEYBOARD_HEIGHT = 347.dp
private val MIN_KEYBOARD_HEIGHT = 120.dp
