/*
 * Copyright (c) 2026 Larpgram.
 * Правка форка: меню долгого нажатия, привязанное к сообщению (фаза 2, переделка 2026-10-01).
 *
 * Вместо шторки снизу — как в Telegram: нажатое сообщение остаётся на месте чётким, фон под
 * ним размыт, над сообщением плашка реакций, под ним меню действий.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.actionlist

import io.element.android.features.stickers.impl.StickerImage
import coil3.compose.AsyncImage
import io.element.android.libraries.matrixmedia.api.MediaRequestData
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.imagepacks.api.ImagePack

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.LarpgramType
import io.element.android.emojibasebindings.Emoji
import io.element.android.features.messages.impl.actionlist.model.TimelineItemAction
import io.element.android.features.messages.impl.timeline.components.customreaction.CustomReactionState
import io.element.android.features.messages.impl.timeline.model.ReadReceiptData
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.libraries.designsystem.animation.TgMotion
import io.element.android.libraries.designsystem.components.glass.TgGlassTint
import io.element.android.libraries.designsystem.components.glass.tgGlass
import io.element.android.libraries.designsystem.theme.components.HorizontalDivider
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.utils.captureBlurredBackdrop
import io.element.android.libraries.emoji.api.picker.EmojiKeyboardItem
import io.element.android.libraries.emoji.api.picker.EmojiKeyboardRenderer
import io.element.android.libraries.emoji.api.picker.EmojiKeyboardSection
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.libraries.matrix.api.timeline.item.event.EventOrTransactionId
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Замеры по chat_menu_*.png: меню и плашка — одна скруглённая карточка, ширина меню около 250,
// зазор от сообщения 8. Реакции сидят в такой же скруглённой плашке над сообщением.
private val MENU_CORNER = 22.dp

// 320: «Пожаловаться на сообщение» должно влезать целиком (в 280 обрезалось).
private val MENU_WIDTH = 320.dp

private val MENU_MIN_WIDTH = 200.dp

// Пункт меню — `ActionBarMenuSubItem` Telegram: высота 48, отступы 18, иконка 24, текст 16sp с
// отступом 43 от начала пункта, в одну строку.
private val MENU_ITEM_HEIGHT = 48.dp
private val MENU_ITEM_PADDING = 18.dp
private val MENU_ICON_SIZE = 24.dp
private val MENU_TEXT_START = 43.dp
private val GAP = 8.dp
private val PILL_CORNER = 24.dp
private val SCREEN_EDGE_PADDING = 8.dp

// Пока пузырь сдвигается (прячется клавиатура), ждём, чтобы его координаты не менялись столько
// кадров подряд, но не дольше тайм-аута.
private const val STABLE_FRAMES = 3
private const val SETTLE_TIMEOUT_MS = 600L

// Появление и уход меню — TgMotion (план 9.3): фон 260 мс, пузырь приподнимается, плашка и
// меню выскакивают пружинкой из угла у пузыря; уход — 180 мс.
private const val BUBBLE_LIFT_SCALE = 0.03f
private const val PILL_START_SCALE = 0.4f
private const val MENU_START_SCALE = 0.82f
private val MENU_START_SHIFT = 10.dp

/**
 * Меню долгого нажатия вокруг сообщения, как в Telegram (`ChatActivity.createMenu`).
 *
 * Сообщение рисуется целиком поверх размытого фона, обрезанное только полосой ленты между
 * шапкой и полем ввода. Это не снимок, а собственный слой пузыря ([MessageActionsAnchor.layerFor]),
 * нарисованный второй раз в том же окне: форма и хвост те же, кружки, гифки и стикеры играют. Плашка реакций — над
 * видимой частью пузыря, меню — под ней. Если меню под пузырём не влезает, всё вместе поднимается
 * на свободное место сверху, а остаток меню наезжает на пузырь (пузырь не сжимается, меню
 * листается). Под полупрозрачным меню и плашкой виден размытый фон, а не чёткий пузырь.
 */
@Composable
fun MessageActionsOverlay(
    target: ActionListState.Target.Success,
    anchor: MessageActionsAnchor,
    onSelectAction: (TimelineItemAction, TimelineItem.Event) -> Unit,
    onEmojiReactionClick: (String, TimelineItem.Event) -> Unit,
    onCustomReactionClick: (TimelineItem.Event) -> Unit,
    // Правка форка (фаза 3): пикер эмодзи разворачивается прямо в оверлее по «+», а не
    // шторкой снизу. Состояние и рендерер прокинуты из MessagesView.
    customReactionState: CustomReactionState,
    emojiKeyboardRenderer: EmojiKeyboardRenderer,
    onSelectEmoji: (EventOrTransactionId, Emoji) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    // V1 final: who read the user's message, shown first in the menu.
    readers: ImmutableList<ReadReceiptData> = persistentListOf(),
    otherMembersCount: Long? = null,
    emojiPacks: List<ImagePack> = emptyList(),
) {
    val event = target.event
    val eventKey = event.id.value
    var bubbleRect by remember { mutableStateOf(anchor.unclippedBoundsFor(eventKey)) }
    var isSettled by remember { mutableStateOf(false) }
    // Оверлей живёт в окне чата, а не в попапе: только так слой пузыря можно нарисовать живым.
    // Поэтому до снимка фона он не рисует ничего, иначе сам попал бы в размытие. Снимаем фон,
    // когда лента встала на место: иначе в размытие попадала уезжающая клавиатура.
    var backdrop by remember { mutableStateOf<ImageBitmap?>(null) }
    val context = LocalContext.current
    val backdropAlpha = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    val pillIn = remember { Animatable(0f) }
    val menuIn = remember { Animatable(0f) }
    val popAlpha = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var isClosing by remember { mutableStateOf(false) }
    LaunchedEffect(eventKey) {
        // Клавиатура могла ещё уезжать, и лента вместе с ней: берём место пузыря, когда оно
        // перестало меняться.
        val start = System.currentTimeMillis()
        var stableFrames = 0
        var last = anchor.unclippedBoundsFor(eventKey)
        while (stableFrames < STABLE_FRAMES && System.currentTimeMillis() - start < SETTLE_TIMEOUT_MS) {
            withFrameNanos { }
            val current = anchor.unclippedBoundsFor(eventKey)
            if (current == last) stableFrames++ else stableFrames = 0
            last = current
        }
        bubbleRect = last
        backdrop = captureBlurredBackdrop(context)
        isSettled = true
        coroutineScope {
            launch { backdropAlpha.animateTo(1f, TgMotion.tween(TgMotion.MENU_DIM_MS, TgMotion.Std)) }
            launch { lift.animateTo(1f, TgMotion.tween(TgMotion.MENU_IN_MS)) }
            launch { pillIn.animateTo(1f, TgMotion.tween(TgMotion.MENU_IN_MS, TgMotion.Pop, TgMotion.MENU_REACTIONS_DELAY_MS)) }
            launch { menuIn.animateTo(1f, TgMotion.tween(TgMotion.MENU_IN_MS, TgMotion.Pop, TgMotion.MENU_LIST_DELAY_MS)) }
            launch { popAlpha.animateTo(1f, TgMotion.tween(TgMotion.POP_FADE_MS, TgMotion.Std, TgMotion.MENU_LIST_DELAY_MS)) }
        }
    }

    fun dismiss() {
        if (isClosing) return
        isClosing = true
        scope.launch {
            val out = TgMotion.tween<Float>(TgMotion.MENU_OUT_MS, TgMotion.Exit)
            coroutineScope {
                launch { backdropAlpha.animateTo(0f, out) }
                launch { lift.animateTo(0f, TgMotion.tween(TgMotion.MENU_OUT_MS)) }
                launch { pillIn.animateTo(0f, out) }
                launch { menuIn.animateTo(0f, out) }
                launch { popAlpha.animateTo(0f, out) }
            }
            onDismiss()
        }
    }
    BackHandler(onBack = ::dismiss)

    run {
        // Всё считаем в координатах экрана: корень оверлея может начинаться не в его углу.
        var popupOrigin by remember { mutableStateOf<Offset?>(null) }
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { popupOrigin = it.positionOnScreen() }
                // Перехватывает и жесты: лента под меню не листается (в Telegram она заморожена).
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        ) {
            val backdropBitmap = backdrop
            if (backdropBitmap != null) {
                Image(
                    bitmap = backdropBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = backdropAlpha.value },
                )
            } else if (isSettled) {
                // Снимок не получился (до Android 8 его нет): обычное затемнение.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = backdropAlpha.value }
                        .background(Color.Black.copy(alpha = 0.5f))
                )
            }
            if (!isSettled) return@BoxWithConstraints
            val origin = popupOrigin ?: return@BoxWithConstraints
            val rect = bubbleRect?.translate(-origin.x, -origin.y) ?: return@BoxWithConstraints
            val bandTop = anchor.visibleTopPx - origin.y
            val bandBottom = anchor.visibleBottomPx - origin.y

            // Пикер активен, только если его состояние загружено ИМЕННО для этого сообщения:
            // иначе стухшее состояние от прошлого «+» развернуло бы пикер сразу при открытии.
            val pickerTarget = (customReactionState.target as? CustomReactionState.Target.Success)
                ?.takeIf { it.event.eventOrTransactionId == event.eventOrTransactionId }

            val density = LocalDensity.current
            val statusBarTop = WindowInsets.statusBars.getTop(density)
            val navBarBottom = WindowInsets.navigationBars.getBottom(density)
            val edgePx = with(density) { SCREEN_EDGE_PADDING.roundToPx() }
            val gapPx = with(density) { GAP.roundToPx() }
            val cornerPx = with(density) { MENU_CORNER.toPx() }
            val visibleTop = rect.top.coerceAtLeast(bandTop).roundToInt()
            val visibleBottom = rect.bottom.coerceAtMost(bandBottom).roundToInt().coerceAtLeast(visibleTop)
            val bubbleLeft = rect.left.roundToInt()
            val bubbleRight = rect.right.roundToInt()
            // Где легли плашка и меню (в координатах пузыря): там вместо чёткого пузыря — фон.
            var coveredRects by remember { mutableStateOf(emptyList<Rect>()) }
            // How far the layout lifted the bubble to make room for the menu: the bubble starts at
            // its place in the timeline and travels there while the menu opens.
            var liftShift by remember { mutableIntStateOf(0) }
            val sideX = if (event.isMine) 1f else 0f
            val menuShiftPx = with(density) { MENU_START_SHIFT.toPx() }

            Layout(
                content = {
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                val p = lift.value
                                translationY = liftShift * (1f - p)
                                val scale = 1f + BUBBLE_LIFT_SCALE * p
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = TransformOrigin(sideX, 1f)
                            }
                            .drawBehind {
                            // Слой берём на каждой отрисовке: строка ленты могла пересоздать его.
                            val bubbleLayer = anchor.layerFor(eventKey) ?: return@drawBehind
                            val holes = Path().apply {
                                coveredRects.forEach { addRoundRect(RoundRect(it, CornerRadius(cornerPx))) }
                            }
                            clipRect(top = visibleTop - rect.top, bottom = visibleBottom - rect.top) {
                                clipPath(holes, clipOp = ClipOp.Difference) {
                                    drawLayer(bubbleLayer)
                                }
                            }
                        },
                    )
                    if (pickerTarget != null) {
                        val allowed = target.channelReactions
                        if (allowed != null) {
                            ChannelReactionGrid(allowed) { key ->
                                onEmojiReactionClick(key, pickerTarget.event)
                                dismiss()
                            }
                        } else EmojiPickerPanel(
                            target = pickerTarget,
                            emojiKeyboardRenderer = emojiKeyboardRenderer,
                            onSelectEmoji = { emoji ->
                                onSelectEmoji(pickerTarget.event.eventOrTransactionId, emoji)
                                dismiss()
                            },
                            emojiPacks = emojiPacks,
                            onSelectEmote = { url ->
                                onEmojiReactionClick(url, pickerTarget.event)
                                dismiss()
                            },
                        )
                    } else {
                        if (target.displayEmojiReactions) {
                            ReactionPill(
                                modifier = Modifier.graphicsLayer {
                                    val scale = PILL_START_SCALE + (1f - PILL_START_SCALE) * pillIn.value
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = popAlpha.value
                                    transformOrigin = TransformOrigin(if (event.isMine) 0.85f else 0.15f, 1f)
                                },
                                recentEmojis = target.recentEmojis,
                                onEmojiClick = { emoji ->
                                    onEmojiReactionClick(emoji, event)
                                    dismiss()
                                },
                                // «+» не закрывает оверлей: он грузит состояние пикера, после чего
                                // тот разворачивается прямо здесь (ветка pickerTarget выше).
                                onCustomReactionClick = { onCustomReactionClick(event) },
                            )
                        } else {
                            Spacer(modifier = Modifier)
                        }
                        ActionsMenu(
                            modifier = Modifier.graphicsLayer {
                                val p = menuIn.value
                                val scale = MENU_START_SCALE + (1f - MENU_START_SCALE) * p
                                scaleX = scale
                                scaleY = scale
                                translationY = -menuShiftPx * (1f - p)
                                alpha = popAlpha.value
                                transformOrigin = TransformOrigin(sideX, 0f)
                            },
                            target = target,
                            readers = readers,
                            otherMembersCount = otherMembersCount,
                            onActionClick = { action ->
                                onSelectAction(action, event)
                                onDismiss()
                            },
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val minY = statusBarTop + edgePx
                val maxBottom = height - navBarBottom - edgePx
                val bubblePlaceable = measurables[0].measure(
                    Constraints.fixed(rect.width.roundToInt().coerceAtLeast(0), rect.height.roundToInt().coerceAtLeast(0))
                )
                val childConstraints = Constraints(maxWidth = width - 2 * edgePx, maxHeight = (maxBottom - minY).coerceAtLeast(0))

                fun xFor(childWidth: Int): Int {
                    val x = if (event.isMine) bubbleRight - childWidth else bubbleLeft
                    return x.coerceIn(edgePx, (width - edgePx - childWidth).coerceAtLeast(edgePx))
                }

                fun Placeable.rectAt(x: Int, y: Int, shift: Int) =
                    Rect(x - rect.left, y - (rect.top - shift), x - rect.left + width, y - (rect.top - shift) + this.height)

                if (measurables.size == 2) {
                    // Пикер: над сообщением; не влезает — под ним; и там нет места — от верха экрана.
                    val picker = measurables[1].measure(childConstraints)
                    val above = visibleTop - gapPx - picker.height
                    val below = visibleBottom + gapPx
                    val y = when {
                        above >= minY -> above
                        below + picker.height <= maxBottom -> below
                        else -> minY
                    }
                    val x = (width - picker.width) / 2
                    coveredRects = listOf(picker.rectAt(x, y, 0))
                    layout(width, height) {
                        bubblePlaceable.place(bubbleLeft, rect.top.roundToInt())
                        picker.place(x, y)
                    }
                } else {
                    val pill = measurables[1].measure(childConstraints)
                    val pillBlock = if (pill.height > 0) pill.height + gapPx else 0
                    val menu = measurables[2].measure(
                        childConstraints.copy(maxHeight = (maxBottom - minY - pillBlock).coerceAtLeast(0))
                    )
                    // Меню под пузырём не влезает — поднимаем всё на свободное место сверху.
                    val overflow = visibleBottom + gapPx + menu.height - maxBottom
                    val roomAbove = visibleTop - pillBlock - minY
                    val shift = overflow.coerceIn(0, roomAbove.coerceAtLeast(0))
                    val pillY = (visibleTop - shift - pillBlock).coerceAtLeast(minY)
                    val menuMinY = pillY + pillBlock
                    val below = visibleBottom - shift + gapPx
                    val menuY = if (below + menu.height <= maxBottom) below else (maxBottom - menu.height).coerceAtLeast(menuMinY)
                    val pillX = xFor(pill.width)
                    val menuX = xFor(menu.width)
                    coveredRects = listOf(pill.rectAt(pillX, pillY, shift), menu.rectAt(menuX, menuY, shift))
                    liftShift = shift
                    layout(width, height) {
                        bubblePlaceable.place(bubbleLeft, rect.top.roundToInt() - shift)
                        pill.place(pillX, pillY)
                        menu.place(menuX, menuY)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionPill(
    recentEmojis: List<String>,
    onEmojiClick: (String) -> Unit,
    onCustomReactionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .tgGlass(RoundedCornerShape(PILL_CORNER), tint = TgGlassTint.Menu)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        recentEmojis.forEach { emoji ->
            ChannelReactionIcon(emoji, onEmojiClick)
        }
        Icon(
            imageVector = CompoundIcons.ChevronDown(),
            contentDescription = stringResource(CommonStrings.a11y_react_with_other_emojis),
            tint = ElementTheme.colors.iconSecondary,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onCustomReactionClick)
                .padding(8.dp),
        )
    }
}

@Composable
private fun ChannelReactionGrid(keys: List<String>, onSelect: (String) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(40.dp),
        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)
            .clip(RoundedCornerShape(MENU_CORNER)).background(larpgramActionSheetColor()),
    ) {
        items(keys) { key -> ChannelReactionIcon(key, onSelect) }
    }
}

@Composable
private fun ChannelReactionIcon(key: String, onSelect: (String) -> Unit) {
    val modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onSelect(key) }.padding(6.dp)
    if (key.startsWith("mxc://")) {
        AsyncImage(model = MediaRequestData(MediaSource(key), MediaRequestData.Kind.Content), contentDescription = key, modifier = modifier.size(25.dp))
    } else {
        Text(text = key, style = ElementTheme.typography.fontHeadingMdRegular, modifier = modifier)
    }
}

// Развёрнутый пикер эмодзи (та же сетка, что в шторке реакций, только инлайн в оверлее).
// Высота ограничена, чтобы над сообщением осталось место; внутри сетка скроллится сама.
@Composable
private fun EmojiPickerPanel(
    target: CustomReactionState.Target.Success,
    emojiKeyboardRenderer: EmojiKeyboardRenderer,
    onSelectEmoji: (Emoji) -> Unit,
    emojiPacks: List<ImagePack>,
    onSelectEmote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .clip(RoundedCornerShape(MENU_CORNER))
            .background(larpgramActionSheetColor()),
    ) {
        val customSections = emojiPacks.map { pack ->
            EmojiKeyboardSection(pack.displayName.orEmpty(), pack.emoticons.map { image ->
                EmojiKeyboardItem("${image.bestDescription} ${image.shortcode}", onSelect = { onSelectEmote(image.url) }) { imageModifier ->
                    StickerImage(image, imageModifier)
                }
            })
        }
        emojiKeyboardRenderer.Render(
            state = target.emojiPickerState,
            onSelectEmoji = onSelectEmoji,
            onSearchFocusChange = {},
            modifier = Modifier.fillMaxSize(),
            customSections = customSections,
        )
    }
}

@Composable
private fun ActionsMenu(
    target: ActionListState.Target.Success,
    readers: ImmutableList<ReadReceiptData>,
    otherMembersCount: Long?,
    onActionClick: (TimelineItemAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val event = target.event
    Column(
        modifier = modifier
            .width(IntrinsicSize.Max)
            .widthIn(min = MENU_MIN_WIDTH, max = MENU_WIDTH)
            .tgGlass(RoundedCornerShape(MENU_CORNER), tint = TgGlassTint.Menu)
            // Высоту ограничивает оверлей: всё, что не влезло между плашкой и низом экрана, листается.
            .verticalScroll(rememberScrollState()),
    ) {
        val deliveryState = event.deliveryStateForMenu()
        if (event.isMine && readers.isNotEmpty()) {
            // V1 final: who read it and when; a thick separator before the actions.
            TgReadReceiptsSection(readers = readers, otherMembersCount = otherMembersCount)
            HorizontalDivider(thickness = 8.dp, color = if (ElementTheme.isLightTheme) Color(0x0F3C2878) else Color(0x33000000))
        } else if (event.isMine && deliveryState != null) {
            DeliveryStatusRow(state = deliveryState, sentTime = target.sentTimeFull)
            HorizontalDivider()
        }
        target.actions.forEach { action ->
            TgMenuItem(
                action = action,
                onClick = { onActionClick(action) },
            )
        }
    }
}

@Composable
private fun TgMenuItem(
    action: TimelineItemAction,
    onClick: () -> Unit,
) {
    val color = if (action.destructive) ElementTheme.colors.textCriticalPrimary else ElementTheme.colors.textPrimary
    val iconColor = if (action.destructive) ElementTheme.colors.iconCriticalPrimary else ElementTheme.colors.iconSecondary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(MENU_ITEM_HEIGHT)
            .clickable(onClick = onClick)
            .padding(horizontal = MENU_ITEM_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            resourceId = action.icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(MENU_ICON_SIZE),
        )
        Spacer(modifier = Modifier.width(MENU_TEXT_START - MENU_ICON_SIZE))
        Text(
            text = stringResource(id = action.titleRes),
            color = color,
            style = LarpgramType.listItem.copy(fontSize = LarpgramType.field.fontSize * (16f / 17f)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
