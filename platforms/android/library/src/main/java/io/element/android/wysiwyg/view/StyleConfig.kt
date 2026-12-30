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
 * The top and bottom margins and paddings are made of extra line height, so they're only applied when
 * displaying text (in `EditorStyledTextView`) and ignored in the editor, where they'd stretch the
 * cursor and the selection.
 * @property paddingTop The space between the top of the quote and its first line of text, in dp.
 * @property paddingBottom The space between the last line of text and the bottom of the quote, in dp.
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
    @Dimension(unit = Dimension.DP) val marginTop: Float = 8f,
    @Dimension(unit = Dimension.DP) val marginBottom: Float = 8f,
    @Dimension(unit = Dimension.DP) val paddingTop: Float = 8f,
    @Dimension(unit = Dimension.DP) val paddingBottom: Float = 8f,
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
 * @property margin Space kept outside the background, on both sides, between the inline code and the text around it
 * @property backgroundColor The background color of inline code, used to create the default background
 * drawables below.
 * @property cornerRadius The corner radius of the inline code background, in dp, used to create the
 * default background drawables below. Note that `copy` keeps the drawables it already has, so pass them
 * again (or create a new config) when changing the color or the radius of an existing config.
 * @property singleLineBg The background drawable to apply for single line code blocks
 * @property multiLineBgLeft The background drawable to apply for the left side of multi line inline code
 * @property multiLineBgMid The background drawable to apply for the middle of multi line inline code
 * @property multiLineBgRight The background drawable to apply for the right side of multi line inline code
 */
data class InlineCodeStyleConfig(
    @Px val horizontalPadding: Int,
    @Px val verticalPadding: Int,
    val relativeTextSize: Float,
    @Px val margin: Int = 0,
    @ColorInt val backgroundColor: Int = InlineCodeBackgrounds.DEFAULT_COLOR,
    @Dimension(unit = Dimension.DP) val cornerRadius: Float = InlineCodeBackgrounds.DEFAULT_CORNER_RADIUS_DP,
    val singleLineBg: Drawable = InlineCodeBackgrounds.singleLine(backgroundColor, cornerRadius),
    val multiLineBgLeft: Drawable = InlineCodeBackgrounds.multiLineLeft(backgroundColor, cornerRadius),
    val multiLineBgMid: Drawable = InlineCodeBackgrounds.multiLineMid(backgroundColor, cornerRadius),
    val multiLineBgRight: Drawable = InlineCodeBackgrounds.multiLineRight(backgroundColor, cornerRadius),
)

/**
 * Style configuration for code blocks.
 *
 * @property leadingMargin The leading margin to apply
 * @property verticalPadding The vertical padding to apply
 * @property relativeTextSize The relative font scale to apply to code text
 * @property backgroundDrawable The background drawable to use
 * @property topPadding Extra padding above the first line, on top of [verticalPadding]
 * @property endInset Space between the end of the background and the end of the text area
 * @property lineColumn The line number column on the left of the code, or null to hide it
 * @property verticalMargin Space kept outside the background, above the first line and below the last one
 */
data class CodeBlockStyleConfig(
    @Px val leadingMargin: Int,
    @Px val verticalPadding: Int,
    val relativeTextSize: Float,
    val backgroundDrawable: Drawable,
    @Px val topPadding: Int = 0,
    @Px val endInset: Int = 0,
    val lineColumn: LineColumnStyleConfig? = null,
    @Px val verticalMargin: Int = 0,
)

/**
 * Style of the line number column of code blocks. Every line of the layout is numbered, wrapped lines included.
 *
 * @property textColor The color of the numbers
 * @property backgroundColor The color of the column behind the numbers
 * @property textSize The size of the numbers, in px
 * @property gap The space between the column and the code, in px
 */
data class LineColumnStyleConfig(
    @ColorInt val textColor: Int,
    @ColorInt val backgroundColor: Int,
    @Px val textSize: Float,
    @Px val gap: Int,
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
