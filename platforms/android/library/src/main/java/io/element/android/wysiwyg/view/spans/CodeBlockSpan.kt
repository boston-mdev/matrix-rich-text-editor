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
) : MetricAffectingSpan(), BlockSpan, LeadingMarginSpan, LineHeightSpan, UpdateAppearance,
    PlainAtRoomMentionDisplaySpan {

    private val monoTypefaceSpan = TypefaceSpan("monospace")
    private val relativeSizeSpan = RelativeSizeSpan(relativeSizeProportion)

    override fun updateDrawState(tp: TextPaint) {
        relativeSizeSpan.updateDrawState(tp)
        monoTypefaceSpan.updateDrawState(tp)
    }

    override fun updateMeasureState(textPaint: TextPaint) {
        relativeSizeSpan.updateMeasureState(textPaint)
        monoTypefaceSpan.updateMeasureState(textPaint)
    }

    override fun getLeadingMargin(first: Boolean): Int {
        return leadingMargin
    }

    override fun chooseHeight(
        text: CharSequence,
        start: Int,
        end: Int,
        spanStartV: Int,
        lineHeight: Int,
        fm: Paint.FontMetricsInt,
    ) {
        val spanned = text as Spanned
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
            fm.ascent -= verticalPadding + topPadding
            fm.top -= verticalPadding + topPadding
        }
        // Add bottom padding to last line if needed
        if (end >= spanEnd) {
            fm.descent += verticalPadding
            fm.bottom += verticalPadding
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
    ) = Unit
}
