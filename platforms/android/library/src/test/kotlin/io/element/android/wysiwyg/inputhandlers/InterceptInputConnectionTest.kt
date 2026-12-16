/*
 * Copyright 2024 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.inputhandlers

import android.text.Editable
import android.text.Selection
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import io.element.android.wysiwyg.EditorTextWatcher
import io.element.android.wysiwyg.internal.viewmodel.ComposerResult
import io.element.android.wysiwyg.internal.viewmodel.EditorViewModel
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class InterceptInputConnectionTest {
    @Test
    fun `color shortcut conversion reports a valid replacement to watchers`() {
        assertChange("{red}(hello", 11, "hello", 5, 0, 11, 5)
    }

    @Test
    fun `composing a color shortcut reports a valid replacement to watchers`() {
        assertChange("{red}(hello", 11, "hello", 5, 0, 11, 5, composing = true)
    }

    @Test
    fun `conversion before the cursor is reported even when the old index fits`() {
        val suffix = "z".repeat(30)
        assertChange("a{red}(x$suffix", 8, "ax$suffix", 2, 0, 38, 32)
    }

    @Test
    fun `ordinary insertion keeps the original change range`() {
        assertChange("hello", 5, "hello)", 6, 5, 0, 1)
    }

    private fun assertChange(
        before: String,
        cursor: Int,
        after: String,
        newCursor: Int,
        expectedStart: Int,
        expectedBefore: Int,
        expectedCount: Int,
        composing: Boolean = false,
    ) {
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText(before)
        Selection.setSelection(editText.editableText, cursor)
        val viewModel = mockk<EditorViewModel>()
        every { viewModel.processInput(any()) } returns ComposerResult.ReplaceText(after, newCursor..newCursor)
        val textWatcher = EditorTextWatcher()
        val notifications = mutableListOf<Triple<Int, Int, Int>>()
        textWatcher.addChild(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                assertTrue(start >= 0 && start + count <= s.length)
                notifications.add(Triple(start, count, after))
            }

            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                assertTrue(start >= 0 && start + count <= s.length)
                notifications.add(Triple(start, before, count))
            }

            override fun afterTextChanged(s: Editable) = Unit
        })
        val connection = InterceptInputConnection(
            editText.onCreateInputConnection(EditorInfo()),
            editText,
            viewModel,
            textWatcher,
        )

        assertTrue(if (composing) connection.setComposingText(")", 1) else connection.commitText(")", 1))
        assertEquals(after, editText.text.toString())
        assertEquals(newCursor, Selection.getSelectionEnd(editText.editableText))
        assertEquals(List(2) { Triple(expectedStart, expectedBefore, expectedCount) }, notifications)
    }
}
