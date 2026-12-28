/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.view

import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.Dimension
import androidx.annotation.FloatRange
import androidx.annotation.Px
import io.element.android.wysiwyg.EditorEditText


/**
 * Style configuration for the [EditorEditText].
 *
 * @property bulletList A custom style for bullet lists.
 * @property codeBlock A custom style for code blocks.
 * @property inlineCode A custom style for inline code.
 * @property pill A custom style for pills.
 * @property quote A custom style for block quotes.
 */
data class StyleConfig(
    val bulletList: BulletListStyleConfig,

    val inlineCode: InlineCodeStyleConfig,

    val codeBlock: CodeBlockStyleConfig,

    val pill: PillStyleConfig,

    val quote: QuoteStyleConfig = QuoteStyleConfig(),
)

/**
 * Style configuration for quotes.
 *
 * @property indicatorColor The color of the quote indicator.
 * @property indicatorWidth The width of the quote indicator, in dp.
 * @property indicatorPadding The spacing between the indicator and text, in dp.
 * @property marginLeft The margin on the left (leading side) of the quote, in dp. Mirrored in RTL.
 * @property marginRight The margin on the right (trailing side) of the quote, in dp. Mirrored in RTL.
 * It insets the background and tail icon, it doesn't change how the text wraps.
 * @property marginTop The margin above the quote, in dp.
 * @property marginBottom The margin below the quote, in dp.
 * @property paddingLeft The padding between the indicator and the text, on top of [indicatorPadding], in dp.
 * @property paddingTop The padding between the top of the quote and its first line of text, in dp.
 * @property paddingRight The padding between the text and the right (trailing) side of the quote, in dp.
 * Android can't limit the right edge of a paragraph, so this doesn't change how the text wraps.
 * @property paddingBottom The padding between the last line of text and the bottom of the quote, in dp.
 * The padding values are given in (left, top, right, bottom) order and left/right are mirrored in RTL.
 * @property backgroundColor The background color of the quote.
 * @property cornerRadius The background corner radius, in dp.
 * @property isTailIcon Whether to draw a quotation mark at the top right.
 * @property tailIconColor The color of the quotation mark.
 * @property textAlpha The opacity (0..1) applied to the default text color inside the quote.
 * Text that has an explicit color (e.g. a text color format) keeps that color untouched.
 */
data class QuoteStyleConfig(
    @ColorInt val indicatorColor: Int = 0xC0A0A0A0.toInt(),
    @Dimension(unit = Dimension.DP) val indicatorWidth: Float = 4f,
    @Dimension(unit = Dimension.DP) val indicatorPadding: Float = 6f,
    @Dimension(unit = Dimension.DP) val marginLeft: Float = 0f,
    @Dimension(unit = Dimension.DP) val marginRight: Float = 0f,
    @Dimension(unit = Dimension.DP) val marginTop: Float = 0f,
    @Dimension(unit = Dimension.DP) val marginBottom: Float = 0f,
    @Dimension(unit = Dimension.DP) val paddingLeft: Float = 0f,
    @Dimension(unit = Dimension.DP) val paddingTop: Float = 4f,
    @Dimension(unit = Dimension.DP) val paddingRight: Float = 20f,
    @Dimension(unit = Dimension.DP) val paddingBottom: Float = 4f,
    @ColorInt val backgroundColor: Int = android.graphics.Color.TRANSPARENT,
    @Dimension(unit = Dimension.DP) val cornerRadius: Float = 0f,
    val isTailIcon: Boolean = false,
    @ColorInt val tailIconColor: Int = 0xC0A0A0A0.toInt(),
    @FloatRange(from = 0.0, to = 1.0) val textAlpha: Float = 0.6f,
)

/**
 * Style configuration for the bullet list.
 *
 * @property bulletGapWidth The gap width between the bullet and the text.
 * @property bulletRadius The radius of the bullet.
 */
data class BulletListStyleConfig(
    @Px val bulletGapWidth: Float,
    @Px val bulletRadius: Float,
)

/**
 * Style configuration for the inline code.
 *
 * @property horizontalPadding The horizontal padding to apply
 * @property verticalPadding The vertical padding to apply
 * @property relativeTextSize The relative font scale to apply to code text
 * @property singleLineBg The background drawable to apply for single line code blocks
 * @property multiLineBgLeft The background drawable to apply for the left side of multi line inline code
 * @property multiLineBgMid The background drawable to apply for the middle of multi line inline code
 * @property multiLineBgRight The background drawable to apply for the right side of multi line inline code
 */
data class InlineCodeStyleConfig(
    @Px val horizontalPadding: Int,
    @Px val verticalPadding: Int,
    val relativeTextSize: Float,
    val singleLineBg: Drawable,
    val multiLineBgLeft: Drawable,
    val multiLineBgMid: Drawable,
    val multiLineBgRight: Drawable,
)

/**
 * Style configuration for code blocks.
 *
 * @property leadingMargin The leading margin to apply
 * @property verticalPadding The vertical padding to apply
 * @property relativeTextSize The relative font scale to apply to code text
 * @property backgroundDrawable The background drawable to use
 */
data class CodeBlockStyleConfig(
    @Px val leadingMargin: Int,
    @Px val verticalPadding: Int,
    val relativeTextSize: Float,
    val backgroundDrawable: Drawable,
)

/**
 * Style configuration for pills.
 *
 * @property backgroundColor The background color to apply
 */
data class PillStyleConfig(
    @ColorInt
    val backgroundColor: Int,
)
