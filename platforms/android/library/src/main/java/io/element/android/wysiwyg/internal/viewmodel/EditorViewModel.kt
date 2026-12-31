/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.internal.viewmodel

import android.text.Editable
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import io.element.android.wysiwyg.BuildConfig
import io.element.android.wysiwyg.extensions.log
import io.element.android.wysiwyg.extensions.string
import io.element.android.wysiwyg.internal.view.models.toApiModel
import io.element.android.wysiwyg.utils.EditorIndexMapper
import io.element.android.wysiwyg.utils.HtmlConverter
import io.element.android.wysiwyg.utils.RustErrorCollector
import io.element.android.wysiwyg.view.models.InlineFormat
import io.element.android.wysiwyg.view.models.LinkAction
import timber.log.Timber
import io.element.android.wysiwyg.HandoverConfig
import uniffi.wysiwyg_composer.ActionState
import uniffi.wysiwyg_composer.ComposerAction
import uniffi.wysiwyg_composer.ComposerModel
import uniffi.wysiwyg_composer.ComposerModelInterface
import uniffi.wysiwyg_composer.ComposerUpdate
import uniffi.wysiwyg_composer.InternalException
import uniffi.wysiwyg_composer.LinkActionUpdate
import uniffi.wysiwyg_composer.MentionsState
import uniffi.wysiwyg_composer.MenuAction
import uniffi.wysiwyg_composer.MenuState
import uniffi.wysiwyg_composer.TextUpdate
import uniffi.wysiwyg_composer.TextColorException

internal class EditorViewModel(
    private val provideComposer: () -> ComposerModelInterface?,
) : ViewModel() {

    var htmlConverter: HtmlConverter? = null
    private var composer: ComposerModelInterface? = provideComposer()
    private var colorMaper: Map<String, String> = emptyMap()

    var handoverConfig: HandoverConfig = HandoverConfig()

    fun setColorMapper(colors: Map<String, String>) {
        require(colors.keys.all { it.isNotEmpty() && it.none { char -> char in "{}\n\r" } }) {
            "Color names must not be empty or contain braces or line breaks"
        }
        require(colors.keys.map { it.lowercase() }.toSet().size == colors.size) {
            "Color names must be unique ignoring case"
        }
        require(colors.values.all { it.matches(Regex("#[0-9a-fA-F]{6}")) }) {
            "Colors must use #RRGGBB"
        }
        colorMaper = colors.toMap()
    }

    var rustErrorCollector: RustErrorCollector? = null

    private var actionStatesCallback: ((Map<ComposerAction, ActionState>) -> Unit)? = null
    private var selectedTextColorsCallback: ((List<String>) -> Unit)? = null
    private var mentionsStateCallback: ((MentionsState?) -> Unit)? = null
    var menuActionCallback: ((MenuAction) -> Unit)? = null
    var linkActionCallback: ((LinkAction?) -> Unit)? = null

    private var curMenuAction: MenuAction = MenuAction.None
    private var curLinkAction: LinkAction? = null

    // If there is an internal error in the Rust model, we can manually recover to this state.
    private var recoveryContentPlainText: String = ""

    private var crashOnComposerFailure: Boolean = BuildConfig.DEBUG

    fun setActionStatesCallback(callback: ((Map<ComposerAction, ActionState>) -> Unit)?) {
        this.actionStatesCallback = callback
        actionStates()?.let { actionStatesCallback?.invoke(it) }
    }

    fun setSelectedTextColorsCallback(callback: ((List<String>) -> Unit)?) {
        selectedTextColorsCallback = callback
        if (callback != null) {
            selectedTextColors()?.let(callback)
        }
    }

    fun setMentionsStateCallback(callback: ((MentionsState?) -> Unit)?) {
        this.mentionsStateCallback = callback
        getMentionsState()?.let { mentionsStateCallback?.invoke(it) }
    }

    fun updateSelection(editable: Editable, start: Int, end: Int) {
        val (newStart, newEnd) = EditorIndexMapper.fromEditorToComposer(start, end, editable)
            ?: return

        val update = runCatching {
            composer?.select(newStart, newEnd)
        }.onFailure(
            ::onComposerFailure
        ).getOrNull()

        // TEMP DEBUG: remove once the toolbar state issue is understood.
        android.util.Log.d(
            "WysiwygDebug",
            "select editor=$start..$end composer=$newStart..$newEnd " +
                "extraChars=${(editable as? android.text.Spanned)?.let { sp -> sp.getSpans(0, sp.length, io.element.android.wysiwyg.view.spans.ExtraCharacterSpan::class.java).map { sp.getSpanStart(it) } }} " +
                "editorLength=${editable.length} menu=${update?.menuState()?.let { m -> (m as? MenuState.Update)?.actionStates?.get(ComposerAction.CODE_BLOCK) ?: "keep" }} " +
                "html=${getContentAsMessageHtml()}"
        )

        handleComposerUpdates(update)

        composer?.log()
    }

    fun processInput(action: EditorInputAction): ComposerResult? {
        val update = runCatching {
            when (action) {
                is EditorInputAction.ReplaceText -> {
                    // This conversion to a plain String might be too simple
                    composer?.replaceText(action.value.toString())
                }

                is EditorInputAction.ReplaceTextIn -> {
                    // This conversion to a plain String might be too simple
                    composer?.replaceTextIn(
                        action.value.toString(),
                        action.start,
                        action.end
                    )
                }

                is EditorInputAction.ReplaceTextWithColorShortcuts -> {
                    // TEMP DEBUG: the color names the editor knows when text is typed or pasted.
                    android.util.Log.d(
                        "ColorDebug",
                        "input pasted=${action.pasted} value=${action.value.toString().replace("\n", "\\n")} " +
                            "mapperKeys=${colorMaper.keys}"
                    )
                    if (action.pasted || handoverConfig.allEnabled) {
                        composer?.replaceTextInWithColorShortcuts(action.value.toString(), action.start, action.end, colorMaper)
                    } else {
                        composer?.replaceTextInWithShortcuts(
                            action.value.toString(),
                            action.start,
                            action.end,
                            colorMaper,
                            handoverConfig.toTypingShortcutConfig(),
                        )
                    }
                }

                is EditorInputAction.ReplaceTextSuggestion -> replaceTextSuggestion(action)
                is EditorInputAction.InsertParagraph -> composer?.enter()
                is EditorInputAction.BackPress -> composer?.backspace()
                is EditorInputAction.ApplyInlineFormat -> when (action.format) {
                    InlineFormat.Bold -> composer?.bold()
                    InlineFormat.Italic -> composer?.italic()
                    InlineFormat.Underline -> composer?.underline()
                    InlineFormat.StrikeThrough -> composer?.strikeThrough()
                    InlineFormat.InlineCode -> composer?.inlineCode()
                    is InlineFormat.TextColor -> composer?.setTextColor(action.format.color)
                }

                is EditorInputAction.SetTextColor -> composer?.setTextColor(action.color)
                EditorInputAction.ClearTextColor -> composer?.clearTextColor()

                is EditorInputAction.DeleteIn -> composer?.deleteIn(
                    action.start.toUInt(),
                    action.end.toUInt()
                )

                is EditorInputAction.Delete -> composer?.delete()
                is EditorInputAction.SetLink -> composer?.setLink(
                    url = action.url,
                    attributes = emptyList()
                )

                is EditorInputAction.RemoveLink -> composer?.removeLinks()
                is EditorInputAction.SetLinkWithText -> composer?.setLinkWithText(
                    action.link,
                    action.text,
                    attributes = emptyList()
                )

                is EditorInputAction.ReplaceAllHtml -> composer?.setContentFromHtml(action.html)
                is EditorInputAction.ReplaceAllMarkdown -> composer?.setContentFromMarkdown(action.markdown)
                is EditorInputAction.Undo -> composer?.undo()
                is EditorInputAction.Redo -> composer?.redo()
                is EditorInputAction.ToggleList ->
                    if (action.ordered) composer?.orderedList() else composer?.unorderedList()

                is EditorInputAction.CodeBlock -> composer?.codeBlock()
                is EditorInputAction.Quote -> composer?.quote()
                is EditorInputAction.Indent -> composer?.indent()
                is EditorInputAction.Unindent -> composer?.unindent()
                is EditorInputAction.InsertMentionAtSuggestion -> insertMentionAtSuggestion(action)
                is EditorInputAction.InsertAtRoomMentionAtSuggestion -> insertAtRoomMentionAtSuggestion()
                is EditorInputAction.UpdateSelection -> composer?.select(action.start, action.end)
            }
        }.onFailure { error ->
            if (error is TextColorException &&
                (action is EditorInputAction.SetTextColor ||
                    action is EditorInputAction.ClearTextColor ||
                    action is EditorInputAction.ApplyInlineFormat && action.format is InlineFormat.TextColor)
            ) throw error
            onComposerFailure(error)
        }
            .getOrNull()

        composer?.log()

        return handleComposerUpdates(update)
    }

    private fun handleComposerUpdates(update: ComposerUpdate?): ComposerResult? {
        if (update != null) {
            selectedTextColorsCallback?.let { callback ->
                selectedTextColors()?.let(callback)
            }
            val menuState = update.menuState()
            if (menuState is MenuState.Update) {
                actionStatesCallback?.invoke(menuState.actionStates)
            }

            val menuAction = update.menuAction()
            if (menuAction !is MenuAction.Keep) {
                curMenuAction = menuAction
                menuActionCallback?.invoke(menuAction)
            }

            val linkActionUpdate = update.linkAction()
            if (linkActionUpdate is LinkActionUpdate.Update) {
                curLinkAction = linkActionUpdate.linkAction.toApiModel()
                linkActionCallback?.invoke(curLinkAction)
            }
        }

        return when (val textUpdate = update?.textUpdate()) {
            is TextUpdate.ReplaceAll -> {
                val replacementHtml = textUpdate.replacementHtml.string()

                recoveryContentPlainText = composer?.getContentAsPlainText() ?: ""

                val mentionsState = getMentionsState()
                mentionsStateCallback?.invoke(mentionsState)

                ComposerResult.ReplaceText(
                    text = stringToSpans(replacementHtml),
                    selection = textUpdate.startUtf16Codeunit.toInt()..textUpdate.endUtf16Codeunit.toInt(),
                )
            }

            is TextUpdate.Select -> {
                val selection = textUpdate.startUtf16Codeunit.toInt()..textUpdate.endUtf16Codeunit.toInt()
                ComposerResult.SelectionUpdated(selection = selection)
            }
            is TextUpdate.Keep,
            null -> null
        }
    }

    fun getContentAsMessageHtml(): String =
        runCatching {
            composer?.getContentAsMessageHtml().orEmpty()
        }.onFailure {
            rustErrorCollector?.onRustError(it)
        }.getOrElse {
            recoveryContentPlainText
        }

    fun getContentAsMessageMarkdown(): String = runCatching {
        composer?.getContentAsMessageMarkdown().orEmpty()
    }.onFailure(
        ::onComposerFailure
    ).getOrElse {
        recoveryContentPlainText
    }

    fun getMarkdown(): String = runCatching {
        composer?.getContentAsMarkdown().orEmpty()
    }.onFailure(
        ::onComposerFailure
    ).getOrElse {
        recoveryContentPlainText
    }

    fun getCurrentFormattedText(): CharSequence {
        return stringToSpans(getInternalHtml())
    }

    /**
     * Get the Rust model's internal representation of it's content.
     *
     * Note that this should not be used for messages; instead [getContentAsMessageHtml] should be used.
     */
    fun getInternalHtml(): String = runCatching {
        composer?.getContentAsHtml().orEmpty()
    }.onFailure(
        ::onComposerFailure
    ).getOrElse {
        recoveryContentPlainText
    }

    fun actionStates(): Map<ComposerAction, ActionState>? = runCatching {
        composer?.actionStates()
    }.onFailure(
        ::onComposerFailure
    ).getOrNull()

    fun selectedTextColors(): List<String>? = runCatching {
        composer?.selectedTextColors()
    }.onFailure(
        ::onComposerFailure
    ).getOrNull()

    fun getLinkAction(): LinkAction? = runCatching {
        composer?.getLinkAction()?.toApiModel()
    }.onFailure(
        ::onComposerFailure
    ).getOrNull()

    fun getMentionsState(): MentionsState? = runCatching {
        composer?.getMentionsState()
    }.onFailure(
        ::onComposerFailure
    ).getOrNull()

    fun rerender(): CharSequence =
        stringToSpans(getInternalHtml())

    private fun onComposerFailure(error: Throwable, attemptContentRecovery: Boolean = true) {
        rustErrorCollector?.onRustError(error)

        if (crashOnComposerFailure) {
            throw error
        }

        if (error is InternalException) { // InternalException means Rust panic
            // Recover from the crash
            (composer as? ComposerModel)?.destroy()
            composer = provideComposer()

            if (attemptContentRecovery) {
                runCatching {
                    composer?.replaceText(recoveryContentPlainText)
                }.onFailure {
                    onComposerFailure(it, attemptContentRecovery = false)
                }
            }
        }
    }

    private fun insertMentionAtSuggestion(action: EditorInputAction.InsertMentionAtSuggestion): ComposerUpdate? {
        val (url, text) = action

        val suggestion = (curMenuAction as? MenuAction.Suggestion)
            ?.suggestionPattern
            ?: return null

        return runCatching {
            composer?.insertMentionAtSuggestion(
                url = url,
                text = text,
                suggestion = suggestion,
                attributes = emptyList()
            )
        }.onFailure(
            ::onComposerFailure
        ).getOrNull()
    }

    private fun insertAtRoomMentionAtSuggestion(): ComposerUpdate? {
        val suggestion = (curMenuAction as? MenuAction.Suggestion)
            ?.suggestionPattern
            ?: return null

        return runCatching {
            composer?.insertAtRoomMentionAtSuggestion(suggestion)
        }.onFailure(
            ::onComposerFailure
        ).getOrNull()
    }

    private fun replaceTextSuggestion(action: EditorInputAction.ReplaceTextSuggestion): ComposerUpdate? {
        val suggestion = (curMenuAction as? MenuAction.Suggestion)
            ?.suggestionPattern
            ?: return null

        return runCatching {
            composer?.replaceTextSuggestion(
                suggestion = suggestion,
                newText = action.value,
                appendSpace = true
            )
        }.onFailure(
            ::onComposerFailure
        ).getOrNull()
    }

    @VisibleForTesting
    internal fun testComposerCrashRecovery() {
        val crashOnComposerFailure = this.crashOnComposerFailure

        // Normally debug builds should fail fast and crash but
        // we disable this behaviour in order to test the recovery
        // behaviour
        this.crashOnComposerFailure = false

        onComposerFailure(InternalException("This should only happen in tests."))

        this.crashOnComposerFailure = crashOnComposerFailure
    }

    private fun stringToSpans(string: String): CharSequence = htmlConverter?.fromHtmlToSpans(string) ?: run {
            Timber.e("HtmlConverter not set. This seems like a configuration issue.")
            ""
        }
}
