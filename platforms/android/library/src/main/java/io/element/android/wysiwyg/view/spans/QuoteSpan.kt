/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.view.spans

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Parcel
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan

/**
 * Quote ("> a quote" in Markdown, <blockquote> in HTML) Span that applies margin and an indicator
 * on the start of the paragraph.
 */
class QuoteSpan : MetricAffectingSpan, LeadingMarginSpan {

    private val indicatorColor: Int
    private val indicatorWidth: Int
    private val indicatorPadding: Int
    private val margin: Int
    private val backgroundColor: Int
    private val cornerRadius: Float
    private val isTailIcon: Boolean
    private val tailIconColor: Int

    private val paint = Paint()
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tailPaint = Paint()
    private var rect = Rect()
    private val indicatorPath = Path()
    private val indicatorRadii = FloatArray(8)

    @JvmOverloads constructor(
        indicatorColor: Int,
        indicatorWidth: Int,
        indicatorPadding: Int,
        margin: Int,
        backgroundColor: Int = Color.TRANSPARENT,
        cornerRadius: Float = 0f,
        isTailIcon: Boolean = false,
        tailIconColor: Int = 0xC0A0A0A0.toInt(),
    ): super() {
        this.margin = margin
        this.indicatorWidth = indicatorWidth
        this.indicatorPadding = indicatorPadding
        this.indicatorColor = indicatorColor
        this.backgroundColor = backgroundColor
        this.cornerRadius = cornerRadius
        this.isTailIcon = isTailIcon
        this.tailIconColor = tailIconColor
    }

    constructor(parcel: Parcel): super() {
        indicatorColor = parcel.readInt()
        indicatorWidth = parcel.readInt()
        indicatorPadding = parcel.readInt()
        margin = parcel.readInt()
        backgroundColor = Color.TRANSPARENT
        cornerRadius = 0f
        isTailIcon = false
        tailIconColor = 0xC0A0A0A0.toInt()
    }

    override fun updateDrawState(tp: TextPaint) {}

    override fun updateMeasureState(textPaint: TextPaint) {}

    override fun getLeadingMargin(first: Boolean): Int {
        return margin + indicatorWidth + indicatorPadding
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
        val spanned = text as? Spanned
        val spanStart = spanned?.getSpanStart(this) ?: -1
        val spanEnd = spanned?.getSpanEnd(this) ?: -1
        val hasLayoutBounds = layout != null && spanStart >= 0 && spanEnd > spanStart
        if (layout != null && hasLayoutBounds && (Color.alpha(backgroundColor) != 0 || isTailIcon)) {
            val firstLine = layout.getLineForOffset(spanStart)
            val lastLine = layout.getLineForOffset(spanEnd - 1)
            val quoteTop = layout.getLineTop(firstLine).toFloat()
            val quoteBottom = layout.getLineBottom(lastLine).toFloat()
            val quoteLeft = if (dir > 0) x.toFloat() else 0f
            val quoteRight = if (dir > 0) layout.width.toFloat() else x.toFloat()

            if (quoteRight > quoteLeft) {
                val saveCount = c.save()
                // Draw each visible line's slice so scrolling does not hide the background.
                c.clipRect(quoteLeft, top.toFloat(), quoteRight, bottom.toFloat())
                if (Color.alpha(backgroundColor) != 0) {
                    backgroundPaint.color = backgroundColor
                    c.drawRoundRect(quoteLeft, quoteTop, quoteRight, quoteBottom, cornerRadius, cornerRadius, backgroundPaint)
                }
                if (isTailIcon && layout.getLineForOffset(start) == firstLine) {
                    tailPaint.set(p)
                    tailPaint.style = Paint.Style.FILL
                    tailPaint.color = tailIconColor
                    tailPaint.textAlign = Paint.Align.RIGHT
                    tailPaint.typeface = Typeface.create("serif", Typeface.BOLD)
                    tailPaint.textSize = p.textSize
                    c.drawText("\"", quoteRight, quoteTop - tailPaint.fontMetrics.top, tailPaint)
                }
                c.restoreToCount(saveCount)
            }
        }

        paint.style = Paint.Style.FILL
        paint.color = indicatorColor

        val left: Int
        val right: Int

        if (dir > 0) {
            // Left to right: `x` is the leading (left) edge of the line
            left = x + margin
            right = left + indicatorWidth
        } else {
            // Right to left: `x` is the leading (right) edge of the line, so the margin and the
            // indicator are laid out towards the left instead
            right = x - margin
            left = right - indicatorWidth
        }

        if (cornerRadius > 0f && layout != null && hasLayoutBounds) {
            val quoteTop = layout.getLineTop(layout.getLineForOffset(spanStart))
            val quoteBottom = layout.getLineBottom(layout.getLineForOffset(spanEnd - 1))
            val saveCount = c.save()
            c.clipRect(left, top, right, bottom)
            paint.isAntiAlias = true
            indicatorRadii[0] = cornerRadius
            indicatorRadii[1] = cornerRadius
            indicatorRadii[6] = cornerRadius
            indicatorRadii[7] = cornerRadius
            indicatorPath.reset()
            indicatorPath.addRoundRect(
                left.toFloat(), quoteTop.toFloat(), right.toFloat(), quoteBottom.toFloat(),
                indicatorRadii, Path.Direction.CW,
            )
            c.drawPath(indicatorPath, paint)
            c.restoreToCount(saveCount)
        } else {
            paint.isAntiAlias = false
            rect.set(left, top, right, bottom)
            c.drawRect(rect, paint)
        }
    }
}
