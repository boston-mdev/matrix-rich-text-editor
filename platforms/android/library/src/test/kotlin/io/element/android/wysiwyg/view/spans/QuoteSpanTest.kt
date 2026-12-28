/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.view.spans

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
class QuoteSpanTest {
    @Test
    fun testIndicatorIsDrawnAfterTheMarginInLeftToRightText() {
        val rect = drawLeadingMargin(x = 0, dir = 1)

        assertThat(rect.left, equalTo(MARGIN))
        assertThat(rect.right, equalTo(MARGIN + INDICATOR_WIDTH))
    }

    @Test
    fun testIndicatorIsDrawnBeforeTheMarginInRightToLeftText() {
        val rect = drawLeadingMargin(x = CANVAS_WIDTH, dir = -1)

        assertThat(rect.right, equalTo(CANVAS_WIDTH - MARGIN))
        assertThat(rect.left, equalTo(CANVAS_WIDTH - MARGIN - INDICATOR_WIDTH))
    }

    @Test
    fun testIndicatorHasTheConfiguredWidthInBothDirections() {
        assertThat(drawLeadingMargin(x = 0, dir = 1).width(), equalTo(INDICATOR_WIDTH))
        assertThat(drawLeadingMargin(x = CANVAS_WIDTH, dir = -1).width(), equalTo(INDICATOR_WIDTH))
    }

    @Test
    fun backgroundIsClippedPerLineAndTailIsDrawnOnlyOnFirstLine() {
        val span = QuoteSpan(Color.RED, 4, 6, 10, Color.BLUE, 8f, true, Color.GREEN)
        val text = SpannableString("first\nsecond").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = mockk<Layout> {
            every { width } returns 100
            every { getLineForOffset(0) } returns 0
            every { getLineForOffset(6) } returns 1
            every { getLineForOffset(11) } returns 1
            every { getLineTop(0) } returns 0
            every { getLineBottom(1) } returns 40
        }
        val backgroundColors = mutableListOf<Int>()
        val tailColors = mutableListOf<Int>()
        var tailSize = 0f
        var tailTypeface: Typeface? = null
        val canvas = mockk<Canvas>(relaxed = true) {
            every { drawRoundRect(any<Float>(), any<Float>(), any<Float>(), any<Float>(), any(), any(), any()) } answers {
                if (lastArg<Paint>().color == Color.BLUE) {
                    backgroundColors.add(lastArg<Paint>().color)
                }
            }
            every { drawText(any<String>(), any(), any(), any()) } answers {
                tailColors.add(lastArg<Paint>().color)
                tailSize = lastArg<Paint>().textSize
                tailTypeface = lastArg<Paint>().typeface
            }
        }
        val textPaint = Paint().apply { textSize = 12f }

        span.drawLeadingMargin(canvas, textPaint, 10, 1, 0, 15, 20, text, 0, 6, true, layout)
        span.drawLeadingMargin(canvas, textPaint, 10, 1, 20, 35, 40, text, 6, 12, false, layout)

        verify(exactly = 1) { canvas.clipRect(20f, 0f, 100f, 20f) }
        verify(exactly = 1) { canvas.clipRect(20f, 20f, 100f, 40f) }
        verify(exactly = 2) { canvas.drawRoundRect(20f, 0f, 100f, 40f, 8f, 8f, any()) }
        verify(exactly = 2) { canvas.drawPath(any<Path>(), any()) }
        verify(exactly = 1) { canvas.drawText("\"", 100f, any(), any()) }
        assertThat(backgroundColors, equalTo(listOf(Color.BLUE, Color.BLUE)))
        assertThat(tailColors, equalTo(listOf(Color.GREEN)))
        assertThat(tailSize, equalTo(24f))
        assertThat(tailTypeface, equalTo(Typeface.create("serif", Typeface.BOLD)))
    }

    @Test
    fun backgroundAndTailUseRightToLeftQuoteBounds() {
        val span = QuoteSpan(Color.RED, 4, 6, 10, Color.BLUE, 5f, true, Color.GREEN)
        val text = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = mockk<Layout> {
            every { width } returns 100
            every { getLineForOffset(any()) } returns 0
            every { getLineTop(0) } returns 0
            every { getLineBottom(0) } returns 20
        }
        val canvas = mockk<Canvas>(relaxed = true)

        span.drawLeadingMargin(canvas, Paint(), 90, -1, 0, 10, 20, text, 0, 5, true, layout)

        verify { canvas.drawRoundRect(0f, 0f, 80f, 20f, 5f, 5f, any()) }
        verify { canvas.drawPath(any<Path>(), any()) }
        verify { canvas.drawText("\"", 80f, any(), any()) }
    }

    @Test
    fun defaultStyleDoesNotDrawBackgroundOrTail() {
        val span = QuoteSpan(Color.RED, 4, 6, 10)
        val text = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val canvas = mockk<Canvas>(relaxed = true)

        span.drawLeadingMargin(canvas, Paint(), 0, 1, 0, 10, 20, text, 0, 5, true, mockk())

        verify(exactly = 0) { canvas.drawRoundRect(any<Float>(), any<Float>(), any<Float>(), any<Float>(), any(), any(), any()) }
        verify(exactly = 0) { canvas.drawText(any<String>(), any(), any(), any()) }
        verify(exactly = 1) { canvas.drawRect(any<Rect>(), any()) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun indicatorRoundsOnlyLeftCornersAcrossMultipleLines() {
        for (dir in listOf(1, -1)) {
            val span = QuoteSpan(Color.RED, 20, 6, 0, cornerRadius = 8f)
            val text = SpannableString("first\nsecond").apply {
                setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val layout = mockk<Layout> {
                every { getLineForOffset(0) } returns 0
                every { getLineForOffset(11) } returns 1
                every { getLineTop(0) } returns 0
                every { getLineBottom(1) } returns 40
            }
            val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val x = if (dir > 0) 10 else 30

            span.drawLeadingMargin(canvas, Paint(), x, dir, 0, 15, 20, text, 0, 6, true, layout)
            span.drawLeadingMargin(canvas, Paint(), x, dir, 20, 35, 40, text, 6, 12, false, layout)

            assertThat(Color.alpha(bitmap.getPixel(10, 0)), equalTo(0))
            assertThat(Color.alpha(bitmap.getPixel(10, 39)), equalTo(0))
            assertThat(bitmap.getPixel(29, 0), equalTo(Color.RED))
            assertThat(bitmap.getPixel(29, 39), equalTo(Color.RED))
            assertThat(bitmap.getPixel(10, 19), equalTo(Color.RED))
            assertThat(bitmap.getPixel(10, 20), equalTo(Color.RED))
        }
    }

    @Test
    fun testDefaultTextAlphaIsAppliedToTheTextPaint() {
        val paint = TextPaint().apply { color = Color.BLACK }

        QuoteSpan(indicatorColor = 0, indicatorWidth = 4, indicatorPadding = 6, marginLeft = 10)
            .updateDrawState(paint)

        assertThat(paint.alpha, equalTo(153))
    }

    @Test
    fun testTextAlphaDoesNotCompoundNorRaiseExistingAlpha() {
        val span = QuoteSpan(
            indicatorColor = 0, indicatorWidth = 4, indicatorPadding = 6, marginLeft = 10,
            textAlpha = 0.6f,
        )
        val paint = TextPaint().apply { color = Color.BLACK }
        span.updateDrawState(paint)
        span.updateDrawState(paint)
        assertThat(paint.alpha, equalTo(153))

        val translucent = TextPaint().apply { color = 0x40000000 }
        span.updateDrawState(translucent)
        assertThat(translucent.alpha, equalTo(0x40))
    }

    @Test
    fun marginRightInsetsBackgroundAndTailOnTheTrailingSide() {
        val span = QuoteSpan(
            Color.RED, 4, 6, 0, Color.BLUE, 5f, true, Color.GREEN,
            marginRight = 20,
        )
        val text = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = mockk<Layout> {
            every { width } returns 100
            every { getLineForOffset(any()) } returns 0
            every { getLineTop(0) } returns 0
            every { getLineBottom(0) } returns 20
        }
        val canvas = mockk<Canvas>(relaxed = true)

        span.drawLeadingMargin(canvas, Paint(), 0, 1, 0, 10, 20, text, 0, 5, true, layout)

        verify { canvas.drawRoundRect(0f, 0f, 80f, 20f, 5f, 5f, any()) }
        verify { canvas.drawText("\"", 80f, any(), any()) }
    }

    @Test
    fun marginTopAndBottomInsetBackgroundAndIndicatorOnFirstAndLastLine() {
        val span = QuoteSpan(
            Color.RED, 4, 6, 0, Color.BLUE, 5f, false, Color.GREEN,
            marginTop = 8, marginBottom = 8,
        )
        val text = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = mockk<Layout> {
            every { width } returns 100
            every { getLineForOffset(any()) } returns 0
            every { getLineTop(0) } returns 0
            every { getLineBottom(0) } returns 36
        }
        val canvas = mockk<Canvas>(relaxed = true)

        span.drawLeadingMargin(canvas, Paint(), 0, 1, 0, 26, 36, text, 0, 5, true, layout)

        verify { canvas.drawRoundRect(0f, 8f, 100f, 28f, 5f, 5f, any()) }
    }

    @Test
    fun indicatorIsInsetByVerticalMarginsOnlyOnFirstAndLastLine() {
        val span = QuoteSpan(Color.RED, 4, 6, 0, marginTop = 8, marginBottom = 6)
        val text = SpannableString("first\nsecond").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val rects = mutableListOf<Rect>()
        val canvas = mockk<Canvas>(relaxed = true) {
            every { drawRect(any<Rect>(), any()) } answers { rects.add(Rect(firstArg<Rect>())) }
        }

        span.drawLeadingMargin(canvas, Paint(), 0, 1, 0, 30, 36, text, 0, 6, true, null)
        span.drawLeadingMargin(canvas, Paint(), 0, 1, 36, 60, 72, text, 6, 12, false, null)

        assertThat(rects[0], equalTo(Rect(0, 8, 4, 36)))
        assertThat(rects[1], equalTo(Rect(0, 36, 4, 66)))
    }

    @Test
    fun chooseHeightAddsVerticalMarginsToFirstAndLastLine() {
        val span = QuoteSpan(Color.RED, 4, 6, 0, marginTop = 8, marginBottom = 6)
        val text = SpannableString("first\nsecond").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        fun metrics() = Paint.FontMetricsInt().apply {
            top = -20; ascent = -18; descent = 5; bottom = 6
        }

        val first = metrics().also { span.chooseHeight(text, 0, 6, 0, 0, it) }
        assertThat(listOf(first.top, first.ascent, first.descent, first.bottom), equalTo(listOf(-28, -26, 5, 6)))

        val last = metrics().also { span.chooseHeight(text, 6, 12, 0, 0, it) }
        assertThat(listOf(last.top, last.ascent, last.descent, last.bottom), equalTo(listOf(-20, -18, 11, 12)))

        val single = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val both = metrics().also { span.chooseHeight(single, 0, 5, 0, 0, it) }
        assertThat(listOf(both.top, both.ascent, both.descent, both.bottom), equalTo(listOf(-28, -26, 11, 12)))
    }

    @Test
    fun paddingLeftAddsToTheTextIndentOnly() {
        val span = QuoteSpan(Color.RED, 4, 6, 10, paddingLeft = 5)
        val rect = drawLeadingMargin(span, x = 0, dir = 1)

        assertThat(span.getLeadingMargin(true), equalTo(10 + 4 + 6 + 5))
        assertThat(rect.left, equalTo(10))
        assertThat(rect.right, equalTo(14))
    }

    @Test
    fun chooseHeightAddsPaddingInsideTheMargins() {
        val span = QuoteSpan(
            Color.RED, 4, 6, 0,
            marginTop = 8, marginBottom = 6, paddingTop = 4, paddingBottom = 3,
        )
        val text = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val fm = Paint.FontMetricsInt().apply { top = -20; ascent = -18; descent = 5; bottom = 6 }

        span.chooseHeight(text, 0, 5, 0, 0, fm)

        assertThat(listOf(fm.top, fm.ascent, fm.descent, fm.bottom), equalTo(listOf(-32, -30, 14, 15)))
    }

    @Test
    fun paddingStaysInsideTheBackground() {
        val span = QuoteSpan(
            Color.RED, 4, 6, 0, Color.BLUE, 5f, false, Color.GREEN,
            marginTop = 8, marginBottom = 8, paddingTop = 4, paddingBottom = 4,
        )
        val text = SpannableString("quote").apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = mockk<Layout> {
            every { width } returns 100
            every { getLineForOffset(any()) } returns 0
            every { getLineTop(0) } returns 0
            every { getLineBottom(0) } returns 44
        }
        val canvas = mockk<Canvas>(relaxed = true)

        span.drawLeadingMargin(canvas, Paint(), 0, 1, 0, 30, 44, text, 0, 5, true, layout)

        // Only the margins are left out, the 4px paddings are part of the background
        verify { canvas.drawRoundRect(0f, 8f, 100f, 36f, 5f, 5f, any()) }
    }

    private fun drawLeadingMargin(span: QuoteSpan, x: Int, dir: Int): Rect {
        val drawnRect = slot<Rect>()
        val canvas = mockk<Canvas>(relaxed = true) {
            every { width } returns CANVAS_WIDTH
            every { drawRect(capture(drawnRect), any()) } returns Unit
        }
        span.drawLeadingMargin(
            canvas, Paint(), x, dir, TOP, BASELINE, BOTTOM, "a quote", 0, 7, true, null
        )
        return drawnRect.captured
    }

    private fun drawLeadingMargin(x: Int, dir: Int): Rect {
        val span = QuoteSpan(
            indicatorColor = 0xC0A0A0A0.toInt(),
            indicatorWidth = INDICATOR_WIDTH,
            indicatorPadding = INDICATOR_PADDING,
            marginLeft = MARGIN,
        )
        val drawnRect = slot<Rect>()
        val canvas = mockk<Canvas>(relaxed = true) {
            every { width } returns CANVAS_WIDTH
            every { drawRect(capture(drawnRect), any()) } returns Unit
        }

        span.drawLeadingMargin(
            canvas, Paint(), x, dir, TOP, BASELINE, BOTTOM, "a quote", 0, 7, true, null
        )

        return drawnRect.captured
    }

    companion object {
        private const val CANVAS_WIDTH = 1000
        private const val MARGIN = 10
        private const val INDICATOR_WIDTH = 4
        private const val INDICATOR_PADDING = 6
        private const val TOP = 0
        private const val BASELINE = 10
        private const val BOTTOM = 20
    }
}
