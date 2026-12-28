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

        verify(exactly = 1) { canvas.clipRect(10f, 0f, 100f, 20f) }
        verify(exactly = 1) { canvas.clipRect(10f, 20f, 100f, 40f) }
        verify(exactly = 2) { canvas.drawRoundRect(10f, 0f, 100f, 40f, 8f, 8f, any()) }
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

        verify { canvas.drawRoundRect(0f, 0f, 90f, 20f, 5f, 5f, any()) }
        verify { canvas.drawPath(any<Path>(), any()) }
        verify { canvas.drawText("\"", 90f, any(), any()) }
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

    private fun drawLeadingMargin(x: Int, dir: Int): Rect {
        val span = QuoteSpan(
            indicatorColor = 0xC0A0A0A0.toInt(),
            indicatorWidth = INDICATOR_WIDTH,
            indicatorPadding = INDICATOR_PADDING,
            margin = MARGIN,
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
