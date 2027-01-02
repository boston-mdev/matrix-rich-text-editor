package io.element.android.wysiwyg

import uniffi.wysiwyg_composer.TypingShortcutConfig

/**
 * Selects which typing shortcuts the editor applies while the user types
 * (for example `**bold**`, `` `code` `` or `> quote`).
 *
 * Disabling a shortcut only stops the typing mechanism. Pasted text is still converted,
 * and the formats stay available through the toolbar.
 */
data class HandoverConfig(
    val enabledBold: Boolean = true,
    val enabledItalic: Boolean = true,
    val enabledInlineCode: Boolean = true,
    val enabledStrikeThrough: Boolean = true,
    val enabledCodeBlock: Boolean = true,
    val enabledQuote: Boolean = true,
    val enabledLink: Boolean = true,
    val enabledTextColor: Boolean = true,
    val enabledList: Boolean = true,
) {
    internal val allEnabled: Boolean
        get() = this == HandoverConfig()

    internal fun toTypingShortcutConfig() = TypingShortcutConfig(
        bold = enabledBold,
        italic = enabledItalic,
        inlineCode = enabledInlineCode,
        strikeThrough = enabledStrikeThrough,
        codeBlock = enabledCodeBlock,
        link = enabledLink,
        textColor = enabledTextColor,
        list = enabledList,
    )
}
