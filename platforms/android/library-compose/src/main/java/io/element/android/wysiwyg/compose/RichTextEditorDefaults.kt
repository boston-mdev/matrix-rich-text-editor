/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.compose

import android.text.InputType
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.element.android.wysiwyg.display.TextDisplay

private val defaultCodeCornerRadius = 3.dp
private val defaultCodeBorderWidth = 1.dp
private val DefaultInlineCodeBackgroundColor = Color(0xFF888888)
private val DefaultInlineCodeCornerRadius = 3.dp


/**
 * Default config for the [RichTextEditor] composable.
 */
object RichTextEditorDefaults {
    internal const val initialLineCount = 1
    internal const val initialHtml = ""
    internal const val initialMarkdown = ""
    internal const val initialFocus = false
    internal val initialSelection = 0 to 0

    /**
     * Default [TextDisplay] for mentions: they will appear as plain text.
     */
    val MentionDisplay: (String, String) -> TextDisplay = { _, _ -> TextDisplay.Plain }

    /**
     * Default [TextDisplay] for `@room` mentions: they will appear as plain text.
     */
    val RoomMentionDisplay: () -> TextDisplay = { TextDisplay.Plain }

    /**
     * Creates the default set of style customisations for [RichTextEditor].
     *
     * @param bulletList A custom style for bullet lists.
     * @param codeBlock A custom style for code blocks.
     * @param inlineCode A custom style for inline code.
     * @param pill A custom style for pills.
     * @param text A custom style for text displayed in the editor.
     * @param cursor A custom style for the cursor for API 29 and above.
     * @param link A custom style for links.
     * @param quote A custom style for block quotes.
     */
    @Composable
    fun style(
        bulletList: BulletListStyle = bulletListStyle(),
        codeBlock: CodeBlockStyle = codeBlockStyle(),
        inlineCode: InlineCodeStyle = inlineCodeStyle(),
        pill: PillStyle = pillStyle(),
        text: TextStyle = textStyle(),
        cursor: CursorStyle = cursorStyle(),
        link: LinkStyle = linkStyle(),
        quote: QuoteStyle = quoteStyle(),
    ): RichTextEditorStyle = RichTextEditorStyle(
        bulletList = bulletList,
        codeBlock = codeBlock,
        inlineCode = inlineCode,
        pill = pill,
        text = text,
        cursor = cursor,
        link = link,
        quote = quote,
    )

    /**
     * Creates the default quote style.
     *
     * @param indicatorColor The color of the quote indicator.
     * @param indicatorWidth The width of the quote indicator.
     * @param indicatorPadding The spacing between the indicator and text.
     * @param marginLeft The margin on the left (leading side) of the quote.
     * @param marginRight The margin on the right (trailing side) of the quote.
     * @param marginTop The margin above the quote.
     * @param marginBottom The margin below the quote.
     * @param paddingTop The space between the top of the quote and its first line of text.
     * @param paddingBottom The space between the last line of text and the bottom of the quote.
     * @param backgroundColor The background color of the quote.
     * @param cornerRadius The background corner radius.
     * @param isTailIcon Whether to draw a quotation mark at the top right.
     * @param tailIconColor The color of the quotation mark.
     */
    fun quoteStyle(
        indicatorColor: Color = Color(0xC0A0A0A0),
        indicatorWidth: Dp = 4.dp,
        indicatorPadding: Dp = 6.dp,
        marginLeft: Dp = 0.dp,
        marginRight: Dp = 0.dp,
        marginTop: Dp = 8.dp,
        marginBottom: Dp = 8.dp,
        paddingTop: Dp = 8.dp,
        paddingBottom: Dp = 8.dp,
        backgroundColor: Color = Color.Transparent,
        cornerRadius: Dp = 0.dp,
        isTailIcon: Boolean = false,
        tailIconColor: Color = Color(0xC0A0A0A0),
    ) = QuoteStyle(
        indicatorColor = indicatorColor,
        indicatorWidth = indicatorWidth,
        indicatorPadding = indicatorPadding,
        marginLeft = marginLeft,
        marginRight = marginRight,
        marginTop = marginTop,
        marginBottom = marginBottom,
        paddingTop = paddingTop,
        paddingBottom = paddingBottom,
        backgroundColor = backgroundColor,
        cornerRadius = cornerRadius,
        isTailIcon = isTailIcon,
        tailIconColor = tailIconColor,
    )

    /**
     * Creates the default bullet list style for [RichTextEditor].
     *
     * @param bulletGapWidth The gap width between the bullet and the text.
     * @param bulletRadius The radius of the bullet.
     */
    fun bulletListStyle(
        bulletGapWidth: Dp = 2.dp,
        bulletRadius: Dp = 2.dp,
    ) = BulletListStyle(
        bulletGapWidth = bulletGapWidth,
        bulletRadius = bulletRadius,
    )

    /**
     * Creates the default code block style for [RichTextEditor].
     *
     * @param leadingMargin The leading margin to apply
     * @param verticalPadding The vertical padding to apply
     * @param relativeTextSize The relative font scale to apply to code text
     * @param background The background style to apply
     */
    @Composable
    fun codeBlockStyle(
        leadingMargin: Dp = 16.dp,
        verticalPadding: Dp = 8.dp,
        relativeTextSize: Float = 0.85f,
        background: CodeBackgroundStyle = codeBlockBackgroundStyle(),
        topPadding: Dp = 0.dp,
        endInset: Dp = 0.dp,
        lineColumn: LineColumnStyle? = null,
        verticalMargin: Dp = 0.dp,
    ) = CodeBlockStyle(
        leadingMargin = leadingMargin,
        verticalPadding = verticalPadding,
        relativeTextSize = relativeTextSize,
        background = background,
        topPadding = topPadding,
        endInset = endInset,
        lineColumn = lineColumn,
        verticalMargin = verticalMargin,
    )

    /**
     * Creates the default inline code style for [RichTextEditor].
     *
     * @param horizontalPadding The horizontal padding to apply
     * @param verticalPadding The vertical padding to apply
     * @param relativeTextSize The relative font scale to apply to code text
     * @param backgroundColor The background color of the inline code, gray by default
     * @param cornerRadius The corner radius of the inline code background, 5dp by default
     * @param background The background style to apply for inline code, created from [backgroundColor]
     * and [cornerRadius] by default
     */
    @Composable
    fun inlineCodeStyle(
        horizontalPadding: Dp = 2.dp,
        verticalPadding: Dp = 2.dp,
        relativeTextSize: Float = 0.85f,
        backgroundColor: Color = DefaultInlineCodeBackgroundColor,
        cornerRadius: Dp = DefaultInlineCodeCornerRadius,
        background: InlineCodeBackgroundStyle = inlineCodeBackgroundStyle(
            color = backgroundColor,
            cornerRadius = cornerRadius,
        ),
        margin: Dp = 0.dp,
    ) = InlineCodeStyle(
        horizontalPadding = horizontalPadding,
        verticalPadding = verticalPadding,
        relativeTextSize = relativeTextSize,
        background = background,
        margin = margin,
    )

    /**
     * Creates the default pill style for [RichTextEditor].
     *
     * @param backgroundColor The background color to apply
     */
    @Composable
    fun pillStyle(
        backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    ) = PillStyle(
        backgroundColor = backgroundColor,
    )

    /**
     * Creates the default text style for [RichTextEditor].
     *
     * @param color The text color to apply
     * @param placeholderColor The color to apply to the placeholder
     * @param fontSize The font size to apply
     * @param lineHeight The line height to apply
     * @param fontFamily The font family to apply
     * @param fontWeight The font weight to apply
     * @param fontStyle The font style to apply
     * @param fontSynthesis The font synthesis to apply
     * @param includeFontPadding Whether to include font padding in line height or not. Defaults to `true`.
     */
    @Composable
    fun textStyle(
        color: Color = LocalContentColor.current,
        placeholderColor: Color = MaterialTheme.colorScheme.secondary,
        fontSize: TextUnit = LocalTextStyle.current.fontSize,
        lineHeight: TextUnit = LocalTextStyle.current.lineHeight,
        fontFamily: FontFamily? = LocalTextStyle.current.fontFamily,
        fontWeight: FontWeight? = LocalTextStyle.current.fontWeight,
        fontStyle: FontStyle? = LocalTextStyle.current.fontStyle,
        fontSynthesis: FontSynthesis? = MaterialTheme.typography.bodyLarge.fontSynthesis,
        includeFontPadding: Boolean = true,
    ) = TextStyle(
        color = color,
        placeholderColor = placeholderColor,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontFamily = fontFamily,
        fontWeight = fontWeight,
        fontStyle = fontStyle,
        fontSynthesis = fontSynthesis,
        includeFontPadding = includeFontPadding,
    )

    /**
     * Creates the default cursor style for [RichTextEditor].
     *
     * @param color The color to apply to the cursor
     */
    @Composable
    fun cursorStyle(
        color: Color = MaterialTheme.colorScheme.primary,
    ) = CursorStyle(
        color = color,
    )

    /**
     * Creates the default link style for [RichTextEditor].
     *
     * @param color The color to apply
     */
    @Composable
    fun linkStyle(
        color: Color = Color.Blue,
    ) = LinkStyle(
        color = color,
    )

    /**
     * Creates a default code block background.
     */
    @Composable
    fun codeBlockBackgroundStyle(
        color: Color = MaterialTheme.colorScheme.secondaryContainer,
        borderColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
        cornerRadius: Dp = defaultCodeCornerRadius,
        borderWidth: Dp = defaultCodeBorderWidth,
    ): CodeBackgroundStyle = CodeBackgroundStyle(
        density = LocalDensity.current,
        color = color,
        borderColor = borderColor,
        borderWidth = borderWidth,
        cornerRadiusTopLeft = cornerRadius,
        cornerRadiusTopRight = cornerRadius,
        cornerRadiusBottomRight = cornerRadius,
        cornerRadiusBottomLeft = cornerRadius,
    )

    /**
     * Creates a default inline code background, gray with a 5dp corner radius and no border.
     */
    @Composable
    fun inlineCodeBackgroundStyle(
        color: Color = DefaultInlineCodeBackgroundColor,
        borderColor: Color = Color.Transparent,
        cornerRadius: Dp = DefaultInlineCodeCornerRadius,
        borderWidth: Dp = 0.dp,
    ): InlineCodeBackgroundStyle {
        val density = LocalDensity.current
        return InlineCodeBackgroundStyle(
            singleLine = CodeBackgroundStyle(
                density = density,
                color = color,
                borderColor = borderColor,
                borderWidth = borderWidth,
                cornerRadiusTopLeft = cornerRadius,
                cornerRadiusTopRight = cornerRadius,
                cornerRadiusBottomRight = cornerRadius,
                cornerRadiusBottomLeft = cornerRadius,
            ),
            multiLineLeft = CodeBackgroundStyle(
                density = density,
                color = color,
                borderColor = borderColor,
                borderWidth = borderWidth,
                cornerRadiusTopLeft = cornerRadius,
                cornerRadiusTopRight = 0.dp,
                cornerRadiusBottomRight = 0.dp,
                cornerRadiusBottomLeft = cornerRadius,
            ),
            multiLineRight = CodeBackgroundStyle(
                density = density,
                color = color,
                borderColor = borderColor,
                borderWidth = borderWidth,
                cornerRadiusTopLeft = 0.dp,
                cornerRadiusTopRight = cornerRadius,
                cornerRadiusBottomRight = cornerRadius,
                cornerRadiusBottomLeft = 0.dp,
            ),
            multiLineMiddle = CodeBackgroundStyle(
                density = density,
                color = color,
                borderColor = borderColor,
                borderWidth = borderWidth,
                cornerRadiusTopLeft = 0.dp,
                cornerRadiusTopRight = 0.dp,
                cornerRadiusBottomRight = 0.dp,
                cornerRadiusBottomLeft = 0.dp,
            ),
        )
    }

    const val inputType: Int = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
            InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE
}
