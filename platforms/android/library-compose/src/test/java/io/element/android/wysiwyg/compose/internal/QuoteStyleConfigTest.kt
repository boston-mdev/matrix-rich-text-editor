/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.compose.internal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import io.element.android.wysiwyg.compose.RichTextEditorDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteStyleConfigTest {
    @Test
    fun quoteStylePassesVisualOptionsToViewConfig() {
        val config = RichTextEditorDefaults.quoteStyle(
            backgroundColor = Color.Red,
            marginLeft = 1.dp,
            marginRight = 2.dp,
            marginTop = 3.dp,
            marginBottom = 4.dp,
            paddingLeft = 5.dp,
            paddingTop = 6.dp,
            paddingRight = 7.dp,
            paddingBottom = 8.dp,
            cornerRadius = 8.dp,
            isTailIcon = true,
            tailIconColor = Color.Blue,
        ).toStyleConfig()

        assertEquals(Color.Red.toArgb(), config.backgroundColor)
        assertEquals(1f, config.marginLeft)
        assertEquals(2f, config.marginRight)
        assertEquals(3f, config.marginTop)
        assertEquals(4f, config.marginBottom)
        assertEquals(5f, config.paddingLeft)
        assertEquals(6f, config.paddingTop)
        assertEquals(7f, config.paddingRight)
        assertEquals(8f, config.paddingBottom)
        assertEquals(8f, config.cornerRadius)
        assertTrue(config.isTailIcon)
        assertEquals(Color.Blue.toArgb(), config.tailIconColor)
    }
}
