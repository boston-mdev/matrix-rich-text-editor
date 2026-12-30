/*
 * Copyright 2022-2024 New Vector Ltd.
 * Copyright 2018 The Android Open Source Project
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */
package io.element.android.wysiwyg.internal.view

import android.os.Build
import android.text.Layout
import android.text.Spanned
import io.element.android.wysiwyg.view.spans.CodeBlockSpan
import io.element.android.wysiwyg.view.spans.QuoteSpan

// Extension functions for Layout object

/**
 * Android system default line spacing extra
 */
private const val DEFAULT_LINESPACING_EXTRA = 0f

/**
 * Android system default line spacing multiplier
 */
private const val DEFAULT_LINESPACING_MULTIPLIER = 1f

/**
 * Get the line bottom discarding the line spacing added.
 */
internal fun Layout.getLineBottomWithoutSpacing(line: Int): Int {
    val lineBottom = getLineBottom(line)
    val isLastLine = line == lineCount - 1

    val lineBottomWithoutSpacing: Int
    val lineSpacingExtra = spacingAdd
    val lineSpacingMultiplier = spacingMultiplier
    val hasLineSpacing = lineSpacingExtra != DEFAULT_LINESPACING_EXTRA
            || lineSpacingMultiplier != DEFAULT_LINESPACING_MULTIPLIER

    if (!hasLineSpacing || isLastLine) {
        lineBottomWithoutSpacing = lineBottom
    } else {
        val extra: Float
        if (lineSpacingMultiplier.compareTo(DEFAULT_LINESPACING_MULTIPLIER) != 0) {
            val lineHeight = getLineHeight(line)
            extra = lineHeight - (lineHeight - lineSpacingExtra) / lineSpacingMultiplier
        } else {
            extra = lineSpacingExtra
        }

        lineBottomWithoutSpacing = (lineBottom - extra).toInt()
    }

    return lineBottomWithoutSpacing
}

/**
 * The extra height that quotes add above [line] (their top margin and padding, when it's their first
 * line). Backgrounds drawn behind the text of the line need to skip it.
 */
internal fun Layout.getQuoteTopSpacing(text: Spanned, line: Int): Int {
    val lineStart = getLineStart(line)
    val lineEnd = getLineEnd(line)
    return text.getSpans(lineStart, lineEnd, QuoteSpan::class.java)
        .filter { lineStart <= text.getSpanStart(it) }
        .sumOf { it.topSpacing }
}

/**
 * The extra height that quotes add below [line] (their bottom margin and padding, when it's their
 * last line). Backgrounds drawn behind the text of the line need to skip it.
 */
internal fun Layout.getQuoteBottomSpacing(text: Spanned, line: Int): Int {
    val lineStart = getLineStart(line)
    val lineEnd = getLineEnd(line)
    return text.getSpans(lineStart, lineEnd, QuoteSpan::class.java)
        .filter { lineEnd >= text.getSpanEnd(it) }
        .sumOf { it.bottomSpacing }
}

/** The extra height that code blocks add above [line] with their top margin, when it's their first line. */
internal fun Layout.getCodeBlockTopSpacing(text: Spanned, line: Int): Int {
    val lineStart = getLineStart(line)
    val lineEnd = getLineEnd(line)
    return text.getSpans(lineStart, lineEnd, CodeBlockSpan::class.java)
        .filter { lineStart <= text.getSpanStart(it) }
        .sumOf { it.topSpacing }
}

/** The extra height that code blocks add below [line] with their bottom margin, when it's their last line. */
internal fun Layout.getCodeBlockBottomSpacing(text: Spanned, line: Int): Int {
    val lineStart = getLineStart(line)
    val lineEnd = getLineEnd(line)
    return text.getSpans(lineStart, lineEnd, CodeBlockSpan::class.java)
        .filter { lineEnd >= text.getSpanEnd(it) }
        .sumOf { it.bottomSpacing }
}

/**
 * The height that quotes and code blocks add above [line] to its text (margins and paddings), when it
 * is their first line. The cursor must not cover it.
 */
internal fun Layout.getBlockExtraTop(text: Spanned, line: Int): Int {
    val lineStart = getLineStart(line)
    val lineEnd = getLineEnd(line)
    val quotes = text.getSpans(lineStart, lineEnd, QuoteSpan::class.java)
        .filter { lineStart <= text.getSpanStart(it) }
        .sumOf { it.topSpacing }
    val codeBlocks = text.getSpans(lineStart, lineEnd, CodeBlockSpan::class.java)
        .filter { lineStart <= text.getSpanStart(it) }
        .sumOf { it.topExtra }
    return quotes + codeBlocks
}

/** Same as [getBlockExtraTop], for the height added below [line] when it is the last line of a block. */
internal fun Layout.getBlockExtraBottom(text: Spanned, line: Int): Int {
    val lineStart = getLineStart(line)
    val lineEnd = getLineEnd(line)
    val quotes = text.getSpans(lineStart, lineEnd, QuoteSpan::class.java)
        .filter { lineEnd >= text.getSpanEnd(it) }
        .sumOf { it.bottomSpacing }
    val codeBlocks = text.getSpans(lineStart, lineEnd, CodeBlockSpan::class.java)
        .filter { lineEnd >= text.getSpanEnd(it) }
        .sumOf { it.bottomExtra }
    return quotes + codeBlocks
}

/**
 * Get the line height of a line.
 */
internal fun Layout.getLineHeight(line: Int): Int {
    return getLineTop(line + 1) - getLineTop(line)
}

/**
 * Returns the top of the Layout after removing the extra padding applied by  the Layout.
 */
internal fun Layout.getLineTopWithoutPadding(line: Int): Int {
    var lineTop = getLineTop(line)
    if (line == 0) {
        lineTop -= topPadding
    }
    return lineTop
}

/**
 * Returns the bottom of the Layout after removing the extra padding applied by the Layout.
 */
internal fun Layout.getLineBottomWithoutPadding(line: Int): Int {
    var lineBottom = getLineBottomWithoutSpacing(line)
    if (line == lineCount - 1) {
        lineBottom -= bottomPadding
    }
    return lineBottom
}