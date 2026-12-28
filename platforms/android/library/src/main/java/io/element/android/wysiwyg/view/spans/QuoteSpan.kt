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
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import kotlin.math.roundToInt

/**
 * Quote ("> a quote" in Markdown, <blockquote> in HTML) Span that applies margin and an indicator
 * on the start of the paragraph.
 *
 * [marginLeft] and [marginRight] are the left (leading) and right (trailing) margins around the quote,
 * mirrored in right-to-left text. [marginRight] only insets the background and the tail icon, it
 * can't change how the text wraps. [marginTop] and [marginBottom] add space above the first line and
 * below the last line of the quote.
 *
 * The padding is the space between the quote and its text: [paddingLeft] adds to the text indent and
 * [paddingTop] and [paddingBottom] add space inside the quote above the first and below the last
 * line. [paddingRight] is kept for completeness but Android can't limit the right edge of the text,
 * so it doesn't change the layout.
 */
class QuoteSpan : MetricAffectingSpan, LeadingMarginSpan, LineHeightSpan {

    private val indicatorColor: Int
    private val indicatorWidth: Int
    private val indicatorPadding: Int
    private val marginLeft: Int
    private val marginRight: Int
    private val marginTop: Int
    private val marginBottom: Int
    private val paddingLeft: Int
    private val paddingTop: Int
    private val paddingRight: Int
    private val paddingBottom: Int
    private val backgroundColor: Int
    private val cornerRadius: Float
    private val isTailIcon: Boolean
    private val tailIconColor: Int
    private val textAlpha: Float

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
        marginLeft: Int,
        backgroundColor: Int = Color.TRANSPARENT,
        cornerRadius: Float = 0f,
        isTailIcon: Boolean = false,
        tailIconColor: Int = 0xC0A0A0A0.toInt(),
        textAlpha: Float = DEFAULT_TEXT_ALPHA,
        marginRight: Int = 0,
        marginTop: Int = 0,
        marginBottom: Int = 0,
        paddingLeft: Int = 0,
        paddingTop: Int = 0,
        paddingRight: Int = 0,
        paddingBottom: Int = 0,
    ): super() {
        this.marginLeft = marginLeft
        this.marginRight = marginRight
        this.marginTop = marginTop
        this.marginBottom = marginBottom
        this.paddingLeft = paddingLeft
        this.paddingTop = paddingTop
        this.paddingRight = paddingRight
        this.paddingBottom = paddingBottom
        this.indicatorWidth = indicatorWidth
        this.indicatorPadding = indicatorPadding
        this.indicatorColor = indicatorColor
        this.backgroundColor = backgroundColor
        this.cornerRadius = cornerRadius
        this.isTailIcon = isTailIcon
        this.tailIconColor = tailIconColor
        this.textAlpha = textAlpha.coerceIn(0f, 1f)
    }

    constructor(parcel: Parcel): super() {
        indicatorColor = parcel.readInt()
        indicatorWidth = parcel.readInt()
        indicatorPadding = parcel.readInt()
        marginLeft = parcel.readInt()
        marginRight = 0
        marginTop = 0
        marginBottom = 0
        paddingLeft = 0
        paddingTop = 0
        paddingRight = 0
        paddingBottom = 0
        backgroundColor = Color.TRANSPARENT
        cornerRadius = 0f
        isTailIcon = false
        tailIconColor = 0xC0A0A0A0.toInt()
        textAlpha = DEFAULT_TEXT_ALPHA
    }

    /**
     * Dims the default text color inside the quote.
     *
     * The quote span has a higher priority than [android.text.style.ForegroundColorSpan], so it is
     * applied first: text with an explicit color then overrides the paint color with its own
     * (fully opaque) color, and only text without any color keeps the dimmed default color.
     */
    override fun updateDrawState(tp: TextPaint) {
        val targetAlpha = (textAlpha * 255f).roundToInt()
        // Never raise the alpha, so nested quotes don't compound and translucent colors stay as is.
        tp.alpha = minOf(Color.alpha(tp.color), targetAlpha)
    }

    override fun updateMeasureState(textPaint: TextPaint) {}

    override fun getLeadingMargin(first: Boolean): Int {
        return marginLeft + indicatorWidth + indicatorPadding + paddingLeft
    }

    /**
     * Adds [marginTop] + [paddingTop] above the first line and [marginBottom] + [paddingBottom]
     * below the last line of the quote.
     */
    override fun chooseHeight(
        text: CharSequence?,
        start: Int,
        end: Int,
        spanstartv: Int,
        lineHeight: Int,
        fm: Paint.FontMetricsInt,
    ) {
        val spanned = text as? Spanned ?: return
        val spanStart = spanned.getSpanStart(this)
        val spanEnd = spanned.getSpanEnd(this)
        if (spanStart < 0) return
        val extraTop = marginTop + paddingTop
        val extraBottom = marginBottom + paddingBottom
        if (start <= spanStart && extraTop > 0) {
            fm.ascent -= extraTop
            fm.top -= extraTop
        }
        if (end >= spanEnd && extraBottom > 0) {
            fm.descent += extraBottom
            fm.bottom += extraBottom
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
        val spanned = text as? Spanned
        val spanStart = spanned?.getSpanStart(this) ?: -1
        val spanEnd = spanned?.getSpanEnd(this) ?: -1
        val hasLayoutBounds = layout != null && spanStart >= 0 && spanEnd > spanStart
        val isFirstLine = if (spanStart >= 0) start <= spanStart else first
        val isLastLine = end >= (if (spanEnd >= 0) spanEnd else text?.length ?: end)
        // The lines get extra space for the top and bottom margins, the quote itself doesn't cover it.
        // The padding stays inside the quote, so only the margins are left out.
        val lineTop = if (isFirstLine) top + marginTop else top
        val lineBottom = if (isLastLine) bottom - marginBottom else bottom
        if (layout != null && hasLayoutBounds && (Color.alpha(backgroundColor) != 0 || isTailIcon)) {
            val firstLine = layout.getLineForOffset(spanStart)
            val lastLine = layout.getLineForOffset(spanEnd - 1)
            val quoteTop = (layout.getLineTop(firstLine) + marginTop).toFloat()
            val quoteBottom = (layout.getLineBottom(lastLine) - marginBottom).toFloat()
            val quoteLeft = if (dir > 0) (x + marginLeft).toFloat() else marginRight.toFloat()
            val quoteRight = if (dir > 0) (layout.width - marginRight).toFloat() else (x - marginLeft).toFloat()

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
            left = x + marginLeft
            right = left + indicatorWidth
        } else {
            // Right to left: `x` is the leading (right) edge of the line, so the margin and the
            // indicator are laid out towards the left instead
            right = x - marginLeft
            left = right - indicatorWidth
        }

        if (cornerRadius > 0f && layout != null && hasLayoutBounds) {
            val quoteTop = layout.getLineTop(layout.getLineForOffset(spanStart)) + marginTop
            val quoteBottom = layout.getLineBottom(layout.getLineForOffset(spanEnd - 1)) - marginBottom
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
            rect.set(left, lineTop, right, lineBottom)
            c.drawRect(rect, paint)
        }
    }

    private companion object {
        const val DEFAULT_TEXT_ALPHA = 0.6f
    }
}
