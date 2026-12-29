/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.internal.view

import android.content.Context
import android.util.AttributeSet
import androidx.core.content.res.getColorOrThrow
import androidx.core.content.res.getDimensionPixelSizeOrThrow
import androidx.core.content.res.getDimensionOrThrow
import androidx.core.content.res.getDrawableOrThrow
import androidx.core.content.res.getFloatOrThrow
import io.element.android.wysiwyg.R
import io.element.android.wysiwyg.view.CodeBlockStyleConfig
import io.element.android.wysiwyg.view.InlineCodeBackgrounds
import io.element.android.wysiwyg.view.InlineCodeStyleConfig
import io.element.android.wysiwyg.view.QuoteStyleConfig

internal class EditorStyledTextViewAttributeReader(context: Context, attrs: AttributeSet?) {
    internal val inlineCodeStyleConfig: InlineCodeStyleConfig
    internal val codeBlockStyleConfig: CodeBlockStyleConfig
    internal val quoteStyleConfig: QuoteStyleConfig

    init {
        val typedArray = context.theme.obtainStyledAttributes(
            attrs,
            R.styleable.EditorStyledTextView,
            0,
            R.style.EditorStyledTextView
        )
        val density = context.resources.displayMetrics.density
        val inlineCodeBackgroundColor = typedArray.getColorOrThrow(R.styleable.EditorStyledTextView_inlineCodeBackgroundColor)
        val inlineCodeCornerRadius = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_inlineCodeCornerRadius) / density
        inlineCodeStyleConfig = InlineCodeStyleConfig(
            horizontalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorStyledTextView_inlineCodeHorizontalPadding),
            verticalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorStyledTextView_inlineCodeVerticalPadding),
            relativeTextSize = typedArray.getFloatOrThrow(R.styleable.EditorStyledTextView_inlineCodeRelativeTextSize),
            backgroundColor = inlineCodeBackgroundColor,
            cornerRadius = inlineCodeCornerRadius,
            singleLineBg = typedArray.getDrawable(R.styleable.EditorStyledTextView_inlineCodeSingleLineBg)
                ?: InlineCodeBackgrounds.singleLine(inlineCodeBackgroundColor, inlineCodeCornerRadius),
            multiLineBgLeft = typedArray.getDrawable(R.styleable.EditorStyledTextView_inlineCodeMultiLineBgLeft)
                ?: InlineCodeBackgrounds.multiLineLeft(inlineCodeBackgroundColor, inlineCodeCornerRadius),
            multiLineBgMid = typedArray.getDrawable(R.styleable.EditorStyledTextView_inlineCodeMultiLineBgMid)
                ?: InlineCodeBackgrounds.multiLineMid(inlineCodeBackgroundColor, inlineCodeCornerRadius),
            multiLineBgRight = typedArray.getDrawable(R.styleable.EditorStyledTextView_inlineCodeMultiLineBgRight)
                ?: InlineCodeBackgrounds.multiLineRight(inlineCodeBackgroundColor, inlineCodeCornerRadius),
        )
        codeBlockStyleConfig = CodeBlockStyleConfig(
            leadingMargin = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorStyledTextView_codeBlockLeadingMargin),
            verticalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorStyledTextView_codeBlockVerticalPadding),
            relativeTextSize = typedArray.getFloatOrThrow(R.styleable.EditorStyledTextView_codeBlockRelativeTextSize),
            backgroundDrawable = typedArray.getDrawableOrThrow(R.styleable.EditorStyledTextView_codeBlockBackgroundDrawable),
        )
        quoteStyleConfig = QuoteStyleConfig(
            indicatorColor = typedArray.getColorOrThrow(R.styleable.EditorStyledTextView_quoteIndicatorColor),
            indicatorWidth = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteIndicatorWidth) / density,
            indicatorPadding = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteIndicatorPadding) / density,
            marginLeft = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteMarginLeft) / density,
            marginRight = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteMarginRight) / density,
            marginTop = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteMarginTop) / density,
            marginBottom = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteMarginBottom) / density,
            paddingTop = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quotePaddingTop) / density,
            paddingBottom = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quotePaddingBottom) / density,
            backgroundColor = typedArray.getColorOrThrow(R.styleable.EditorStyledTextView_quoteBackgroundColor),
            cornerRadius = typedArray.getDimensionOrThrow(R.styleable.EditorStyledTextView_quoteCornerRadius) / density,
            isTailIcon = typedArray.getBoolean(R.styleable.EditorStyledTextView_quoteIsTailIcon, false),
            tailIconColor = typedArray.getColorOrThrow(R.styleable.EditorStyledTextView_quoteTailIconColor),
        )
        typedArray.recycle()
    }
}
