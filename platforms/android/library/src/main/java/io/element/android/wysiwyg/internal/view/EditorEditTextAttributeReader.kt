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
        styleConfig = StyleConfig(
            bulletList = BulletListStyleConfig(
                bulletGapWidth = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_bulletGap),
                bulletRadius = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_bulletRadius),
            ),
            inlineCode = InlineCodeStyleConfig(
                horizontalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorEditText_inlineCodeHorizontalPadding),
                verticalPadding = typedArray.getDimensionPixelSizeOrThrow(R.styleable.EditorEditText_inlineCodeVerticalPadding),
                relativeTextSize = typedArray.getFloatOrThrow(R.styleable.EditorEditText_inlineCodeRelativeTextSize),
                singleLineBg = typedArray.getDrawableOrThrow(R.styleable.EditorEditText_inlineCodeSingleLineBg),
                multiLineBgLeft = typedArray.getDrawableOrThrow(R.styleable.EditorEditText_inlineCodeMultiLineBgLeft),
                multiLineBgMid = typedArray.getDrawableOrThrow(R.styleable.EditorEditText_inlineCodeMultiLineBgMid),
                multiLineBgRight = typedArray.getDrawableOrThrow(R.styleable.EditorEditText_inlineCodeMultiLineBgRight),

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
                paddingLeft = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quotePaddingLeft) / density,
                paddingTop = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quotePaddingTop) / density,
                paddingRight = typedArray.getDimensionOrThrow(R.styleable.EditorEditText_quotePaddingRight) / density,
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
