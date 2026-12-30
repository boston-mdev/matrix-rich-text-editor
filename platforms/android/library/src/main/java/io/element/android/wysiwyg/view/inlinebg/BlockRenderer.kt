/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.view.inlinebg

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.Spanned
import io.element.android.wysiwyg.internal.view.getCodeBlockBottomSpacing
import io.element.android.wysiwyg.internal.view.getCodeBlockTopSpacing
import io.element.android.wysiwyg.internal.view.getQuoteBottomSpacing
import io.element.android.wysiwyg.internal.view.getQuoteTopSpacing
import io.element.android.wysiwyg.view.spans.CodeBlockSpan

/**
 * Helper class to render a single 'block' with a bordered round rectangle as its background.
 */
internal class BlockRenderer(
    private val drawable: Drawable,
    horizontalPadding: Int,
    verticalPadding: Int,
    private val endInset: Int = 0,
): SpanBackgroundRenderer(horizontalPadding, verticalPadding) {

    override fun draw(
        canvas: Canvas,
        layout: Layout,
        startLine: Int,
        endLine: Int,
        startOffset: Int,
        endOffset: Int,
        leadingMargin: Int,
        text: Spanned,
        spanType: Class<*>,
    ) {
        val actualStartLine = startLine.coerceIn(0, layout.lineCount - 1)
        val actualEndLine = endLine.coerceIn(0, layout.lineCount - 1)
        // Quote margins/paddings inflate the line height; keep the block inside them.
        val top = layout.getLineTop(actualStartLine) + layout.getQuoteTopSpacing(text, actualStartLine) +
            layout.getCodeBlockTopSpacing(text, actualStartLine)
        val bottom = layout.getLineBottom(actualEndLine) - layout.getQuoteBottomSpacing(text, actualEndLine) -
            layout.getCodeBlockBottomSpacing(text, actualEndLine)
        drawable.setBounds(
            if (leadingMargin > 0) leadingMargin - horizontalPadding else horizontalPadding,
            top + verticalPadding,
            // The view reserves 2 * endInset after the layout, so the background ends endInset past it.
            layout.width - horizontalPadding * 2 + endInset,
            bottom - verticalPadding * 2
        )
        drawable.draw(canvas)
        drawLineColumn(canvas, layout, text, actualStartLine, actualEndLine)
    }

    /** The line number column: a strip on the left of the block, inside its border. */
    private fun drawLineColumn(
        canvas: Canvas,
        layout: Layout,
        text: Spanned,
        startLine: Int,
        endLine: Int,
    ) {
        val span = text.getSpans(
            layout.getLineStart(startLine),
            layout.getLineEnd(endLine),
            CodeBlockSpan::class.java,
        ).firstOrNull() ?: return
        val columnWidth = span.lineColumnWidth
        if (columnWidth <= 0) return
        val bounds = drawable.bounds
        val density = layout.paint.density.takeIf { it > 0f } ?: 1f
        val inset = density
        val radius = 3f * density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = span.lineColumnBackgroundColor }
        val columnRight = bounds.left + columnWidth
        canvas.save()
        canvas.clipRect(bounds.left.toFloat(), bounds.top.toFloat(), columnRight.toFloat(), bounds.bottom.toFloat())
        // Extends past the clip on the right so only the left corners are rounded.
        canvas.drawRoundRect(
            RectF(bounds.left + inset, bounds.top + inset, columnRight + radius, bounds.bottom - inset),
            radius,
            radius,
            paint,
        )
        canvas.restore()
    }

}
