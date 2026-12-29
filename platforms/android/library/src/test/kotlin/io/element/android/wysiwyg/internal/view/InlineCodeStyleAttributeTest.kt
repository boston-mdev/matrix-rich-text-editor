/*
 * Copyright 2026 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.internal.view

import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import io.element.android.wysiwyg.R
import io.element.android.wysiwyg.view.InlineCodeStyleConfig
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class InlineCodeStyleAttributeTest {
    private val density get() = Resources.getSystem().displayMetrics.density

    @Test
    fun defaultInlineCodeBackgroundIsGrayWithCornerRadiusOf5() {
        val config = InlineCodeStyleConfig(horizontalPadding = 1, verticalPadding = 1, relativeTextSize = 1f)

        assertThat(config.backgroundColor, equalTo(0xFF888888.toInt()))
        assertThat(config.cornerRadius, equalTo(3f))
        val single = config.singleLineBg as GradientDrawable
        assertThat(single.color?.defaultColor, equalTo(0xFF888888.toInt()))
        assertThat(single.cornerRadii!!.toList(), equalTo(List(8) { 3f * density }))
    }

    @Test
    fun defaultAttributesAreReadByBothViews() {
        val context = RuntimeEnvironment.getApplication()
        val attrs = Robolectric.buildAttributeSet().build()

        val editorStyle = EditorEditTextAttributeReader(context, attrs).styleConfig.inlineCode
        val textViewStyle = EditorStyledTextViewAttributeReader(context, attrs).inlineCodeStyleConfig

        for (style in listOf(editorStyle, textViewStyle)) {
            assertThat(style.backgroundColor, equalTo(0xFF888888.toInt()))
            assertThat(style.cornerRadius, equalTo(3f))
        }
    }

    @Test
    fun customColorAndCornerRadiusCreateTheBackgroundDrawables() {
        val context = RuntimeEnvironment.getApplication()
        val attrs = Robolectric.buildAttributeSet()
            .addAttribute(R.attr.inlineCodeBackgroundColor, "#ff0000")
            .addAttribute(R.attr.inlineCodeCornerRadius, "8dp")
            .build()

        val editorStyle = EditorEditTextAttributeReader(context, attrs).styleConfig.inlineCode
        val textViewStyle = EditorStyledTextViewAttributeReader(context, attrs).inlineCodeStyleConfig

        for (style in listOf(editorStyle, textViewStyle)) {
            assertThat(style.backgroundColor, equalTo(Color.RED))
            assertThat(style.cornerRadius, equalTo(8f))
            val radius = 8f * density
            assertThat((style.singleLineBg as GradientDrawable).color?.defaultColor, equalTo(Color.RED))
            assertThat((style.singleLineBg as GradientDrawable).cornerRadii!!.toList(), equalTo(List(8) { radius }))
            // Only the outer corners of multi line inline code are rounded
            assertThat(
                (style.multiLineBgLeft as GradientDrawable).cornerRadii!!.toList(),
                equalTo(listOf(radius, radius, 0f, 0f, 0f, 0f, radius, radius)),
            )
            assertThat(
                (style.multiLineBgMid as GradientDrawable).cornerRadii!!.toList(),
                equalTo(List(8) { 0f }),
            )
            assertThat(
                (style.multiLineBgRight as GradientDrawable).cornerRadii!!.toList(),
                equalTo(listOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)),
            )
        }
    }
}
