/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.compose

import android.graphics.drawable.GradientDrawable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

data class RichTextEditorStyle(
    val bulletList: BulletListStyle,
    val codeBlock: CodeBlockStyle,
    val inlineCode: InlineCodeStyle,
    val pill: PillStyle,
    val text: TextStyle,
    val cursor: CursorStyle,
    val link: LinkStyle,
    val quote: QuoteStyle = QuoteStyle(),
)

data class QuoteStyle(
    val indicatorColor: Color = Color(0xC0A0A0A0),
    val indicatorWidth: Dp = 4.dp,
    val indicatorPadding: Dp = 6.dp,
    val marginLeft: Dp = 0.dp,
    val marginRight: Dp = 0.dp,
    val marginTop: Dp = 8.dp,
    val marginBottom: Dp = 8.dp,
    val paddingTop: Dp = 8.dp,
    val paddingBottom: Dp = 8.dp,
    val backgroundColor: Color = Color.Transparent,
    val cornerRadius: Dp = 0.dp,
    val isTailIcon: Boolean = false,
    val tailIconColor: Color = Color(0xC0A0A0A0),
)

data class BulletListStyle(
    val bulletGapWidth: Dp,
    val bulletRadius: Dp,
)

data class CodeBlockStyle(
    val leadingMargin: Dp,
    val verticalPadding: Dp,
    val relativeTextSize: Float,
    val background: CodeBackgroundStyle,
    /** Extra padding above the first line, on top of [verticalPadding]. */
    val topPadding: Dp = 0.dp,
    /** Space between the end of the background and the end of the text area. */
    val endInset: Dp = 0.dp,
    /** The line number column on the left of the code, or null to hide it. */
    val lineColumn: LineColumnStyle? = null,
    /** Space kept outside the background, above the first line and below the last one. */
    val verticalMargin: Dp = 0.dp,
)

/** Style of the line number column of code blocks. Every line of the layout is numbered. */
data class LineColumnStyle(
    val textColor: Color,
    val backgroundColor: Color,
    val textSize: TextUnit,
    /** Space between the column and the code. */
    val gap: Dp,
)

data class InlineCodeStyle(
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val relativeTextSize: Float,
    val background: InlineCodeBackgroundStyle,
    /** Space kept outside the background, on both sides, between the inline code and the text around it. */
    val margin: Dp = 0.dp,
)

data class PillStyle(
    val backgroundColor: Color,
)

data class TextStyle(
    val color: Color,
    val placeholderColor: Color,
    val fontSize: TextUnit,
    val lineHeight: TextUnit,
    val fontFamily: FontFamily?,
    val fontWeight: FontWeight?,
    val fontStyle: FontStyle?,
    val fontSynthesis: FontSynthesis?,
    val includeFontPadding: Boolean,
)

data class CursorStyle(
    val color: Color,
)

data class LinkStyle(
    val color: Color,
)

@Immutable
data class CodeBackgroundStyle(
    val density: Density,
    val color: Color,
    val borderColor: Color,
    val cornerRadiusTopLeft: Dp,
    val cornerRadiusTopRight: Dp,
    val cornerRadiusBottomLeft: Dp,
    val cornerRadiusBottomRight: Dp,
    val borderWidth: Dp,
) {
    internal val drawable by mutableStateOf(GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(this@CodeBackgroundStyle.color.toArgb())
        setStroke(
            with(density) { borderWidth.toPx() }.roundToInt(), borderColor.toArgb()
        )
        cornerRadii = with(density) {
            floatArrayOf(
                cornerRadiusTopLeft.toPx(),
                cornerRadiusTopLeft.toPx(),
                cornerRadiusTopRight.toPx(),
                cornerRadiusTopRight.toPx(),
                cornerRadiusBottomRight.toPx(),
                cornerRadiusBottomRight.toPx(),
                cornerRadiusBottomLeft.toPx(),
                cornerRadiusBottomLeft.toPx()
            )
        }
    })
}

data class InlineCodeBackgroundStyle(
    val singleLine: CodeBackgroundStyle,
    val multiLineLeft: CodeBackgroundStyle,
    val multiLineMiddle: CodeBackgroundStyle,
    val multiLineRight: CodeBackgroundStyle,
)
