/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.internal.view

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.Spanned
import android.widget.TextView

/**
 * Wraps the cursor drawable so that it only covers the text of its line.
 *
 * The margins and paddings of quotes and code blocks are made of extra height on their first and last
 * lines, and the cursor, which is as tall as the line, would cover it too.
 */
internal class LineAwareCursorDrawable(
    private val cursor: Drawable,
    private val view: TextView,
) : Drawable() {

    override fun onBoundsChange(bounds: Rect) {
        var top = bounds.top
        var bottom = bounds.bottom
        val layout = view.layout
        val text = view.text as? Spanned
        if (layout != null && text != null && layout.lineCount > 0) {
            val line = layout.getLineForVertical((bounds.top + bounds.bottom) / 2)
            val extraTop = layout.getBlockExtraTop(text, line)
            val extraBottom = layout.getBlockExtraBottom(text, line)
            // Never shrink it to nothing.
            if (bottom - top - extraTop - extraBottom > 0) {
                top += extraTop
                bottom -= extraBottom
            }
        }
        cursor.setBounds(bounds.left, top, bounds.right, bottom)
    }

    override fun draw(canvas: Canvas) = cursor.draw(canvas)

    override fun setAlpha(alpha: Int) {
        cursor.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        cursor.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = cursor.opacity.takeIf { it != PixelFormat.UNKNOWN } ?: PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = cursor.intrinsicWidth

    override fun getIntrinsicHeight(): Int = cursor.intrinsicHeight

    override fun getPadding(padding: Rect): Boolean = cursor.getPadding(padding)

    /** The framework copies the cursor drawable (for the selection handles, for instance) with this. */
    override fun getConstantState(): ConstantState? {
        val state = cursor.constantState ?: return null
        return object : ConstantState() {
            override fun newDrawable(): Drawable = LineAwareCursorDrawable(state.newDrawable(), view)

            override fun getChangingConfigurations(): Int = state.changingConfigurations
        }
    }

    override fun mutate(): Drawable {
        cursor.mutate()
        return this
    }
}
