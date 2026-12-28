/*
 * Copyright 2024 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.inputhandlers

import android.text.Editable
import android.text.Selection
import android.text.SpannableString
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import io.element.android.wysiwyg.EditorTextWatcher
import io.element.android.wysiwyg.internal.viewmodel.ComposerResult
import io.element.android.wysiwyg.internal.viewmodel.EditorInputAction
import io.element.android.wysiwyg.internal.viewmodel.EditorViewModel
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
    fun `composing a character inside an empty shortcut can convert it`() {
        assertChange("{red}()", 6, "h", 1, 0, 7, 1, composing = true, input = "h")
    }

    @Test
    fun `newline can trigger conversion of an existing shortcut`() {
        assertChange("{red}(hi)", 9, "hi\n", 3, 0, 9, 3, input = "\n")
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

    @Test
    fun `autocorrected whitespace uses color shortcut replacement`() {
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText("abc")
        Selection.setSelection(editText.editableText, 3)
        val viewModel = mockk<EditorViewModel>()
        every { viewModel.processInput(any()) } returns
            ComposerResult.ReplaceText("Abc ", 4..4)
        val connection = InterceptInputConnection(
            editText.onCreateInputConnection(EditorInfo()),
            editText,
            viewModel,
            EditorTextWatcher(),
        )

        connection.setComposingRegion(0, 3)
        assertTrue(connection.commitText("Abc ", 1))

        verify {
            viewModel.processInput(
                EditorInputAction.ReplaceTextWithColorShortcuts(3u, 3u, " ")
            )
        }
        verify {
            viewModel.processInput(
                EditorInputAction.ReplaceTextWithColorShortcuts(0u, 3u, "Abc")
            )
        }
        verify(exactly = 0) {
            viewModel.processInput(EditorInputAction.ReplaceTextIn(3u, 3u, " "))
        }
    }

    @Test
    fun `quote shortcut at the start of a line trims the marker and applies quote`() {
        listOf(
            "> a" to 2,
            "     > a" to 7,
            ">     a" to 6,
        ).forEach { (text, prefixEnd) ->
            assertQuoteShortcut(text, prefixEnd)
        }
    }

    @Test
    fun `quote shortcut trims content whitespace and ignores empty or inline markers`() {
        assertQuoteShortcut("> a  ", prefixEnd = 2)
        assertNoQuoteShortcut("> ")
        assertNoQuoteShortcut("a > b")
    }

    @Test
    fun `composing quote shortcut applies when composition finishes`() {
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText("")
        Selection.setSelection(editText.editableText, 0)
        val viewModel = mockk<EditorViewModel>()
        every { viewModel.processInput(any()) } returns
            ComposerResult.ReplaceText(SpannableString("> a"), 3..3)
        every {
            viewModel.processInput(EditorInputAction.DeleteIn(0, 2))
        } returns ComposerResult.ReplaceText(SpannableString("a"), 1..1)
        every {
            viewModel.processInput(EditorInputAction.UpdateSelection(1u, 1u))
        } returns ComposerResult.SelectionUpdated(1..1)
        every { viewModel.processInput(EditorInputAction.Quote) } returns
            ComposerResult.ReplaceText(SpannableString("a"), 1..1)
        val connection = InterceptInputConnection(
            editText.onCreateInputConnection(EditorInfo()),
            editText,
            viewModel,
            EditorTextWatcher(),
        )

        assertTrue(connection.setComposingText("> a", 1))
        assertTrue(connection.finishComposingText())

        verify { viewModel.processInput(EditorInputAction.Quote) }
        assertEquals("a", editText.text.toString())
    }

    @Test
    fun `pasting multiple quote shortcuts applies a quote to each line`() {
        val text = "  > line 1\n> line 2"
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText("  ")
        Selection.setSelection(editText.editableText, 2)
        val viewModel = mockk<EditorViewModel>()
        var currentText = "  "
        var selection = 2
        every { viewModel.processInput(any()) } answers {
            when (val action = firstArg<EditorInputAction>()) {
                is EditorInputAction.ReplaceTextWithColorShortcuts -> {
                    currentText = text
                    ComposerResult.ReplaceText(
                        SpannableString(currentText),
                        currentText.length..currentText.length,
                    )
                }
                is EditorInputAction.DeleteIn -> {
                    currentText = currentText.removeRange(action.start, action.end)
                    ComposerResult.ReplaceText(
                        SpannableString(currentText),
                        action.start..action.start,
                    )
                }
                is EditorInputAction.UpdateSelection -> {
                    selection = action.end.toInt()
                    ComposerResult.SelectionUpdated(action.start.toInt()..action.end.toInt())
                }
                EditorInputAction.Quote ->
                    ComposerResult.ReplaceText(
                        SpannableString(currentText),
                        selection..selection,
                    )
                else -> error("Unexpected input action: $action")
            }
        }
        val connection = InterceptInputConnection(
            editText.onCreateInputConnection(EditorInfo()),
            editText,
            viewModel,
            EditorTextWatcher(),
        )

        assertTrue(connection.commitText("> line 1\n> line 2", 1))

        assertEquals("line 1\nline 2", editText.text.toString())
        verify(exactly = 2) { viewModel.processInput(EditorInputAction.Quote) }
    }

    private fun assertQuoteShortcut(text: String, prefixEnd: Int) {
        val before = text.dropLast(1)
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText(before)
        Selection.setSelection(editText.editableText, before.length)
        val viewModel = mockk<EditorViewModel>()
        val rawContent = text.substring(prefixEnd)
        val trimmedContent = rawContent.trim()
        val contentEnd = prefixEnd + rawContent.trimEnd().length
        every { viewModel.processInput(any()) } returns
            ComposerResult.ReplaceText(SpannableString(text), text.length..text.length)
        if (contentEnd < text.length) {
            every {
                viewModel.processInput(
                    EditorInputAction.DeleteIn(contentEnd, text.length)
                )
            } returns ComposerResult.ReplaceText(
                SpannableString(trimmedContent),
                trimmedContent.length..trimmedContent.length,
            )
        }
        every {
            viewModel.processInput(
                EditorInputAction.DeleteIn(0, prefixEnd)
            )
        } returns ComposerResult.ReplaceText(
            SpannableString(trimmedContent),
            trimmedContent.length..trimmedContent.length,
        )
        every {
            viewModel.processInput(
                EditorInputAction.UpdateSelection(
                    trimmedContent.length.toUInt(),
                    trimmedContent.length.toUInt(),
                )
            )
        } returns ComposerResult.SelectionUpdated(trimmedContent.length..trimmedContent.length)
        every { viewModel.processInput(EditorInputAction.Quote) } returns
            ComposerResult.ReplaceText(SpannableString(trimmedContent), trimmedContent.length..trimmedContent.length)
        val connection = InterceptInputConnection(
            editText.onCreateInputConnection(EditorInfo()),
            editText,
            viewModel,
            EditorTextWatcher(),
        )

        assertTrue(connection.commitText(text.last().toString(), 1))

        verify {
            viewModel.processInput(
                EditorInputAction.ReplaceTextWithColorShortcuts(
                    before.length.toUInt(),
                    before.length.toUInt(),
                    text.last().toString(),
                )
            )
        }
        verify { viewModel.processInput(EditorInputAction.DeleteIn(0, prefixEnd)) }
        if (contentEnd < text.length) {
            verify { viewModel.processInput(EditorInputAction.DeleteIn(contentEnd, text.length)) }
        }
        verify {
            viewModel.processInput(
                EditorInputAction.UpdateSelection(
                    trimmedContent.length.toUInt(),
                    trimmedContent.length.toUInt(),
                )
            )
        }
        verify { viewModel.processInput(EditorInputAction.Quote) }
        assertEquals(trimmedContent, editText.text.toString())
    }

    private fun assertNoQuoteShortcut(text: String) {
        val before = text.dropLast(1)
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText(before)
        Selection.setSelection(editText.editableText, before.length)
        val viewModel = mockk<EditorViewModel>()
        every { viewModel.processInput(any()) } returns
            ComposerResult.ReplaceText(SpannableString(text), text.length..text.length)
        val connection = InterceptInputConnection(
            editText.onCreateInputConnection(EditorInfo()),
            editText,
            viewModel,
            EditorTextWatcher(),
        )

        assertTrue(connection.commitText(text.last().toString(), 1))

        verify(exactly = 0) { viewModel.processInput(EditorInputAction.Quote) }
        assertEquals(text, editText.text.toString())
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
        input: String = ")",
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

        assertTrue(if (composing) connection.setComposingText(input, 1) else connection.commitText(input, 1))
        verify { viewModel.processInput(EditorInputAction.ReplaceTextWithColorShortcuts(cursor.toUInt(), cursor.toUInt(), input)) }
        assertEquals(after, editText.text.toString())
        assertEquals(newCursor, Selection.getSelectionEnd(editText.editableText))
        assertEquals(List(2) { Triple(expectedStart, expectedBefore, expectedCount) }, notifications)
    }
}
