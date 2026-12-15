/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.compose

import androidx.compose.ui.test.junit4.createComposeRule
import io.element.android.wysiwyg.compose.testutils.ComposerActions
import io.element.android.wysiwyg.compose.testutils.StateFactory
import io.element.android.wysiwyg.compose.testutils.copy
import io.element.android.wysiwyg.compose.testutils.showContent
import io.element.android.wysiwyg.test.rules.createFlakyEmulatorRule
import io.element.android.wysiwyg.utils.NBSP
import io.element.android.wysiwyg.view.models.InlineFormat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import uniffi.wysiwyg_composer.ActionState
import uniffi.wysiwyg_composer.ComposerAction
import uniffi.wysiwyg_composer.MentionsState
import uniffi.wysiwyg_composer.TextColorException

class RichTextEditorActionsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val flakyEmulatorRule = createFlakyEmulatorRule(retry = false)

    @Test
    fun testBold() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleInlineFormat(InlineFormat.Bold)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.BOLD to ActionState.REVERSED
                )
            ),
            state.actions
        )
    }

    @Test
    fun testItalic() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleInlineFormat(InlineFormat.Italic)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.ITALIC to ActionState.REVERSED
                )
            ),
            state.actions
        )
    }

    @Test
    fun testSetTextColor() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)
        state.setHtml("hello")
        composeTestRule.awaitIdle()
        state.setSelection(1, 4)
        composeTestRule.awaitIdle()

        val error = try {
            state.setTextColor("invalid")
            null
        } catch (error: TextColorException) {
            error
        }
        assertNotNull(error)
        assertTrue(state.setTextColor("#ff0000"))
        composeTestRule.awaitIdle()
        assertEquals("h<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">ell</span>o", state.messageHtml)
        assertEquals("h{#ff0000}(ell)o", state.messageMarkdown)
        assertEquals(ActionState.REVERSED, state.actions[ComposerAction.COLOR])
        assertEquals(listOf("#ff0000"), state.selectedTextColors)

        state.toggleInlineFormat(InlineFormat.TextColor("#0000ff"))
        composeTestRule.awaitIdle()
        assertEquals(ActionState.REVERSED, state.actions[ComposerAction.COLOR])
        assertEquals(listOf("#0000ff"), state.selectedTextColors)
        assertTrue(state.messageHtml.contains("data-mx-color=\"#0000ff\""))

        state.setSelection(0, 2)
        composeTestRule.awaitIdle()
        assertEquals(ActionState.ENABLED, state.actions[ComposerAction.COLOR])
    }

    @Test
    fun testTextColorSkipsLinks() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)
        state.setHtml("a<a href=\"https://example.org\">link</a>b")
        composeTestRule.awaitIdle()

        state.setSelection(1, 5)
        composeTestRule.awaitIdle()
        assertEquals(ActionState.DISABLED, state.actions[ComposerAction.COLOR])

        state.setSelection(0, 6)
        composeTestRule.awaitIdle()
        assertEquals(ActionState.ENABLED, state.actions[ComposerAction.COLOR])
        assertTrue(state.setTextColor("#ff0000"))
        composeTestRule.awaitIdle()
        assertEquals(
            "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a</span><a href=\"https://example.org\">link</a><span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">b</span>",
            state.messageHtml
        )
    }

    @Test
    fun testSetLinkClearsTextColor() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)
        state.setHtml("<span data-mx-color=\"#ff0000\">hello</span>")
        composeTestRule.awaitIdle()
        state.setSelection(1, 4)
        composeTestRule.awaitIdle()

        state.setLink("https://example.org")
        composeTestRule.awaitIdle()
        assertEquals(
            "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">h</span><a href=\"https://example.org\">ell</a><span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">o</span>",
            state.messageHtml
        )
        assertEquals(ActionState.DISABLED, state.actions[ComposerAction.COLOR])
        assertEquals(emptyList<String>(), state.selectedTextColors)
    }

    @Test
    fun testSelectedTextColorsFollowSelectionWhenActionStateDoesNotChange() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)
        state.setHtml(
            "<span data-mx-color=\"#ff0000\">a</span>" +
                "<span data-mx-color=\"#0000ff\">b</span>" +
                "<span data-mx-color=\"#ff0000\">c</span>d"
        )
        composeTestRule.awaitIdle()

        state.setSelection(0, 1)
        composeTestRule.awaitIdle()
        assertEquals(ActionState.REVERSED, state.actions[ComposerAction.COLOR])
        assertEquals(listOf("#ff0000"), state.selectedTextColors)

        state.setSelection(1, 2)
        composeTestRule.awaitIdle()
        assertEquals(ActionState.REVERSED, state.actions[ComposerAction.COLOR])
        assertEquals(listOf("#0000ff"), state.selectedTextColors)

        state.setSelection(0, 4)
        composeTestRule.awaitIdle()
        assertEquals(listOf("#ff0000", "#0000ff"), state.selectedTextColors)

        state.setSelection(3, 4)
        composeTestRule.awaitIdle()
        assertEquals(emptyList<String>(), state.selectedTextColors)
    }

    @Test
    fun testClearTextColor() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)
        state.setHtml("<span data-mx-color=\"#ff0000\">ab</span><span data-mx-color=\"#0000ff\">cd</span>")
        composeTestRule.awaitIdle()
        state.setSelection(1, 3)
        composeTestRule.awaitIdle()
        assertEquals(listOf("#ff0000", "#0000ff"), state.selectedTextColors)

        assertTrue(state.clearTextColor())
        composeTestRule.awaitIdle()
        assertEquals(
            "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a</span>bc<span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">d</span>",
            state.messageHtml
        )
        assertEquals(emptyList<String>(), state.selectedTextColors)
        assertEquals(false, state.clearTextColor())

        state.undo()
        composeTestRule.awaitIdle()
        assertEquals(listOf("#ff0000", "#0000ff"), state.selectedTextColors)

        state.setSelection(0)
        composeTestRule.awaitIdle()
        val error = try {
            state.clearTextColor()
            null
        } catch (error: TextColorException) {
            error
        }
        assertNotNull(error)
    }

    @Test
    fun testStrikeThrough() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleInlineFormat(InlineFormat.StrikeThrough)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.STRIKE_THROUGH to ActionState.REVERSED
                )
            ),
            state.actions
        )
    }

    @Test
    fun testUnderline() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleInlineFormat(InlineFormat.Underline)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.UNDERLINE to ActionState.REVERSED
                )
            ),
            state.actions
        )
    }

    @Test
    fun testQuote() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleQuote()
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.QUOTE to ActionState.REVERSED,
                )
            ),
            state.actions
        )
    }

    @Test
    fun testCodeBlock() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleCodeBlock()
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.CODE_BLOCK to ActionState.REVERSED,
                    ComposerAction.INLINE_CODE to ActionState.DISABLED,
                    ComposerAction.QUOTE to ActionState.DISABLED,
                    ComposerAction.LINK to ActionState.DISABLED,
                    ComposerAction.UNORDERED_LIST to ActionState.DISABLED,
                    ComposerAction.ORDERED_LIST to ActionState.DISABLED,
                )
            ),
            state.actions
        )
    }

    @Test
    fun testInlineCode() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleInlineFormat(InlineFormat.InlineCode)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.INLINE_CODE to ActionState.REVERSED,
                    ComposerAction.LINK to ActionState.DISABLED,
                    ComposerAction.BOLD to ActionState.DISABLED,
                    ComposerAction.STRIKE_THROUGH to ActionState.DISABLED,
                    ComposerAction.ITALIC to ActionState.DISABLED,
                    ComposerAction.UNDERLINE to ActionState.DISABLED,
                    ComposerAction.COLOR to ActionState.DISABLED,
                )
            ),
            state.actions
        )
    }

    @Test
    fun testUndoRedo() = runTest {
        val state = StateFactory.createState()
        composeTestRule.showContent(state)

        state.toggleInlineFormat(InlineFormat.Bold)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.BOLD to ActionState.REVERSED
                )
            ),
            state.actions
        )

        state.undo()
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.REDO to ActionState.ENABLED,
                )
            ),
            state.actions
        )

        state.redo()
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.BOLD to ActionState.REVERSED
                )
            ),
            state.actions
        )
    }

    @Test
    fun testOrderedList() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.toggleList(ordered = true)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.ORDERED_LIST to ActionState.REVERSED,
                )
            ), state.actions)
    }

    @Test
    fun testUnorderedList() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.toggleList(ordered = false)
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.UNORDERED_LIST to ActionState.REVERSED,
                )
            ), state.actions)

    }

    @Test
    fun testIndent() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.setHtml("<ol><li>Test</li><li>Test</li></ol>")
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.ORDERED_LIST to ActionState.REVERSED,
                    ComposerAction.INDENT to ActionState.ENABLED,
                    ComposerAction.UNINDENT to ActionState.DISABLED,
                )
            ), state.actions)

        state.indent()
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.ORDERED_LIST to ActionState.REVERSED,
                    ComposerAction.INDENT to ActionState.DISABLED,
                    ComposerAction.UNINDENT to ActionState.ENABLED,
                )
            ), state.actions)
    }

    @Test
    fun testUnindent() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.setHtml("<ol><li>Test</li><li><ol><li>Test</li></ol></li></ol>")
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.ORDERED_LIST to ActionState.REVERSED,
                    ComposerAction.INDENT to ActionState.DISABLED,
                    ComposerAction.UNINDENT to ActionState.ENABLED,
                )
            ), state.actions)

        state.unindent()
        composeTestRule.awaitIdle()

        assertEquals(
            ComposerActions.DEFAULT_ACTIONS.copy(
                mapOf(
                    ComposerAction.UNDO to ActionState.ENABLED,
                    ComposerAction.ORDERED_LIST to ActionState.REVERSED,
                    ComposerAction.INDENT to ActionState.ENABLED,
                    ComposerAction.UNINDENT to ActionState.DISABLED,
                )
            ), state.actions)

    }

    @Test
    fun testReplaceSuggestionText() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.setHtml("/")
        composeTestRule.awaitIdle()

        state.replaceSuggestion("/shrug")
        composeTestRule.awaitIdle()

        assertEquals("/shrug$NBSP", state.messageHtml)
    }

    @Test
    fun testInsertMentionAtSuggestion() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.setHtml("@")
        composeTestRule.awaitIdle()

        state.insertMentionAtSuggestion("@jonny", "https://matrix.to/#/@jonny:matrix.org")
        composeTestRule.awaitIdle()

        assertEquals(
            MentionsState(
                userIds = listOf("@jonny:matrix.org"),
                roomIds = emptyList(),
                roomAliases = emptyList(),
                hasAtRoomMention = false,
            ),
            state.mentionsState
        )
    }

    @Test
    fun testInsertAtRoomMentionAtSuggestion() = runTest {
        val state = StateFactory.createState()

        composeTestRule.showContent(state)

        state.setHtml("@")
        composeTestRule.awaitIdle()

        state.insertAtRoomMentionAtSuggestion()
        composeTestRule.awaitIdle()

        assertEquals(
            MentionsState(
                userIds = emptyList(),
                roomIds = emptyList(),
                roomAliases = emptyList(),
                hasAtRoomMention = true
            ),
            state.mentionsState
        )
    }

}
