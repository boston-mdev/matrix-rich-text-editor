/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.compose

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.element.android.wysiwyg.compose.internal.FakeViewConnection
import io.element.android.wysiwyg.compose.internal.ViewAction
import io.element.android.wysiwyg.view.models.InlineFormat
import io.element.android.wysiwyg.view.models.LinkAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import io.element.android.wysiwyg.HandoverConfig
import kotlinx.parcelize.Parcelize
import uniffi.wysiwyg_composer.ActionState
import uniffi.wysiwyg_composer.ComposerAction
import uniffi.wysiwyg_composer.MentionsState
import uniffi.wysiwyg_composer.MenuAction
import uniffi.wysiwyg_composer.TextColorException
import kotlin.coroutines.coroutineContext

/**
 * A state holder for the [RichTextEditor] composable.
 *
 * Create an instance using [rememberRichTextEditorState].
 * Ensure that [RichTextEditorState] is not shared between multiple [RichTextEditor] composables
 * that are displayed at the same time.
 *
 * @param initialHtml The HTML formatted content to initialise the state with.
 * @param initialMarkdown The Markdown formatted content to initialise the state with.
 * @param initialLineCount The line count to initialise the state with.
 * @param initialFocus The focus value to initialise the state with.
 * @param initialSelection The indexes of the selection to initialise the state with.
 * @param handoverConfig The typing shortcuts applied while the user types. Pasting still converts all of them.
 */
@Stable
class RichTextEditorState(
    initialHtml: String = RichTextEditorDefaults.initialHtml,
    initialMarkdown: String = RichTextEditorDefaults.initialMarkdown,
    initialLineCount: Int = RichTextEditorDefaults.initialLineCount,
    initialFocus: Boolean = RichTextEditorDefaults.initialFocus,
    initialSelection: Pair<Int, Int> = RichTextEditorDefaults.initialSelection,
    handoverConfig: HandoverConfig = HandoverConfig(),
) {
    internal var handoverConfig: HandoverConfig by mutableStateOf(handoverConfig)

    // A unique key for the most recent view to subscribe
    internal var activeViewKey: Any? by mutableStateOf(-1)

    private val _viewActions = MutableSharedFlow<ViewAction>(extraBufferCapacity = 10)
    internal val viewActions: SharedFlow<ViewAction> = _viewActions
    private val pendingTextColors = mutableSetOf<CompletableDeferred<Boolean>>()
    internal var colorMaper: Map<String, String> = emptyMap()

    /**
     * Toggle inline formatting on the current selection.
     *
     * @param inlineFormat which format to toggle (e.g. [InlineFormat.Bold])
     * [InlineFormat.TextColor] applies a color rather than toggling it.
     * @throws TextColorException For an invalid color or unsupported selection.
     */
    suspend fun toggleInlineFormat(inlineFormat: InlineFormat) {
        if (inlineFormat is InlineFormat.TextColor) {
            setTextColor(inlineFormat.color)
        } else {
            _viewActions.emit(ViewAction.ToggleInlineFormat(inlineFormat))
        }
    }

    /**
     * Set the color of the selected text using a `#RRGGBB` value.
     *
     * @return Whether the editor applied the color.
     * @throws TextColorException If the color is invalid, the selection is empty,
     * the selection includes inline code, or it contains only links and code blocks.
     * @throws IllegalStateException If the editor is released before processing the request.
     */
    suspend fun setTextColor(color: String): Boolean {
        return processTextColorAction { ViewAction.SetTextColor(color, it) }
    }

    /**
     * Remove text colors from the selection where the document structure can be preserved.
     *
     * @return Whether any color was removed.
     * @throws TextColorException If the selection is empty.
     * @throws IllegalStateException If the editor is released before processing the request.
     */
    suspend fun clearTextColor(): Boolean {
        return processTextColorAction { ViewAction.ClearTextColor(it) }
    }

    /**
     * Replace the named color shortcuts used when typing or pasting.
     * Names may contain spaces and are matched ignoring case. Names must be unique ignoring case.
     * Values must be `#RRGGBB`; invalid names or values throw [IllegalArgumentException].
     */
    suspend fun setColorMapper(colors: Map<String, String>) {
        val copy = colors.toMap()
        require(copy.keys.all { it.isNotEmpty() && it.none { char -> char in "{}\n\r" } }) {
            "Color names must not be empty or contain braces or line breaks"
        }
        require(copy.keys.map { it.lowercase() }.toSet().size == copy.size) {
            "Color names must be unique ignoring case"
        }
        require(copy.values.all { it.matches(Regex("#[0-9a-fA-F]{6}")) }) {
            "Colors must use #RRGGBB"
        }
        processTextColorAction { ViewAction.SetColorMapper(copy, it) }
    }

    private suspend fun processTextColorAction(
        action: (CompletableDeferred<Boolean>) -> ViewAction,
    ): Boolean {
        waitUntilReady()
        val result = CompletableDeferred<Boolean>()
        synchronized(pendingTextColors) {
            check(isReadyToProcessActions) { "Editor is not ready to process text color" }
            pendingTextColors.add(result)
        }
        try {
            _viewActions.emit(action(result))
            return result.await()
        } finally {
            result.cancel()
            synchronized(pendingTextColors) { pendingTextColors.remove(result) }
        }
    }

    /**
     * Undo the last action.
     */
    suspend fun undo() {
        _viewActions.emit(ViewAction.Undo)
    }

    /**
     * Redo the last undone action.
     */
    suspend fun redo() {
        _viewActions.emit(ViewAction.Redo)
    }

    /**
     * Toggle list formatting on the current selection.
     *
     * @param ordered Whether the list should be ordered (numbered) or unordered (bulleted).
     */
    suspend fun toggleList(ordered: Boolean) {
        _viewActions.emit(ViewAction.ToggleList(ordered))
    }

    /**
     * Indent the current selection.
     */
    suspend fun indent() {
        _viewActions.emit(ViewAction.Indent)
    }

    /**
     * Unindent the current selection.
     */
    suspend fun unindent() {
        _viewActions.emit(ViewAction.Unindent)
    }

    /**
     * Toggle code block formatting on the current selection.
     */
    suspend fun toggleCodeBlock() {
        _viewActions.emit(ViewAction.ToggleCodeBlock)
    }

    /**
     * Toggle quote formatting on the current selection.
     */
    suspend fun toggleQuote() {
        _viewActions.emit(ViewAction.ToggleQuote)
    }

    /**
     * Set the HTML content of the editor.
     */
    suspend fun setHtml(html: String) {
        waitUntilReady()
        _viewActions.emit(ViewAction.SetHtml(html))
    }

    /**
     * Set the Markdown content of the editor.
     */
    suspend fun setMarkdown(markdown: String) {
        waitUntilReady()
        _viewActions.emit(ViewAction.SetMarkdown(markdown))
    }

    /**
     * Set a link for the current selection. This method does nothing if there is no text selected.
     *
     * @param url The link URL to set or null to remove
     */
    suspend fun setLink(url: String?) {
        _viewActions.emit(ViewAction.SetLink(url))
    }

    /**
     * Remove a link for the current selection. Convenience for setLink(null).
     *
     * @see [setLink]
     */
    suspend fun removeLink() {
        _viewActions.emit(ViewAction.RemoveLink)
    }

    /**
     * Insert new text with a link.
     *
     * @param url The link URL to set
     * @param text The new text to insert
     */
    suspend fun insertLink(url: String, text: String) {
        _viewActions.emit(ViewAction.InsertLink(url, text))
    }

    /**
     * Sets the text selection to the provided indexes.
     * @param start The start index of the selection
     * @param end The end index of the selection. If not provided, the selection will be a cursor.
     */
    suspend fun setSelection(start: Int, end: Int = start) {
        _viewActions.emit(ViewAction.SetSelection(start, end))
    }

    /**
     * The content of the editor as HTML formatted for sending as a message.
     */
    var messageHtml by mutableStateOf(initialHtml)
        internal set

    /**
     * The content of the editor as represented internally.
     *
     * Can be used to restore the editor state.
     */
    internal var internalHtml by mutableStateOf(initialHtml)

    /**
     * The content of the editor as markdown formatted for sending as a message.
     */
    var messageMarkdown by mutableStateOf(initialMarkdown)
        internal set

    /**
     * The current action states of the editor.
     */
    var actions by mutableStateOf(emptyMap<ComposerAction, ActionState>())
        internal set

    /**
     * Distinct effective `#rrggbb` text colors in selection order, or an empty list.
     * At a cursor, this reflects the formatting at the cursor.
     */
    var selectedTextColors by mutableStateOf(emptyList<String>())
        internal set

    /**
     * The current selection of the editor.
     */
    var selection by mutableStateOf(initialSelection)
        internal set

    /**
     * The current menu action of the editor.
     */
    var menuAction: MenuAction by mutableStateOf(MenuAction.None)
        internal set

    /**
     * Whether the editor input field currently has focus.
     */
    var hasFocus: Boolean by mutableStateOf(initialFocus)
        internal set

    /**
     * Whether the editor is ready to receive commands.
     */
    var isReadyToProcessActions: Boolean by mutableStateOf(false)

    /**
     * Request focus of the editor input field.
     */
    suspend fun requestFocus() {
        waitUntilReady()
        _viewActions.emit(ViewAction.RequestFocus)
    }

    /**
     * Notify the state that focus has changed.
     *
     * Ignores the event if the view key does not match the current active view.
     */
    internal fun onFocusChanged(viewKey: Any, hasFocus: Boolean) {
        if (viewKey != activeViewKey) {
            return
        }
        this.hasFocus = hasFocus
    }

    /**
     * Replaces the text in the current mention suggestion by [text].
     */
    suspend fun replaceSuggestion(text: String) {
        _viewActions.emit(ViewAction.ReplaceSuggestionText(text))
    }

    /**
     * Inserts a mention at the current mention suggestion, with the text [text] and the [link] url.
     */
    suspend fun insertMentionAtSuggestion(text: String, link: String) {
        _viewActions.emit(ViewAction.InsertMentionAtSuggestion(text, link))
    }

    /**
     * Inserts an `@room` mention at the current mention suggestion.
     */
    suspend fun insertAtRoomMentionAtSuggestion() {
        _viewActions.emit(ViewAction.InsertAtRoomMentionAtSuggestion)
    }

    /**
     * The number of lines displayed in the editor.
     */
    var lineCount: Int by mutableIntStateOf(initialLineCount)
        internal set

    var linkAction: LinkAction? by mutableStateOf(null)
        internal set

    /**
     * The current [MentionsState] of the editor.
     */
    var mentionsState: MentionsState? by mutableStateOf(null)

    fun onRelease() {
        val pending = synchronized(pendingTextColors) {
            isReadyToProcessActions = false
            val requests = pendingTextColors.toList()
            pendingTextColors.clear()
            requests
        }
        pending.forEach {
            it.completeExceptionally(IllegalStateException("Editor was released before setting text color"))
        }
    }

    private suspend fun waitUntilReady() {
        while (!isReadyToProcessActions) {
            coroutineContext.ensureActive()
            delay(10)
        }
    }
}

/**
 * Create an instance of the [RichTextEditorState].
 *
 * Initial values can be provided for preview or test environments. [RichTextEditor] will
 * overwrite these values unless configured not to.
 *
 * @param initialHtml The HTML formatted content to initialise the state with.
 * @param initialLineCount The line count to initialise the state with.
 * @param initialFocus The value of hasFocus to initialise the state with.
 */
@Composable
fun rememberRichTextEditorState(
    initialHtml: String = RichTextEditorDefaults.initialHtml,
    initialLineCount: Int = RichTextEditorDefaults.initialLineCount,
    initialFocus: Boolean = RichTextEditorDefaults.initialFocus,
    initialSelection: Pair<Int, Int> = RichTextEditorDefaults.initialSelection,
    handoverConfig: HandoverConfig = HandoverConfig(),
    fake: Boolean = false,
): RichTextEditorState {
    val state = rememberSaveable(saver = RichTextEditorStateSaver) {
        RichTextEditorState(
            initialHtml = initialHtml,
            initialLineCount = initialLineCount,
            initialFocus = initialFocus,
            initialSelection = initialSelection,
            handoverConfig = handoverConfig,
        )
    }
    // The config comes from the caller, so it is not part of the saved state.
    state.handoverConfig = handoverConfig

    if (fake) {
        FakeViewConnection(state)
    }

    return state
}

object RichTextEditorStateSaver : Saver<RichTextEditorState, SavedState> {
    override fun restore(value: SavedState): RichTextEditorState {
        return RichTextEditorState(initialHtml = value.initialHtml, initialSelection = value.selection).also {
            it.colorMaper = value.colorMaper
        }
    }

    override fun SaverScope.save(value: RichTextEditorState): SavedState {
        return SavedState(
            initialHtml = value.internalHtml,
            selection = value.selection,
            colorMaper = value.colorMaper,
        )
    }
}

@Parcelize
data class SavedState(
    val initialHtml: String,
    val selection: Pair<Int, Int>,
    val colorMaper: Map<String, String> = emptyMap(),
): Parcelable
