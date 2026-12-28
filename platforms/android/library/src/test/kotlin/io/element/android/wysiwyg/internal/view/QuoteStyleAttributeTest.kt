/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.internal.view

import android.graphics.Color
import io.element.android.wysiwyg.R
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class QuoteStyleAttributeTest {
    @Test
    fun quoteAttributesAreReadByBothViews() {
        val context = RuntimeEnvironment.getApplication()
        val attrs = Robolectric.buildAttributeSet()
            .addAttribute(R.attr.quoteBackgroundColor, "#ff0000")
            .addAttribute(R.attr.quoteCornerRadius, "8dp")
            .addAttribute(R.attr.quoteIsTailIcon, "true")
            .addAttribute(R.attr.quoteTailIconColor, "#0000ff")
            .build()

        val editorStyle = EditorEditTextAttributeReader(context, attrs).styleConfig.quote
        val textViewStyle = EditorStyledTextViewAttributeReader(context, attrs).quoteStyleConfig

        assertThat(editorStyle, equalTo(textViewStyle))
        assertThat(editorStyle.backgroundColor, equalTo(Color.RED))
        assertThat(editorStyle.cornerRadius, equalTo(8f))
        assertThat(editorStyle.isTailIcon, equalTo(true))
        assertThat(editorStyle.tailIconColor, equalTo(Color.BLUE))
        // Default margins come from the editor styles
        assertThat(editorStyle.marginLeft, equalTo(0f))
        assertThat(editorStyle.marginRight, equalTo(0f))
        assertThat(editorStyle.marginTop, equalTo(0f))
        assertThat(editorStyle.marginBottom, equalTo(0f))
        assertThat(editorStyle.paddingLeft, equalTo(0f))
        assertThat(editorStyle.paddingTop, equalTo(4f))
        assertThat(editorStyle.paddingRight, equalTo(20f))
        assertThat(editorStyle.paddingBottom, equalTo(4f))
    }
}
