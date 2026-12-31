/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.inputhandlers

import android.text.Editable
import android.text.Selection
import android.text.Spanned
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection.getComposingSpanEnd
import android.view.inputmethod.BaseInputConnection.getComposingSpanStart
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.TextAttribute
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import io.element.android.wysiwyg.EditorTextWatcher
import io.element.android.wysiwyg.internal.utils.TextRangeHelper
import io.element.android.wysiwyg.internal.viewmodel.ComposerResult
import io.element.android.wysiwyg.internal.viewmodel.EditorInputAction
import io.element.android.wysiwyg.internal.viewmodel.EditorViewModel
import io.element.android.wysiwyg.utils.EditorIndexMapper
import io.element.android.wysiwyg.utils.HtmlToSpansParser.FormattingSpans.removeFormattingSpans
import io.element.android.wysiwyg.view.spans.QuoteSpan
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class InterceptInputConnection(
    baseInputConnection: InputConnection,
    private val editorEditText: TextView,
    private val viewModel: EditorViewModel,
    private val textWatcher: EditorTextWatcher,
) : InputConnectionWrapper(baseInputConnection, true) {
    private val editable get() = editorEditText.editableText

    init {
        textWatcher.updateCallback = { updatedText, start, end, previousText ->
            replaceTextInternal(start, end, updatedText, previousText)
        }
    }

    /**
     * Hack to have keyboard input events work as IME ones.
     */
    fun sendHardwareKeyboardInput(keyEvent: KeyEvent) {
        when {
            keyEvent.isPrintingKey || keyEvent.keyCode == KeyEvent.KEYCODE_SPACE -> {
                onHardwareCharacterKey(Char(keyEvent.unicodeChar).toString())
            }
            keyEvent.keyCode == KeyEvent.KEYCODE_ENTER -> {
                onHardwareEnterKey()
            }
            keyEvent.keyCode == KeyEvent.KEYCODE_DEL -> {
                onHardwareBackspaceKey()
            }
            keyEvent.keyCode == KeyEvent.KEYCODE_FORWARD_DEL ->
                onHardwareDeleteKey()
        }
    }

    // Called when started typing
    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
        val (start, end) = getCurrentCompositionOrSelection()
        val result = processTextEntry(text, start, end, null, autoFormatQuote = false)

        return if (result is ComposerResult.ReplaceText) {
            beginBatchEdit()
            val converted = result.text.length != editable.length - (end - start) + text.length
            val newStart = start.coerceIn(0, result.text.length)
            val newEnd = (newStart + text.length).coerceIn(newStart, result.text.length)

            replaceAll(charSequence = result.text, start = start, end = end, newEnd = newEnd)
            val editorSelectionIndex = editorIndex(result.selection.last, editable)
            setSelection(editorSelectionIndex, editorSelectionIndex)
            if (converted) {
                setComposingRegion(editorSelectionIndex, editorSelectionIndex)
            } else {
                setComposingRegion(newStart, newEnd)
            }
            endBatchEdit()
            true
        } else {
            super.setComposingText(text, newCursorPosition)
        }
    }

    // Called for suggestion from IME selected
    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        val (start, end) = getCurrentCompositionOrSelection()
        return replaceTextInternal(start, end, text, null)
    }

    override fun finishComposingText(): Boolean {
        val finished = super.finishComposingText()
        if (!finished) return false
        if (!viewModel.handoverConfig.enabledQuote) return true

        val start = Selection.getSelectionStart(editable)
        val end = Selection.getSelectionEnd(editable)
        if (start < 0 || start != end) return true

        val selection = EditorIndexMapper.fromEditorToComposer(start, end, editable) ?: return true
        val replacement = ComposerResult.ReplaceText(
            text = editable,
            selection = selection.first.toInt()..selection.second.toInt(),
        )
        val formatted = autoFormatQuoteShortcut(replacement) as? ComposerResult.ReplaceText
            ?: return true
        if (formatted.text.toString() != editable.toString()) {
            replaceAll(
                charSequence = formatted.text,
                start = 0,
                end = editable.length,
                newEnd = formatted.text.length,
            )
            val editorSelectionIndex = editorIndex(formatted.selection.last, editable)
            setSelection(editorSelectionIndex, editorSelectionIndex)
        }
        return true
    }

    // In Android 13+, this is called instead of [commitText] when selecting suggestions from IME
    override fun replaceText(
        start: Int,
        end: Int,
        text: CharSequence,
        newCursorPosition: Int,
        textAttribute: TextAttribute?
    ): Boolean {
        return replaceTextInternal(start, end, text, null)
    }

    private fun replaceTextInternal(
        start: Int,
        end: Int,
        text: CharSequence,
        oldText: CharSequence?,
    ): Boolean {
        val result = processTextEntry(
            text,
            start,
            end,
            oldText?.toString(),
            autoFormatQuote = true,
        )

        return if (result is ComposerResult.ReplaceText) {
            beginBatchEdit()
            replaceAll(charSequence = result.text, start = start, end = end, newEnd = start + text.length)
            val editorSelectionIndex = editorIndex(result.selection.last, editable)
            setSelection(editorSelectionIndex, editorSelectionIndex)
            setComposingRegion(editorSelectionIndex, editorSelectionIndex)
            endBatchEdit()
            true
        } else {
            false
        }
    }

    private fun processTextEntry(
        newText: CharSequence?,
        start: Int,
        end: Int,
        previousText: String?,
        autoFormatQuote: Boolean,
    ): ComposerResult? {
        val actualPreviousText = previousText ?: editable.substring(start until end)
        val result = withProcessor {
            when {
                // Special case for whitespace, to keep the formatting status we need to add it first
                newText != null && newText.length > 1 && newText.lastOrNull() == ' ' -> {
                    val toAppend = newText.substring(0 until newText.length - 1)
                    val (cStart, cEnd) = EditorIndexMapper.fromEditorToComposer(start, end, editable)
                        ?: error("Invalid indexes in composer $start, $end")
                    // First add whitespace
                    var result = processInput(
                        EditorInputAction.ReplaceTextWithColorShortcuts(cEnd, cEnd, " ")
                    )
                    // Then replace text if needed
                    if (toAppend != actualPreviousText) {
                        result = (processInput(EditorInputAction.ReplaceTextWithColorShortcuts(cStart, cEnd, toAppend)) as? ComposerResult.ReplaceText)
                            ?.let { replaceResult ->
                                // Fix selection to include whitespace at the end
                                val prevSelection = replaceResult.selection
                                val newEnd = (prevSelection.last + 1).coerceAtMost(replaceResult.text.length)
                                val newSelectionResult = processInput(
                                    EditorInputAction.UpdateSelection(newEnd.toUInt(), newEnd.toUInt())
                                )
                                if (newSelectionResult is ComposerResult.SelectionUpdated) {
                                    replaceResult.copy(selection = newSelectionResult.selection)
                                } else {
                                    replaceResult
                                }
                            }
                    }
                    result
                }
                // This only happens when a new line key stroke is received. A longer text that ends with a
                // new line (pasted text, for instance) is inserted as it is by the branches below.
                newText?.length == 1 && newText.lastOrNull() == '\n' -> {
                    val (cStart, cEnd) = EditorIndexMapper.fromEditorToComposer(start, end, editable)
                        ?: error("Invalid indexes in composer $start, $end")
                    processInput(EditorInputAction.ReplaceTextWithColorShortcuts(cStart, cEnd, "\n"))
                }
                actualPreviousText.isNotEmpty() && newText?.startsWith(actualPreviousText) == true -> {
                    // Appending new text at the end
                    val pos = end - start
                    val diff = newText.length - actualPreviousText.length
                    val toAppend = newText.substring(pos until pos + diff)
                    val (_, cEnd) = EditorIndexMapper.fromEditorToComposer(start, end, editable)
                        ?: error("Invalid indexes in composer $start, $end")

                    if (toAppend.isEmpty()) {
                        processInput(EditorInputAction.ReplaceText(""))
                    } else {
                        processInput(EditorInputAction.ReplaceTextWithColorShortcuts(cEnd, cEnd, toAppend))
                    }
                }
                newText != null && actualPreviousText.startsWith(newText) -> {
                    // Removing text from the end
                    val diff = actualPreviousText.length - newText.length
                    val pos = end - diff
                    val (cStart, cEnd) = EditorIndexMapper.fromEditorToComposer(pos, end, editable)
                        ?: error("Invalid indexes in composer $pos, $end")
                    processInput(EditorInputAction.ReplaceTextWithColorShortcuts(cStart, cEnd, ""))
                }
                else -> {
                    // New composing text
                    val (cStart, cEnd) = EditorIndexMapper.fromEditorToComposer(start, end, editable)
                        ?: error("Invalid indexes in composer $start, $end")
                    processInput(
                        EditorInputAction.ReplaceTextWithColorShortcuts(
                            cStart,
                            cEnd,
                            newText.toString()
                        )
                    )
                }
            }
        }
        // TEMP DEBUG: remove once the "enter twice in a code block" issue is understood.
        (result as? ComposerResult.ReplaceText)?.let { replaced ->
            android.util.Log.d(
                "WysiwygDebug",
                "entry newText=${newText?.toString()?.replace("\n", "\\n")} editorRange=$start..$end " +
                    "composing=${getComposingSpanStart(editable)}..${getComposingSpanEnd(editable)} " +
                    "-> selection=${replaced.selection} text=${replaced.text.toString().replace("\n", "\\n")} " +
                    "html=${viewModel.getContentAsMessageHtml()}"
            )
        }
        if (!autoFormatQuote || !viewModel.handoverConfig.enabledQuote) return result
        if (newText?.contains('\n') == true) {
            val replacement = result as? ComposerResult.ReplaceText ?: return result
            val spannedText = replacement.text as? Spanned ?: return result
            val insertedEnd = EditorIndexMapper.editorIndexFromComposer(
                replacement.selection.last,
                spannedText,
            )
            return autoFormatQuoteShortcuts(result, start, insertedEnd)
        }
        return autoFormatQuoteShortcut(result)
    }

    private fun autoFormatQuoteShortcut(result: ComposerResult?): ComposerResult? {
        val replacement = result as? ComposerResult.ReplaceText ?: return result
        val spannedText = replacement.text as? Spanned ?: return result
        if (replacement.selection.first != replacement.selection.last) return result

        val cursor = EditorIndexMapper.editorIndexFromComposer(
            replacement.selection.last,
            spannedText,
        )
        return autoFormatQuoteShortcut(replacement, cursor)
    }

    internal fun autoFormatQuoteShortcuts(
        result: ComposerResult?,
        insertedStart: Int,
        insertedEnd: Int,
    ): ComposerResult? {
        var replacement = result as? ComposerResult.ReplaceText ?: return result
        val spannedText = replacement.text as? Spanned ?: return result
        val originalCursor = EditorIndexMapper.editorIndexFromComposer(
            replacement.selection.last,
            spannedText,
        )
        val text = spannedText.toString()
        val shortcuts = mutableListOf<QuoteShortcut>()
        var lineStart = 0
        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it == -1) text.length else it }
            findQuoteShortcut(text, lineEnd)
                ?.takeIf { it.markerStart >= insertedStart && it.contentEnd <= insertedEnd }
                ?.let(shortcuts::add)
            if (lineEnd == text.length) break
            lineStart = lineEnd + 1
        }
        if (shortcuts.isEmpty()) return replacement

        var removedCharacters = 0
        for (shortcut in shortcuts.asReversed()) {
            val previousLength = replacement.text.length
            replacement = autoFormatQuoteShortcut(replacement, shortcut.lineEnd)
                as? ComposerResult.ReplaceText
                ?: return replacement
            removedCharacters += previousLength - replacement.text.length
        }

        val finalCursor = (originalCursor - removedCharacters).coerceAtLeast(0)
        val finalText = replacement.text as? Spanned ?: return replacement
        val composerCursor = EditorIndexMapper.fromEditorToComposer(
            finalCursor,
            finalCursor,
            finalText,
        ) ?: return replacement
        val selectionUpdate = withProcessor {
            processInput(
                EditorInputAction.UpdateSelection(
                    composerCursor.first,
                    composerCursor.second,
                )
            )
        }
        return if (selectionUpdate is ComposerResult.SelectionUpdated) {
            replacement.copy(selection = selectionUpdate.selection)
        } else {
            replacement
        }
    }

    private fun autoFormatQuoteShortcut(
        replacement: ComposerResult.ReplaceText,
        cursor: Int,
    ): ComposerResult? {
        val spannedText = replacement.text as? Spanned ?: return replacement
        val text = spannedText.toString()
        val shortcut = findQuoteShortcut(text, cursor) ?: return replacement
        if (
            spannedText.getSpans(
                shortcut.lineStart,
                shortcut.lineEnd,
                QuoteSpan::class.java,
            ).isNotEmpty()
        ) {
            return replacement
        }

        val prefixRange = EditorIndexMapper.fromEditorToComposer(
            shortcut.lineStart,
            shortcut.contentStart,
            spannedText,
        ) ?: return replacement
        val contentRange = EditorIndexMapper.fromEditorToComposer(
            shortcut.contentStart,
            shortcut.contentEnd,
            spannedText,
        ) ?: return replacement
        val trailingRange = EditorIndexMapper.fromEditorToComposer(
            shortcut.contentEnd,
            shortcut.lineEnd,
            spannedText,
        ) ?: return replacement

        var latestResult = replacement
        if (trailingRange.first != trailingRange.second) {
            latestResult = withProcessor {
                processInput(
                    EditorInputAction.DeleteIn(
                        trailingRange.first.toInt(),
                        trailingRange.second.toInt(),
                    )
                ) as? ComposerResult.ReplaceText
            } ?: return latestResult
        }
        if (prefixRange.first != prefixRange.second) {
            latestResult = withProcessor {
                processInput(
                    EditorInputAction.DeleteIn(
                        prefixRange.first.toInt(),
                        prefixRange.second.toInt(),
                    )
                ) as? ComposerResult.ReplaceText
            } ?: return latestResult
        }

        val contentCursor = prefixRange.first + (contentRange.second - contentRange.first)
        val selectionUpdate = withProcessor {
            processInput(
                EditorInputAction.UpdateSelection(contentCursor, contentCursor)
            )
        }
        if (selectionUpdate !is ComposerResult.SelectionUpdated) return latestResult

        return withProcessor {
            processInput(EditorInputAction.Quote) as? ComposerResult.ReplaceText
        } ?: latestResult
    }

    private fun findQuoteShortcut(text: String, cursor: Int): QuoteShortcut? {
        if (cursor !in 0..text.length) return null

        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
        if (cursor != lineEnd) return null

        var markerStart = lineStart
        while (markerStart < lineEnd && text[markerStart].isWhitespace()) markerStart++
        if (markerStart == lineEnd || text[markerStart] != '>') return null

        var contentStart = markerStart + 1
        if (contentStart == lineEnd || !text[contentStart].isWhitespace()) return null
        while (contentStart < lineEnd && text[contentStart].isWhitespace()) contentStart++

        var contentEnd = lineEnd
        while (contentEnd > contentStart && text[contentEnd - 1].isWhitespace()) contentEnd--
        if (contentStart == contentEnd) return null

        return QuoteShortcut(
            lineStart = lineStart,
            markerStart = markerStart,
            contentStart = contentStart,
            contentEnd = contentEnd,
            lineEnd = lineEnd,
        )
    }

    private data class QuoteShortcut(
        val lineStart: Int,
        val markerStart: Int,
        val contentStart: Int,
        val contentEnd: Int,
        val lineEnd: Int,
    )

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun onHardwareBackspaceKey(): Boolean {
        val start = Selection.getSelectionStart(editable)
        val end = Selection.getSelectionEnd(editable)

        // We're going to copy backspace behaviour, the selection must be at the greater value
        val deletePos = max(start, end)
        val toDelete = if (start == end) 1 else abs(start - end)

        // Imitate the software key backspace which updates the selection start to match the end.
        Selection.setSelection(editable, deletePos, deletePos)

        return deleteSurroundingText(toDelete, 0)
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun onHardwareDeleteKey(): Boolean {
        val start = Selection.getSelectionStart(editable)
        val end = Selection.getSelectionEnd(editable)
        if (start > editable.count() || end > editable.count()) return false

        val toDelete = if (start == end) 1 else abs(start - end)

        // Imitate the software key backspace which updates the selection start to match the end.
        Selection.setSelection(editable, start, start)

        return deleteSurroundingText(0, toDelete)
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun onHardwareEnterKey(): Boolean {
        val selectionStart = Selection.getSelectionStart(editable)
        val selectionEnd = Selection.getSelectionEnd(editable)

        val (compositionStart, compositionEnd) = getCurrentCompositionOrSelection()

        val newText = if(selectionStart == selectionEnd && selectionStart == compositionEnd) {
            val oldText = editable.subSequence(compositionStart until compositionEnd)
            "$oldText\n"
        } else
            "\n"

        return commitText(newText, 1)
    }

    private fun onHardwareCharacterKey(newChars: String): Boolean {
        // The current composition may not be up to date at this point so we do not attempt to
        // append to the current composition with the hardware keyboard.
        finishComposingText()

        // We previously tried to have hardware keys behave as composing text, but it's not
        // possible, we run into issues where existing keyboards (i.e. Trime) send empty composing
        // text and that breaks the input. So we need to use `commitText` instead.
        return commitText(newChars, 1)
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        if (beforeLength == 0 && afterLength == 0) return false
        val start = Selection.getSelectionStart(editable)
        val end = Selection.getSelectionEnd(editable)

        var handled = false
        beginBatchEdit()
        if (afterLength > 0) {
            val (deleteFrom, deleteTo) =
                TextRangeHelper.extendRangeToReplacementSpans(
                    editable, start = end, length = afterLength
                )

            // Translate editor indexes to Rust composer ones since `DeleteIn` expects composer indexes
            val (cDeleteFrom, cDeleteTo) = EditorIndexMapper.fromEditorToComposer(deleteFrom, deleteTo, editable)
                ?.let { it.first.toInt() to it.second.toInt() }
                ?: (-1 to -1)

            if (cDeleteFrom >= 0 && cDeleteTo >= 0) {
                val result = withProcessor {
                    val action = if (cDeleteFrom - cDeleteTo > 1) {
                        EditorInputAction.DeleteIn(cDeleteFrom, cDeleteTo)
                    } else {
                        EditorInputAction.Delete
                    }
                    processInput(action)
                }
                if (result is ComposerResult.ReplaceText) {
                    replaceAll(result.text, start = end, end = end + afterLength, newEnd = end)
                    val editorSelectionIndex = editorIndex(result.selection.first, editable)
                    setSelection(editorSelectionIndex, editorSelectionIndex)
                    setComposingRegion(editorSelectionIndex, editorSelectionIndex)
                }
            }
            // TODO: handle result == null
            handled = true
        }

        if (beforeLength > 0) {
            val (deleteFrom, deleteTo) =
                TextRangeHelper.extendRangeToReplacementSpans(
                    editable, start = start - beforeLength, length = beforeLength
                )

            val result = withProcessor {
                // Update the selection in case it went out of sync
                if (abs(deleteTo - deleteFrom) != 1) {
                    updateSelection(editable, deleteFrom, deleteTo)
                }
                processInput(EditorInputAction.BackPress)
            }
            if (result is ComposerResult.ReplaceText) {
                replaceAll(
                    result.text,
                    start = start - beforeLength,
                    end = start,
                    newEnd = start - beforeLength
                )
                val editorSelectionIndex = editorIndex(result.selection.first, editable)
                setSelection(editorSelectionIndex, editorSelectionIndex)
                setComposingRegion(editorSelectionIndex, editorSelectionIndex)
            }
            // TODO: handle result == null
            handled = true
        }
        endBatchEdit()

        return handled
    }

    private fun getCurrentCompositionOrSelection(): Pair<Int, Int> {
        val content = editable
        var start = getComposingSpanStart(content)
        var end = getComposingSpanEnd(content)

        if (start == -1 && end == -1) {
            start = Selection.getSelectionStart(content)
            end = Selection.getSelectionEnd(content)
        }

        // If order is inverted, swap them
        if (start > end) {
            start = end.also { end = start }
        }

        return start to end
    }

    private fun replaceAll(
        charSequence: CharSequence,
        start: Int = 0,
        end: Int = editable.length,
        newEnd: Int = charSequence.length
    ) {
        val oldText = editable.toString()
        val newText = charSequence.toString()
        val matchesEdit = start >= 0 && start <= end && end <= oldText.length &&
            newEnd >= start && newEnd <= newText.length &&
            oldText.length - end == newText.length - newEnd &&
            oldText.regionMatches(0, newText, 0, start) &&
            oldText.regionMatches(end, newText, newEnd, oldText.length - end)
        // The composer may transform text before the input range, e.g. a color shortcut.
        val changeStart = if (matchesEdit) start else 0
        val beforeCount = if (matchesEdit) end - start else oldText.length
        val afterCount = if (matchesEdit) newEnd - start else newText.length
        textWatcher.runInEditor {
            notifyBeforeTextChanged(editable, changeStart, beforeCount, afterCount)
            editable.removeFormattingSpans()
            editable.clear()
            editable.append(charSequence)
            notifyOnTextChanged(editable, changeStart, beforeCount, afterCount)
            notifyAfterTextChanged(editable)
        }
    }

    private fun editorIndex(composerIndex: Int, editable: Editable): Int {
        return min(EditorIndexMapper.editorIndexFromComposer(composerIndex, editable), editable.length)
    }

    private fun <T> withProcessor(block: EditorViewModel.() -> T): T {
        return viewModel.run(block)
    }
}
