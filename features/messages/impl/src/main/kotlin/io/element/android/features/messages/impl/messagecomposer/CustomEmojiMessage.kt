/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import io.element.android.libraries.imagepacks.api.ImagePackImage
import io.element.android.libraries.matrix.api.timeline.item.event.FormattedBody
import io.element.android.libraries.matrix.api.timeline.item.event.MessageFormat
import io.element.android.libraries.textcomposer.model.Message
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

internal val emojiToken = Regex(":tg_[a-zA-Z0-9_-]{1,64}:")
private val mxcUrl = Regex("""mxc://[a-zA-Z0-9.:\[\]-]+/[a-zA-Z0-9_-]+""")
private val markdownParser by lazy { Parser.builder().build() }
private val markdownRenderer by lazy { HtmlRenderer.builder().escapeHtml(true).sanitizeUrls(true).build() }

internal fun customEmojiToken(shortcode: String) = ":tg_${shortcode}:"

internal fun Message.hasCustomEmojiToken() = emojiToken.containsMatchIn(markdown)

internal fun Message.withCustomEmoji(images: List<ImagePackImage>): Message {
    val byToken = images.filter { mxcUrl.matches(it.url) }.associateBy { customEmojiToken(it.shortcode) }
    if (emojiToken.findAll(markdown).none { it.value in byToken }) return this

    val source = html ?: markdownRenderer.render(markdownParser.parse(markdown))
    val document = Jsoup.parseBodyFragment(source)
    document.outputSettings().prettyPrint(false)
    val inserted = mutableSetOf<String>()
    document.body().getAllElements().flatMap(Element::textNodes).forEach { node ->
        if ((node.parent() as? Element)?.closest("code, pre") != null) return@forEach
        val text = node.wholeText
        var index = 0
        for (match in emojiToken.findAll(text)) {
            val image = byToken[match.value] ?: continue
            node.before(TextNode(text.substring(index, match.range.first)))
            node.before(
                Element("img").attr("data-mx-emoticon", "").attr("src", image.url)
                    .attr("alt", image.bestDescription).attr("height", "24"),
            )
            inserted += match.value
            index = match.range.last + 1
        }
        if (index > 0) node.text(text.substring(index))
    }
    if (inserted.isEmpty()) return this
    return copy(
        markdown = emojiToken.replace(markdown) { match ->
            if (match.value in inserted) byToken.getValue(match.value).bestDescription else match.value
        },
        html = document.body().html().trimEnd(),
    )
}

sealed interface CustomEmojiPart {
    data class Text(val text: String, val url: String? = null) : CustomEmojiPart
    data class Image(val url: String, val alt: String) : CustomEmojiPart
}

internal fun FormattedBody.customEmojiParts(originalEventJson: String?): List<CustomEmojiPart> {
    if (format != MessageFormat.HTML || !body.contains("<img", ignoreCase = true)) return emptyList()

    // Ruma keeps safe MXC images and removes the data-mx-emoticon attribute.
    // Read the original marker when the event is available, including for edits.
    val rawContent = originalEventJson?.let {
        runCatching { (Json.parseToJsonElement(it) as? JsonObject)?.get("content") as? JsonObject }.getOrNull()
    }
    val rawBody = ((rawContent?.get("m.new_content") as? JsonObject ?: rawContent)
        ?.get("formatted_body") as? JsonPrimitive)?.content
    val html = Jsoup.parseBodyFragment(rawBody ?: body).body()
    val parts = buildList {
        fun read(node: Node, url: String? = null) {
            when (node) {
                is TextNode -> add(CustomEmojiPart.Text(node.wholeText, url))
                is Element -> when (node.normalName()) {
                    "mx-reply", "script", "style", "template" -> Unit
                    "img" -> {
                        val alt = node.attr("alt").ifBlank { "☺" }
                        val src = node.attr("src")
                        if ((rawBody == null || node.hasAttr("data-mx-emoticon")) && mxcUrl.matches(src)) add(CustomEmojiPart.Image(src, alt))
                        else add(CustomEmojiPart.Text(alt))
                    }
                    "br" -> add(CustomEmojiPart.Text("\n"))
                    "a" -> {
                        val href = node.attr("href").takeIf { it.startsWith("https://") || it.startsWith("http://") }
                        node.childNodes().forEach { read(it, href) }
                    }
                    else -> {
                        node.childNodes().forEach { read(it, url) }
                        if (node.normalName() in setOf("p", "div", "li") && node.nextElementSibling() != null) {
                            add(CustomEmojiPart.Text("\n"))
                        }
                    }
                }
            }
        }
        html.childNodes().forEach { read(it) }
    }
    return parts.takeIf { it.any { part -> part is CustomEmojiPart.Image } }.orEmpty()
}
