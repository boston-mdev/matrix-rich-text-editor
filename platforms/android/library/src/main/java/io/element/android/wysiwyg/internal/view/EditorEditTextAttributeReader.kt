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
import androidx.core.content.res.getDimensionOrThrow
import androidx.core.content.res.getDimensionPixelSizeOrThrow
import androidx.core.content.res.getDrawableOrThrow
import androidx.core.content.res.getFloatOrThrow
import io.element.android.wysiwyg.R
import io.element.android.wysiwyg.view.BulletListStyleConfig
import io.element.android.wysiwyg.view.CodeBlockStyleConfig
import io.element.android.wysiwyg.view.InlineCodeBackgrounds
import io.element.android.wysiwyg.view.InlineCodeStyleConfig
import io.element.android.wysiwyg.view.PillStyleConfig
import io.element.android.wysiwyg.view.QuoteStyleConfig
import io.element.android.wysiwyg.view.StyleConfig

internal class EditorEditTextAttributeReader(context: Context, attrs: AttributeSet?) {
    val styleConfig: StyleConfig

    init {
        val typedArray = context.theme.obtainStyledAttributes(
            attrs,
            R.styleable.EditorEditText,
            0,
            R.style.EditorEditText
        )
        val density = context.resources.displayMetrics.density
        val inlineCodeBackgroundColor = typedArray.getColorOrThrow(R.styleable.EditorEditText_inlineCodeBackgroundColor)
        val inlineCodeCornerRadius = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_inlineCodeCornerRadius) / density
        styleConfig = StyleConfig(
            bulletList = BulletListStyleConfig(
                bulletGapWidth = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_bulletGap),
                bulletRadius = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_bulletRadius),
            ),
            inlineCode = InlineCodeStyleConfig(
                horizontalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorEditText_inlineCodeHorizontalPadding),
                verticalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorEditText_inlineCodeVerticalPadding),
                relativeTextSize = typedArray.getFloatOrThrow(R.styleable.EditorEditText_inlineCodeRelativeTextSize),
                backgroundColor = inlineCodeBackgroundColor,
                cornerRadius = inlineCodeCornerRadius,
                singleLineBg = typedArray.getDrawable(R.styleable.EditorEditText_inlineCodeSingleLineBg)
                    ?: InlineCodeBackgrounds.singleLine(inlineCodeBackgroundColor, inlineCodeCornerRadius),
                multiLineBgLeft = typedArray.getDrawable(R.styleable.EditorEditText_inlineCodeMultiLineBgLeft)
                    ?: InlineCodeBackgrounds.multiLineLeft(inlineCodeBackgroundColor, inlineCodeCornerRadius),
                multiLineBgMid = typedArray.getDrawable(R.styleable.EditorEditText_inlineCodeMultiLineBgMid)
                    ?: InlineCodeBackgrounds.multiLineMid(inlineCodeBackgroundColor, inlineCodeCornerRadius),
                multiLineBgRight = typedArray.getDrawable(R.styleable.EditorEditText_inlineCodeMultiLineBgRight)
                    ?: InlineCodeBackgrounds.multiLineRight(inlineCodeBackgroundColor, inlineCodeCornerRadius),

            ),
            codeBlock = CodeBlockStyleConfig(
                leadingMargin = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorEditText_codeBlockLeadingMargin),
                verticalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorEditText_codeBlockVerticalPadding),
                relativeTextSize = typedArray.getFloatOrThrow(R.styleable.EditorEditText_codeBlockRelativeTextSize),
                backgroundDrawable = typedArray.getDrawableOrThrow(R.styleable.EditorEditText_codeBlockBackgroundDrawable),
            ),
            pill = PillStyleConfig(
                backgroundColor = typedArray.getColorOrThrow(R.styleable.EditorEditText_pillBackgroundColor),
            ),
            quote = QuoteStyleConfig(
                indicatorColor = typedArray.getColorOrThrow(R.styleable.EditorEditText_quoteIndicatorColor),
                indicatorWidth = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteIndicatorWidth) / density,
                indicatorPadding = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteIndicatorPadding) / density,
                marginLeft = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteMarginLeft) / density,
                marginRight = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteMarginRight) / density,
                marginTop = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteMarginTop) / density,
                marginBottom = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteMarginBottom) / density,
                paddingTop = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quotePaddingTop) / density,
                paddingBottom = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quotePaddingBottom) / density,
                backgroundColor = typedArray.getColorOrThrow(R.styleable.EditorEditText_quoteBackgroundColor),
                cornerRadius = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quoteCornerRadius) / density,
                isTailIcon = typedArray.getBoolean(R.styleable.EditorEditText_quoteIsTailIcon, false),
                tailIconColor = typedArray.getColorOrThrow(R.styleable.EditorEditText_quoteTailIconColor),
            ),
        )
        typedArray.recycle()
    }
}
