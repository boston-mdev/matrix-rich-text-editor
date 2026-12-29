/*
 * Copyright 2026 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.internal.view

import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import io.element.android.wysiwyg.view.spans.QuoteSpan
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuoteSpacingLayoutTest {
    @Test
    fun quoteSpacingIsOnlyReportedForTheFirstAndLastLineOfTheQuote() {
        val span = QuoteSpan(
            Color.RED, 4, 6, 0,
            marginTop = 8, marginBottom = 6, paddingTop = 4, paddingBottom = 3,
        )
        val text = SpannableString("before\nfirst\nsecond\nafter").apply {
            setSpan(span, 7, 19, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(), 1000).build()

        assertThat(layout.lineCount, equalTo(4))
        assertThat(layout.getQuoteTopSpacing(text, 0), equalTo(0))
        assertThat(layout.getQuoteTopSpacing(text, 1), equalTo(12))
        assertThat(layout.getQuoteTopSpacing(text, 2), equalTo(0))
        assertThat(layout.getQuoteBottomSpacing(text, 1), equalTo(0))
        assertThat(layout.getQuoteBottomSpacing(text, 2), equalTo(9))
        assertThat(layout.getQuoteBottomSpacing(text, 3), equalTo(0))
    }
}
