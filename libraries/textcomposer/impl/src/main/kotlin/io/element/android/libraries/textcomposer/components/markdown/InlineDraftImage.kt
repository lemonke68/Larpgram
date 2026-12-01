/*
 * Copyright (c) 2026 Larpgram.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.textcomposer.components.markdown

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.Spannable
import android.text.style.ReplacementSpan
import androidx.core.text.getSpans

private val inlineImageToken = Regex(":tg_[a-zA-Z0-9_-]{1,64}:")

internal class InlineDraftImage(val image: Drawable?) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
        paint.textSize.toInt().coerceAtLeast(1)

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        if (image == null) {
            canvas.drawText("☺", x, y.toFloat(), paint)
            return
        }
        val size = getSize(paint, text, start, end, null)
        val save = canvas.save()
        val metrics = paint.fontMetrics
        canvas.translate(x, y + (metrics.ascent + metrics.descent - size) / 2f)
        image.setBounds(0, 0, size, size)
        image.draw(canvas)
        canvas.restoreToCount(save)
    }
}

internal fun Editable.updateInlineImages(images: Map<String, Drawable?>) {
    val existing = getSpans<InlineDraftImage>().associateByTo(mutableMapOf()) { getSpanStart(it) }
    if (images.isNotEmpty()) {
        for (match in inlineImageToken.findAll(this)) {
            if (match.value !in images) continue
            val start = match.range.first
            val end = match.range.last + 1
            val image = images[match.value]
            val previous = existing.remove(start)
            if (previous != null && previous.image === image && getSpanEnd(previous) == end) continue
            previous?.let(::removeSpan)
            setSpan(InlineDraftImage(image), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    existing.values.forEach(::removeSpan)
}
