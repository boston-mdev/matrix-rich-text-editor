/*
 * Copyright 2026 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.view

import android.content.res.Resources
import android.graphics.drawable.GradientDrawable
import androidx.annotation.ColorInt
import androidx.annotation.Dimension

/**
 * Creates the background drawables of inline code from a color and a corner radius.
 *
 * Inline code that spans several lines is drawn with a left, a middle and a right drawable, so the
 * corners are only rounded on the outer sides of the text.
 */
object InlineCodeBackgrounds {
    const val DEFAULT_COLOR: Int = 0xFF888888.toInt()
    const val DEFAULT_CORNER_RADIUS_DP: Float = 3f

    /** Background for inline code that fits in a single line, with all corners rounded. */
    fun singleLine(
        @ColorInt color: Int,
        @Dimension(unit = Dimension.DP) cornerRadius: Float,
    ) = create(color, cornerRadius, left = true, right = true)

    /** Background for the first line of inline code that spans several lines. */
    fun multiLineLeft(
        @ColorInt color: Int,
        @Dimension(unit = Dimension.DP) cornerRadius: Float,
    ) = create(color, cornerRadius, left = true, right = false)

    /** Background for the lines in the middle of inline code that spans several lines. */
    fun multiLineMid(
        @ColorInt color: Int,
        @Dimension(unit = Dimension.DP) cornerRadius: Float,
    ) = create(color, cornerRadius, left = false, right = false)

    /** Background for the last line of inline code that spans several lines. */
    fun multiLineRight(
        @ColorInt color: Int,
        @Dimension(unit = Dimension.DP) cornerRadius: Float,
    ) = create(color, cornerRadius, left = false, right = true)

    private fun create(
        @ColorInt color: Int,
        cornerRadiusDp: Float,
        left: Boolean,
        right: Boolean,
    ): GradientDrawable {
        val radius = cornerRadiusDp * Resources.getSystem().displayMetrics.density
        val l = if (left) radius else 0f
        val r = if (right) radius else 0f
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadii = floatArrayOf(l, l, r, r, r, r, l, l)
        }
    }
}
