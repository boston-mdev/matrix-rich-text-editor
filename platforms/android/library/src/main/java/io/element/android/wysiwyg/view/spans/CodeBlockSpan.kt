/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.view.spans

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.style.*
import android.graphics.Typeface
import androidx.annotation.ColorInt
import androidx.annotation.FloatRange
import androidx.annotation.Px

/**
 * Code block (```some code``` in Markdown, <pre> in HTML) Span that applies a monospaced font style
 * and adds an extra padding to the top and bottom of the paragraph.
 */
class CodeBlockSpan(
    @Px private val leadingMargin: Int,
    @Px private val verticalPadding: Int,
    @FloatRange(from = 0.0) relativeSizeProportion: Float =
        CodeSpanConstants.DEFAULT_RELATIVE_SIZE_PROPORTION,
    @Px private val topPadding: Int = 0,
    /** Width of the line number digits, 0 hides the line numbers. */
    @Px private val lineNumberWidth: Int = 0,
    @Px private val lineNumberGap: Int = 0,
    private val lineNumberTextSize: Float = 0f,
    @ColorInt private val lineNumberTextColor: Int = 0,
    @ColorInt internal val lineColumnBackgroundColor: Int = 0,
    /** Space kept outside the background, above the first line and below the last one. */
    @Px private val verticalMargin: Int = 0,
) : MetricAffectingSpan(), BlockSpan, CodeBlockLikeSpan, LeadingMarginSpan, LineHeightSpan, UpdateAppearance,
    PlainAtRoomMentionDisplaySpan {

    private val monoTypefaceSpan = TypefaceSpan("monospace")
    private val relativeSizeSpan = RelativeSizeSpan(relativeSizeProportion)

    override fun updateDrawState(tp: TextPaint) {
        relativeSizeSpan.updateDrawState(tp)
        monoTypefaceSpan.updateDrawState(tp)
    }

    // Metrics of the code font, so every line of the block gets the same height.
    private var codeFontMetrics: Paint.FontMetricsInt? = null

    override fun updateMeasureState(textPaint: TextPaint) {
        relativeSizeSpan.updateMeasureState(textPaint)
        monoTypefaceSpan.updateMeasureState(textPaint)
        val metrics = Paint.FontMetricsInt()
        textPaint.getFontMetricsInt(metrics)
        codeFontMetrics = metrics
    }

    /**
     * The room the line numbers take on the left of the code: the digits, the same padding on their
     * right as on their left (the leading margin), and the gap to the code.
     */
    private val gutterWidth: Int
        get() = if (lineNumberWidth > 0) lineNumberWidth + leadingMargin + lineNumberGap else 0

    /** Width of the line number column, measured from the left edge of the block background. */
    internal val lineColumnWidth: Int
        get() = if (gutterWidth > 0) leadingMargin + lineNumberWidth + leadingMargin else 0

    /** Extra height above the first line that the background has to skip. */
    internal val topSpacing: Int get() = verticalMargin

    /** Extra height below the last line that the background has to skip. */
    internal val bottomSpacing: Int get() = verticalMargin

    /** All the height added above the first line (padding and margin), that the cursor must not cover. */
    internal val topExtra: Int get() = verticalPadding + topPadding + verticalMargin

    /** All the height added below the last line (padding and margin), that the cursor must not cover. */
    internal val bottomExtra: Int get() = verticalPadding + verticalMargin

    override fun getLeadingMargin(first: Boolean): Int {
        return leadingMargin + gutterWidth
    }

    override fun chooseHeight(
        text: CharSequence,
        start: Int,
        end: Int,
        spanStartV: Int,
        lineHeight: Int,
        fm: Paint.FontMetricsInt,
    ) {
        // A line can mix sizes (the line break at its end, for instance) and come out taller than the
        // others, so every line starts from the metrics of the code font.
        codeFontMetrics?.let {
            fm.top = it.top
            fm.ascent = it.ascent
            fm.descent = it.descent
            fm.bottom = it.bottom
        }
        val spanned = text as Spanned
        // The quotes around the block have a higher priority, so they have already added their margins
        // and paddings to the metrics that were just replaced: add them again.
        for (quote in spanned.getSpans(start, end, QuoteSpan::class.java)) {
            val quoteStart = spanned.getSpanStart(quote)
            val quoteEnd = spanned.getSpanEnd(quote)
            if (quoteStart < 0) continue
            if (start <= quoteStart && quote.topSpacing > 0) {
                fm.ascent -= quote.topSpacing
                fm.top -= quote.topSpacing
            }
            if (end >= quoteEnd && quote.bottomSpacing > 0) {
                fm.descent += quote.bottomSpacing
                fm.bottom += quote.bottomSpacing
            }
        }
        // The 4th parameter of chooseHeight is a vertical position, not a text offset, so the
        // span's own start offset is what identifies its first line.
        val spanStart = spanned.getSpanStart(this)
        val spanEnd = spanned.getSpanEnd(this)
        // The span can begin on the line break that separates it from the previous paragraph, in
        // which case its first line is the one right after it.
        val firstLineStart =
            if (spanStart < spanEnd && spanned[spanStart] == '\n') spanStart + 1 else spanStart
        // Add top padding to first line if needed
        if (start == firstLineStart) {
            fm.ascent -= verticalPadding + topPadding + verticalMargin
            fm.top -= verticalPadding + topPadding + verticalMargin
        }
        // Add bottom padding to last line if needed
        if (end >= spanEnd) {
            fm.descent += verticalPadding + verticalMargin
            fm.bottom += verticalPadding + verticalMargin
        }
    }

    override fun drawLeadingMargin(
        c: Canvas,
        p: Paint,
        x: Int,
        dir: Int,
        top: Int,
        baseline: Int,
        bottom: Int,
        text: CharSequence?,
        start: Int,
        end: Int,
        first: Boolean,
        layout: Layout?
    ) {
        if (gutterWidth == 0 || dir < 0 || layout == null) return
        val spanned = text as? Spanned ?: return
        val spanStart = spanned.getSpanStart(this)
        val spanEnd = spanned.getSpanEnd(this)
        // The span can begin on the line break that separates it from the previous paragraph.
        val firstLineStart =
            if (spanStart < spanEnd && spanned[spanStart] == '\n') spanStart + 1 else spanStart
        var contentEnd = spanEnd
        while (contentEnd > firstLineStart && spanned[contentEnd - 1] == '\n') contentEnd--
        if (start < firstLineStart || start >= contentEnd) return

        // Every line of the layout is numbered, wrapped lines included.
        val number = layout.getLineForOffset(start) - layout.getLineForOffset(firstLineStart) + 1

        val oldSize = p.textSize
        val oldTypeface = p.typeface
        val oldColor = p.color
        val oldAlign = p.textAlign
        p.typeface = Typeface.MONOSPACE
        p.textSize = lineNumberTextSize
        p.color = lineNumberTextColor
        p.textAlign = Paint.Align.RIGHT
        c.drawText(number.toString(), (x + leadingMargin + lineNumberWidth).toFloat(), baseline.toFloat(), p)
        p.textSize = oldSize
        p.typeface = oldTypeface
        p.color = oldColor
        p.textAlign = oldAlign
    }
}
