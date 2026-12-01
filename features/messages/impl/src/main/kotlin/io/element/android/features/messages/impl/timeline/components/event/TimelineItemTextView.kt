/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import android.text.SpannedString
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.messages.impl.timeline.LocalTimelineEventRendererConfig
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextBasedContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.messages.impl.messagecomposer.CustomEmojiPart
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextBasedContentPreviewParam
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.libraries.androidutils.text.LinkifyHelper
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.LocalMessageTextScale
import io.element.android.libraries.designsystem.theme.LocalOutgoingBubbleContentColor
import io.element.android.libraries.designsystem.theme.LocalOutgoingBubbleLinkColor
import io.element.android.libraries.designsystem.utils.LocalUiTestMode
import io.element.android.libraries.htmlrenderer.api.MentionNodeContent
import io.element.android.libraries.htmlrenderer.api.ui.HtmlMessageContent
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrixmedia.api.MediaRequestData
import io.element.android.libraries.textcomposer.ElementRichTextEditorStyle
import io.element.android.libraries.textcomposer.mentions.LocalMentionSpanUpdater
import io.element.android.libraries.textcomposer.mentions.limitMentionPillWidth
import io.element.android.libraries.ui.common.layout.ContentAvoidingLayout
import io.element.android.libraries.ui.common.layout.ContentAvoidingLayoutData
import io.element.android.wysiwyg.compose.EditorStyledText
import io.element.android.wysiwyg.link.Link

@Composable
fun TimelineItemTextView(
    content: TimelineItemTextBasedContent,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    modifier: Modifier = Modifier,
    onContentLayoutChange: (ContentAvoidingLayoutData) -> Unit = {},
) {
    // The View <-> Compose interop is not working well with Compose UI tests (it loops indefinitely), so we skip it in the UI test mode.
    if (LocalUiTestMode.current) return

    if (content is TimelineItemTextContent && content.customEmoji.isNotEmpty()) {
        InlineEmojiText(content, onLinkClick, modifier, onContentLayoutChange)
        return
    }

    // When the new timeline event renderer is enabled and the message has a parsed tree, render it
    // natively with Compose. Otherwise fall back to the legacy rich text editor view below.
    val messageTree = content.messageTree
    if (LocalTimelineEventRendererConfig.current.isComposeRendererEnabled && messageTree != null) {
        Box(modifier.semantics { contentDescription = content.plainText }) {
            HtmlMessageContent(
                node = messageTree,
                currentUserId = LocalTimelineEventRendererConfig.current.currentUserId,
                onLinkClick = { url, text -> onLinkClick(Link(url = url, text = text)) },
                onLinkLongClick = { url, text -> onLinkLongClick(Link(url = url, text = text)) },
                onMentionClick = { mention ->
                    when (mention) {
                        is MentionNodeContent.Room -> onLinkClick(Link(url = mention.permalinkUrl, text = mention.displayText))
                        is MentionNodeContent.User -> onLinkClick(Link(url = mention.permalinkUrl, text = mention.displayText))
                        is MentionNodeContent.Everyone -> { /* No action for @room mentions */ }
                    }
                },
                onContentLayoutChange = { data ->
                    onContentLayoutChange(
                        ContentAvoidingLayoutData(
                            contentWidth = data.contentWidth,
                            contentHeight = data.contentHeight,
                            nonOverlappingContentWidth = data.nonOverlappingContentWidth,
                            nonOverlappingContentHeight = data.nonOverlappingContentHeight,
                        )
                    )
                },
            )
        }
        return
    }

    // Правка форка: признак переехал в LarpgramBubbleless.kt, по нему же решается пузырь.
    val baseTextStyle = when {
        content.isEmojiOnly -> ElementTheme.typography.fontHeadingXlRegular
        else -> ElementTheme.typography.fontBodyLgRegular
    }
    // Larpgram: масштаб размера текста сообщений из настроек. Тело рисует EditorStyledText (легаси
    // View), и его размер берётся из LocalTextStyle.fontSize (дефолт wysiwyg), поэтому масштабируем
    // именно fontSize стиля — этого достаточно и для обычного текста, и для одиночных эмодзи.
    val messageTextScale = LocalMessageTextScale.current
    val textStyle = if (messageTextScale == 1f) {
        baseTextStyle
    } else {
        baseTextStyle.copy(fontSize = baseTextStyle.fontSize * messageTextScale)
    }
    // Larpgram: inside an outgoing bubble with a user-chosen color, use the contrast color instead
    // of textPrimary so the message stays legible on any bubble color.
    val contentColor = LocalOutgoingBubbleContentColor.current ?: ElementTheme.colors.textPrimary
    CompositionLocalProvider(
        LocalContentColor provides contentColor,
        LocalTextStyle provides textStyle,
    ) {
        val text = getTextWithResolvedMentions(content)
        Box(
            modifier
                .semantics { contentDescription = content.plainText }
                .limitMentionPillWidth(text)
        ) {
            EditorStyledText(
                text = text,
                onLinkClickedListener = onLinkClick,
                onLinkLongClickedListener = onLinkLongClick,
                style = ElementRichTextEditorStyle.textStyle(linkColor = LocalOutgoingBubbleLinkColor.current),
                onTextLayout = ContentAvoidingLayout.measureLegacyLastTextLine(onContentLayoutChange = onContentLayoutChange),
                releaseOnDetach = false,
            )
        }
    }
}

@Composable
private fun InlineEmojiText(
    content: TimelineItemTextContent,
    onLinkClick: (Link) -> Unit,
    modifier: Modifier,
    onContentLayoutChange: (ContentAvoidingLayoutData) -> Unit,
) {
    val linkColor = LocalOutgoingBubbleLinkColor.current ?: ElementTheme.colors.textLinkExternal
    val body = buildAnnotatedString {
        content.customEmoji.forEachIndexed { index, part ->
            when (part) {
                is CustomEmojiPart.Image -> appendInlineContent(index.toString(), part.alt)
                is CustomEmojiPart.Text -> {
                    if (part.url == null) append(part.text)
                    else withLink(
                        LinkAnnotation.Clickable(
                            tag = part.url,
                            styles = TextLinkStyles(style = SpanStyle(color = linkColor)),
                            linkInteractionListener = { onLinkClick(Link(url = part.url, text = part.text)) },
                        ),
                    ) { append(part.text) }
                }
            }
        }
    }
    val images = remember(content.customEmoji) {
        content.customEmoji.mapIndexedNotNull { index, part ->
            if (part !is CustomEmojiPart.Image) return@mapIndexedNotNull null
            val size = if (content.isEmojiOnly) 1.em else 1.35.em
            index.toString() to InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) {
                AsyncImage(
                    model = MediaRequestData(MediaSource(url = part.url), MediaRequestData.Kind.Content),
                    contentDescription = part.alt,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }.toMap()
    }
    val color = LocalOutgoingBubbleContentColor.current ?: ElementTheme.colors.textPrimary
    val style = if (content.isEmojiOnly) ElementTheme.typography.fontHeadingXlRegular else ElementTheme.typography.fontBodyLgRegular
    Text(
        text = body,
        inlineContent = images,
        modifier = modifier,
        color = color,
        style = style.copy(fontSize = style.fontSize * LocalMessageTextScale.current),
        onTextLayout = ContentAvoidingLayout.measureLastTextLine(onContentLayoutChange = onContentLayoutChange),
    )
}

@VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
@Composable
internal fun getTextWithResolvedMentions(content: TimelineItemTextBasedContent): CharSequence {
    val mentionSpanUpdater = LocalMentionSpanUpdater.current
    val bodyWithResolvedMentions = mentionSpanUpdater.rememberMentionSpans(content.formattedBody)
    return SpannedString.valueOf(bodyWithResolvedMentions)
}

@PreviewsDayNight
@Composable
internal fun TimelineItemTextViewPreview(
    @PreviewParameter(TimelineItemTextBasedContentPreviewParam::class) content: TimelineItemTextBasedContent
) = ElementPreview {
    TimelineItemTextView(
        content = content,
        onLinkClick = {},
        onLinkLongClick = {},
    )
}

@Preview
@Composable
internal fun TimelineItemTextViewWithLinkifiedUrlPreview() = ElementPreview {
    val content = aTimelineItemTextContent(
        formattedBody = LinkifyHelper.linkify("The link should end after the first '?' (url: github.com/element-hq/element-x-android/README?)?.")
    )
    TimelineItemTextView(
        content = content,
        onLinkClick = {},
        onLinkLongClick = {},
    )
}

@Preview
@Composable
internal fun TimelineItemTextViewWithLinkifiedUrlAndNestedParenthesisPreview() = ElementPreview {
    val content = aTimelineItemTextContent(
        formattedBody = LinkifyHelper.linkify("The link should end after the '(ME)' ((url: github.com/element-hq/element-x-android/READ(ME)))!")
    )
    TimelineItemTextView(
        content = content,
        onLinkClick = {},
        onLinkLongClick = {},
    )
}
