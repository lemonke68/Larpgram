/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2022-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.model.event

import io.element.android.features.messages.impl.messagecomposer.CustomEmojiPart
import io.element.android.libraries.htmlrenderer.api.DocumentNode
import io.element.android.libraries.matrix.ui.messages.toPlainText
import org.jsoup.nodes.Document

data class TimelineItemTextContent(
    override val body: String,
    override val htmlDocument: Document?,
    override val formattedBody: CharSequence,
    override val isEdited: Boolean,
    override val messageTree: DocumentNode? = null,
    val customEmoji: List<CustomEmojiPart> = emptyList(),
) : TimelineItemTextBasedContent {
    override val type: String = "TimelineItemTextContent"
    override val plainText: String = if (customEmoji.isEmpty()) htmlDocument?.toPlainText() ?: body else body

    // Правка форка: do not parse emoji data during composition or repeat it for each bubble consumer.
    override val isEmojiOnly: Boolean = if (customEmoji.isEmpty()) {
        computeIsEmojiOnly()
    } else {
        customEmoji.filterNot { it is CustomEmojiPart.Text && it.text.isBlank() }.singleOrNull() is CustomEmojiPart.Image
    }
}
