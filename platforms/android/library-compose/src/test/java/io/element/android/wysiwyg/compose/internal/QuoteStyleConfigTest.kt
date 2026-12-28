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
            cornerRadius = 8.dp,
            isTailIcon = true,
            tailIconColor = Color.Blue,
        ).toStyleConfig()

        assertEquals(Color.Red.toArgb(), config.backgroundColor)
        assertEquals(8f, config.cornerRadius)
        assertTrue(config.isTailIcon)
        assertEquals(Color.Blue.toArgb(), config.tailIconColor)
    }
}
