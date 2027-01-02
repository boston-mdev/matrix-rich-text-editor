// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

//! Typing shortcuts that turn `[text](url)`, `**bold**`, `__bold__`, `***bold italic***`, `_italic_`, `*italic*`, lists (`- `, `1. `), `~~strike~~`, `<del>strike</del>` and `` `code` `` into
//! formatted text as soon as the closing delimiter is typed.

use crate::dom::nodes::dom_node::DomNodeKind;
use crate::dom::nodes::DomNode;
use crate::dom::unicode_string::UnicodeStrExt;
use crate::{ComposerModel, InlineFormatType, Location, UnicodeString};

/// Which typing shortcuts are applied while the user types. Pasting always uses
/// [`HandoverConfig::default`], so pasted markdown is still converted.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct HandoverConfig {
    pub bold: bool,
    pub italic: bool,
    pub inline_code: bool,
    pub strike_through: bool,
    pub code_block: bool,
    pub link: bool,
    pub text_color: bool,
    pub list: bool,
}

impl Default for HandoverConfig {
    fn default() -> Self {
        Self {
            bold: true,
            italic: true,
            inline_code: true,
            strike_through: true,
            code_block: true,
            link: true,
            text_color: true,
            list: true,
        }
    }
}

impl HandoverConfig {
    fn enables(&self, format: &InlineFormatType) -> bool {
        match format {
            InlineFormatType::Bold => self.bold,
            InlineFormatType::Italic => self.italic,
            InlineFormatType::InlineCode => self.inline_code,
            InlineFormatType::StrikeThrough => self.strike_through,
            _ => false,
        }
    }
}

/// How many times a pasted range is scanned for shortcuts that wrap other converted shortcuts.
const MAX_SHORTCUT_PASSES: usize = 4;

struct FormatShortcut {
    open: &'static str,
    close: &'static str,
    format: InlineFormatType,
    /// Underscores are only delimiters at word edges, so snake_case_names are left alone.
    word_edges_only: bool,
}

fn shortcuts() -> [FormatShortcut; 8] {
    [
        // `***bold italic***`: both formats at once (see `apply_format_shortcuts`).
        FormatShortcut {
            open: "***",
            close: "***",
            format: InlineFormatType::Bold,
            word_edges_only: false,
        },
        FormatShortcut {
            open: "`",
            close: "`",
            format: InlineFormatType::InlineCode,
            word_edges_only: false,
        },
        FormatShortcut {
            open: "**",
            close: "**",
            format: InlineFormatType::Bold,
            word_edges_only: false,
        },
        // `*italic*` works inside words too (`text*italic*text`), unlike `_`; a `*` that belongs
        // to `**` is left to bold (see the check in `apply_format_shortcuts`).
        FormatShortcut {
            open: "*",
            close: "*",
            format: InlineFormatType::Italic,
            word_edges_only: false,
        },
        FormatShortcut {
            open: "~~",
            close: "~~",
            format: InlineFormatType::StrikeThrough,
            word_edges_only: false,
        },
        FormatShortcut {
            open: "<del>",
            close: "</del>",
            format: InlineFormatType::StrikeThrough,
            word_edges_only: false,
        },
        FormatShortcut {
            open: "__",
            close: "__",
            format: InlineFormatType::Bold,
            word_edges_only: true,
        },
        FormatShortcut {
            open: "_",
            close: "_",
            format: InlineFormatType::Italic,
            word_edges_only: true,
        },
    ]
}

/// `Some(false)` for `-`, `*`, `+` and `Some(true)` for `1.`, `12)` when `marker` is a list marker.
fn list_marker(marker: &str) -> Option<bool> {
    if matches!(marker, "-" | "*" | "+") {
        return Some(false);
    }
    let digits = marker.strip_suffix(['.', ')'])?;
    (!digits.is_empty()
        && digits.len() <= 9
        && digits.chars().all(|c| c.is_ascii_digit()))
    .then_some(true)
}

/// Whether `line` starts with a list marker followed by a space (`- a`, `* a`, `1. a`).
pub(crate) fn is_markdown_list_line(line: &str) -> bool {
    let line = line.trim_start();
    line.split_once(' ')
        .is_some_and(|(marker, rest)| {
            list_marker(marker).is_some() && !rest.trim().is_empty()
        })
}

struct MarkdownLink<'a> {
    open_byte: usize,
    content_byte: usize,
    content_end_byte: usize,
    url: &'a str,
}

/// Characters a backslash escapes in markdown, so the character is text and not a delimiter.
const ESCAPABLE: &str = "\\`*_{}[]()#+-.!~<>|";

/// Whether the character at `byte` is escaped: preceded by an odd number of backslashes.
fn is_escaped(text: &str, byte: usize) -> bool {
    text[..byte].chars().rev().take_while(|c| *c == '\\').count() % 2 == 1
}

/// The last `pattern` in `text` that is not escaped.
fn rfind_unescaped(text: &str, pattern: &str) -> Option<usize> {
    text.rmatch_indices(pattern)
        .map(|(byte, _)| byte)
        .find(|byte| !is_escaped(text, *byte))
}

/// Byte offsets of the backslashes of `text` that escape the character after them.
fn escaping_backslashes(text: &str) -> Vec<usize> {
    let mut found = Vec::new();
    let mut chars = text.char_indices().peekable();
    while let Some((byte, c)) = chars.next() {
        if c == '\\' {
            if let Some(&(_, next)) = chars.peek() {
                if ESCAPABLE.contains(next) {
                    found.push(byte);
                    chars.next();
                }
            }
        }
    }
    found
}

/// Parses `[content](url` (the closing parenthesis already removed) at the end of `text`.
fn parse_link(text: &str) -> Option<MarkdownLink<'_>> {
    let url_open = text.rfind("](")?;
    if is_escaped(text, url_open) {
        return None;
    }
    let url = &text[url_open + 2..];
    if url.is_empty() || url.contains(|c: char| c.is_whitespace() || "()[]".contains(c)) {
        return None;
    }
    let open_byte = text[..url_open].rfind('[')?;
    if is_escaped(text, open_byte) {
        return None;
    }
    let content = &text[open_byte + 1..url_open];
    if content.is_empty() || content.contains(['\n', '\r', '[', ']']) {
        return None;
    }
    Some(MarkdownLink {
        open_byte,
        content_byte: open_byte + 1,
        content_end_byte: url_open,
        url,
    })
}

impl<S> ComposerModel<S>
where
    S: UnicodeString,
{
    /// Only plain text: no links, code blocks or inline code around or inside the range.
    fn is_plain_text_range(&self, start: usize, end: usize) -> bool {
        let range = self.state.dom.find_range(start, end);
        let is_plain = range
            .leaves()
            .filter(|loc| loc.start_offset < loc.end_offset)
            .all(|loc| {
                matches!(
                    self.state.dom.lookup_node(&loc.node_handle),
                    DomNode::Text(_)
                ) && !loc.node_handle.with_ancestors().iter().any(|handle| {
                    matches!(
                        self.state.dom.lookup_node(handle).kind(),
                        DomNodeKind::Link
                            | DomNodeKind::CodeBlock
                            | DomNodeKind::Formatting(InlineFormatType::InlineCode)
                    )
                })
            });
        is_plain
    }

    fn in_list_item(&self, start: usize, end: usize) -> bool {
        self.state
            .dom
            .find_range(start, end)
            .locations
            .iter()
            .any(|loc| loc.kind == DomNodeKind::ListItem)
    }

    /// Whether the text in `start..end` sits inside a formatting node of the given type.
    fn range_in_format(
        &self,
        start: usize,
        end: usize,
        format: &InlineFormatType,
    ) -> bool {
        let range = self.state.dom.find_range(start, end);
        let result = range
            .leaves()
            .filter(|loc| loc.start_offset < loc.end_offset)
            .any(|loc| {
                loc.node_handle.with_ancestors().iter().any(|handle| {
                    self.state
                        .dom
                        .lookup_node(handle)
                        .is_formatting_node_of_type(format)
                })
            });
        result
    }

    /// The link around the text in `start..end`, as its handle, start position and url.
    fn link_around(
        &self,
        start: usize,
        end: usize,
    ) -> Option<(crate::DomHandle, usize, S)> {
        let range = self.state.dom.find_range(start, end);
        let handle = range
            .leaves()
            .filter(|loc| loc.start_offset < loc.end_offset)
            .find_map(|loc| {
                loc.node_handle.with_ancestors().into_iter().find(|handle| {
                    self.state.dom.lookup_node(handle).kind() == DomNodeKind::Link
                })
            })?;
        let position = range
            .locations
            .iter()
            .find(|loc| loc.node_handle == handle)?
            .position;
        let url = self.state.dom.lookup_container(&handle).get_link_url()?;
        Some((handle, position, url))
    }

    /// Independent of [`HandoverConfig`]: the reset applies whichever shortcuts are enabled.
    /// After a space has just been typed at the end of bold, italic, strike-through, inline code
    /// or a link, moves the space out of that format so the next text starts plain.
    /// Returns whether something changed.
    pub(crate) fn reset_formats_after_space(&mut self) -> bool {
        let (start, end) = self.safe_selection();
        if start != end || start == 0 {
            return false;
        }
        let cursor = start;
        let text_len = self.state.dom.text_len();
        let space = cursor - 1..cursor;
        let mut changed = false;

        for format in [
            InlineFormatType::Bold,
            InlineFormatType::Italic,
            InlineFormatType::StrikeThrough,
            InlineFormatType::InlineCode,
        ] {
            let continues = cursor < text_len
                && self.range_in_format(cursor, cursor + 1, &format);
            if self.range_in_format(space.start, space.end, &format)
                && !continues
            {
                self.unformat_range(space.start, space.end, &format);
                changed = true;
            }
        }

        if let Some((handle, link_start, url)) =
            self.link_around(space.start, space.end)
        {
            let continues = cursor < text_len
                && self
                    .link_around(cursor, cursor + 1)
                    .is_some_and(|(next, _, _)| next == handle);
            if !continues && link_start < space.start {
                self.state.start = Location::from(space.start);
                self.state.end = Location::from(space.end);
                self.remove_links();
                self.state.start = Location::from(link_start);
                self.state.end = Location::from(space.start);
                self.set_link(url, Vec::new());
                changed = true;
            }
        }

        self.state.start = Location::from(cursor);
        self.state.end = Location::from(cursor);
        changed
    }

    /// Looks for a complete shortcut whose closing delimiter ends exactly at the cursor, removes
    /// its delimiters and formats the text between them. Returns whether something was applied.
    /// Applies the shortcuts that end anywhere between `begin` and `end` (for pasted text), from the
    /// end backwards so the positions still to check are not moved. Leaves the cursor at the end of
    /// the text, wherever the conversions moved it.
    /// Contiguous text runs of the document with the position of their first character.
    fn text_segments(&self) -> Vec<(usize, String)> {
        let mut segments: Vec<(usize, String)> = Vec::new();
        let range = self.state.dom.find_range(0, self.state.dom.text_len());
        for leaf in range.leaves() {
            let DomNode::Text(text) =
                self.state.dom.lookup_node(&leaf.node_handle)
            else {
                continue;
            };
            let part = text.data().to_string();
            if let Some((base, previous)) = segments.last_mut() {
                if *base + S::from(previous.as_str()).len() == leaf.position {
                    previous.push_str(&part);
                    continue;
                }
            }
            segments.push((leaf.position, part));
        }
        segments
    }

    /// Removes the backslash of markdown escapes (`\*`, `\[`, `\\`) in `begin..end`, which is
    /// plain text only: the escaped character stays, as text. Code and links are left as they are.
    fn unescape_between(&mut self, begin: usize, end: usize) {
        let mut positions = Vec::new();
        for (base, text) in self.text_segments() {
            for byte in escaping_backslashes(&text) {
                let position = base + S::from(&text[..byte]).len();
                if position >= begin && position < end {
                    positions.push(position);
                }
            }
        }
        for position in positions.into_iter().rev() {
            if self.is_plain_text_range(position, position + 1) {
                self.do_replace_text_in(S::default(), position, position + 1);
            }
        }
    }

    pub(crate) fn apply_format_shortcuts_between(
        &mut self,
        begin: usize,
        end: usize,
        config: &HandoverConfig,
    ) -> bool {
        let initial_len = self.state.dom.text_len();
        let mut changed = false;
        // A format around other formats (`*italic with **bold** inside*`) can only be found once the
        // inner one is converted, so the range is scanned again until nothing changes.
        for _ in 0..MAX_SHORTCUT_PASSES {
            let removed_so_far =
                initial_len.saturating_sub(self.state.dom.text_len());
            let mut position = end.saturating_sub(removed_so_far);
            let mut pass_changed = false;
            while position > begin {
                self.state.start = Location::from(position);
                self.state.end = Location::from(position);
                if self.apply_format_shortcuts(config) {
                    pass_changed = true;
                    let (_, cursor) = self.safe_selection();
                    position = position.min(cursor);
                }
                position = position.saturating_sub(1);
            }
            if !pass_changed {
                break;
            }
            changed = true;
        }
        // Escapes are removed last, so the escaped delimiters were not read as formats above.
        let removed_so_far = initial_len.saturating_sub(self.state.dom.text_len());
        let length_before_unescape = self.state.dom.text_len();
        self.unescape_between(begin, end.saturating_sub(removed_so_far));
        changed |= self.state.dom.text_len() != length_before_unescape;
        let removed = initial_len.saturating_sub(self.state.dom.text_len());
        let final_cursor = end.saturating_sub(removed);
        self.state.start = Location::from(final_cursor);
        self.state.end = Location::from(final_cursor);
        changed
    }

    pub(crate) fn apply_format_shortcuts(
        &mut self,
        config: &HandoverConfig,
    ) -> bool {
        let (start, end) = self.safe_selection();
        if start != end {
            return false;
        }
        let cursor = end;

        // Contiguous text around the cursor, with the position of its first character.
        let mut segments: Vec<(usize, String)> = Vec::new();
        let range = self.state.dom.find_range(0, self.state.dom.text_len());
        for leaf in range.leaves() {
            let DomNode::Text(text) =
                self.state.dom.lookup_node(&leaf.node_handle)
            else {
                continue;
            };
            let part = text.data().to_string();
            if let Some((base, previous)) = segments.last_mut() {
                if *base + S::from(previous.as_str()).len() == leaf.position {
                    previous.push_str(&part);
                    continue;
                }
            }
            segments.push((leaf.position, part));
        }
        let Some((base, text)) = segments.into_iter().find(|(base, text)| {
            *base <= cursor && cursor <= *base + S::from(text.as_str()).len()
        }) else {
            return false;
        };
        let position = |byte: usize| base + S::from(&text[..byte]).len();

        // Byte offset of the cursor in the segment.
        let Some(cursor_byte) = text
            .char_indices()
            .map(|(byte, _)| byte)
            .chain(std::iter::once(text.len()))
            .find(|byte| position(*byte) == cursor)
        else {
            return false;
        };

        let before_cursor = &text[..cursor_byte];
        if let Some(without_close) =
            before_cursor
                .strip_suffix(')')
                .filter(|_| config.link && !is_escaped(before_cursor, before_cursor.len() - 1))
        {
            if let Some(link) = parse_link(without_close) {
                let open_start = position(link.open_byte);
                let content_start = position(link.content_byte);
                let content_end = position(link.content_end_byte);
                if self.is_plain_text_range(open_start, cursor) {
                    let url = link.url.to_owned();
                    // Formats inside the link text (`[**bold**](url)`) are converted first: once
                    // the link exists, its text is no longer plain text. Pasted text reaches this
                    // point with the markers of the inner formats still in it.
                    let length_before = self.state.dom.text_len();
                    let inner_config = HandoverConfig { link: false, ..*config };
                    self.apply_format_shortcuts_between(
                        content_start,
                        content_end,
                        &inner_config,
                    );
                    let removed =
                        length_before.saturating_sub(self.state.dom.text_len());
                    let content_end = content_end - removed;
                    let cursor = cursor - removed;
                    self.do_replace_text_in(S::default(), content_end, cursor);
                    self.do_replace_text_in(S::default(), open_start, content_start);
                    let new_end = open_start + (content_end - content_start);
                    self.state.start = Location::from(open_start);
                    self.state.end = Location::from(new_end);
                    self.set_link(S::from(url.as_str()), Vec::new());
                    self.state.start = Location::from(new_end);
                    self.state.end = Location::from(new_end);
                    return true;
                }
            }
        }

        // Typing ``` starts a code block that wraps the rest of the line.
        if config.code_block
            && before_cursor.ends_with("```")
            && !before_cursor[..cursor_byte - 3].ends_with('`')
        {
            let open_byte = cursor_byte - 3;
            let open_start = position(open_byte);
            if self.is_plain_text_range(open_start, cursor) {
                let rest_len = base + S::from(text.as_str()).len() - cursor;
                self.do_replace_text_in(S::default(), open_start, cursor);
                self.state.start = Location::from(open_start);
                self.state.end = Location::from(open_start);
                if open_byte > 0 {
                    // Text before the fence stays in its own paragraph.
                    self.enter();
                }
                let (block_start, _) = self.safe_selection();
                self.state.start = Location::from(block_start);
                self.state.end = Location::from(block_start + rest_len);
                self.code_block();
                let start = self.state.start;
                self.state.end = start;
                return true;
            }
        }

        // `- `, `* `, `+ ` and `1. ` at the start of a paragraph start a list.
        if config.list {
            if let Some(marker) = before_cursor.strip_suffix(' ') {
                if let Some(ordered) = list_marker(marker) {
                    let open_start = base;
                    if self.is_plain_text_range(open_start, cursor)
                        && !self.in_list_item(open_start, cursor)
                    {
                        self.do_replace_text_in(S::default(), open_start, cursor);
                        self.state.start = Location::from(open_start);
                        self.state.end = Location::from(open_start);
                        if ordered {
                            self.ordered_list();
                        } else {
                            self.unordered_list();
                        }
                        return true;
                    }
                }
            }
        }

        for shortcut in shortcuts() {
            let enabled = if shortcut.open == "***" {
                config.bold && config.italic
            } else {
                config.enables(&shortcut.format)
            };
            if !enabled {
                continue;
            }
            let before_cursor = &text[..cursor_byte];
            let Some(without_close) = before_cursor.strip_suffix(shortcut.close)
            else {
                continue;
            };
            if is_escaped(before_cursor, without_close.len()) {
                continue;
            }
            let Some(open_byte) = rfind_unescaped(without_close, shortcut.open)
            else {
                continue;
            };
            if shortcut.open == "`"
                && without_close[..open_byte].ends_with('`')
            {
                // Part of a ``` fence, handled as a code block.
                continue;
            }
            let content_byte = open_byte + shortcut.open.len();
            let content = &without_close[content_byte..];
            if content.is_empty()
                || content.contains(['\n', '\r'])
                || content.starts_with(char::is_whitespace)
                || content.ends_with(char::is_whitespace)
            {
                continue;
            }
            if shortcut.open == "~~" {
                // `~~~` is not a strike-through delimiter (it is a fence).
                let before = without_close[..open_byte].chars().next_back();
                let after = text[cursor_byte..].chars().next();
                if before == Some('~') || after == Some('~') {
                    continue;
                }
            }
            if shortcut.open == "**" {
                // `***a***` is bold italic; the extra stars are not part of a bold delimiter.
                let before = without_close[..open_byte].chars().next_back();
                let after = text[cursor_byte..].chars().next();
                if before == Some('*') || after == Some('*') {
                    continue;
                }
            }
            if shortcut.open == "*" {
                let before = without_close[..open_byte].chars().next_back();
                let after = text[cursor_byte..].chars().next();
                if before == Some('*') || after == Some('*') {
                    continue;
                }
            }
            if shortcut.word_edges_only {
                let before = without_close[..open_byte].chars().next_back();
                let after = text[cursor_byte..].chars().next();
                let is_word = |c: Option<char>| {
                    c.is_some_and(|c| c.is_alphanumeric() || c == '_')
                };
                if is_word(before) || is_word(after) {
                    continue;
                }
            }

            let open_start = position(open_byte);
            let content_start = position(content_byte);
            let content_end = position(content_byte + content.len());

            let safe = self.is_plain_text_range(open_start, cursor);
            if !safe {
                continue;
            }

            self.do_replace_text_in(S::default(), content_end, cursor);
            self.do_replace_text_in(S::default(), open_start, content_start);
            let new_end = open_start + (content_end - content_start);
            self.state.start = Location::from(open_start);
            self.state.end = Location::from(new_end);
            match shortcut.format {
                InlineFormatType::Bold if shortcut.open == "***" => {
                    self.bold();
                    self.italic()
                }
                InlineFormatType::Bold => self.bold(),
                InlineFormatType::Italic => self.italic(),
                InlineFormatType::StrikeThrough => self.strike_through(),
                InlineFormatType::InlineCode => self.inline_code(),
                _ => return false,
            };
            self.state.start = Location::from(new_end);
            self.state.end = Location::from(new_end);
            return true;
        }
        false
    }
}

#[cfg(test)]
mod test {
    use crate::tests::testutils_composer_model::{cm, tx};
    use crate::tests::testutils_conversion::utf16;
    use std::collections::HashMap;

    fn type_text(model: &mut crate::ComposerModel<widestring::Utf16String>, text: &str) {
        for ch in text.chars() {
            let (pos, _) = model.safe_selection();
            model
                .replace_text_in_with_color_shortcuts(
                    utf16(&ch.to_string()),
                    pos,
                    pos,
                    &HashMap::new(),
                )
                .unwrap();
        }
    }

    fn type_with(
        model: &mut crate::ComposerModel<widestring::Utf16String>,
        text: &str,
        config: &super::HandoverConfig,
    ) {
        for ch in text.chars() {
            let (pos, _) = model.safe_selection();
            model
                .replace_text_in_with_shortcuts(
                    utf16(&ch.to_string()),
                    pos,
                    pos,
                    &HashMap::new(),
                    config,
                )
                .unwrap();
        }
    }

    #[test]
    fn typing_double_asterisks_applies_bold() {
        let mut model = cm("|");
        type_text(&mut model, "**abc**");
        assert_eq!(tx(&model), "<strong>abc|</strong>");
    }

    #[test]
    fn typing_underscores_applies_italic() {
        let mut model = cm("|");
        type_text(&mut model, "_abc_");
        assert_eq!(tx(&model), "<em>abc|</em>");
    }

    #[test]
    fn typing_del_tags_applies_strike_through() {
        let mut model = cm("|");
        type_text(&mut model, "<del>abc</del>");
        assert_eq!(tx(&model), "<del>abc|</del>");
    }

    #[test]
    fn typing_backticks_applies_inline_code() {
        let mut model = cm("|");
        type_text(&mut model, "`abc`");
        assert_eq!(tx(&model), "<code>abc|</code>");
    }

    #[test]
    fn typing_triple_backticks_at_line_start_applies_code_block() {
        let mut model = cm("|");
        type_text(&mut model, "```abc");
        assert_eq!(tx(&model), "<pre><code>abc|</code></pre>");
    }

    #[test]
    fn exiting_a_fence_code_block_with_enter_twice_then_typing_stays_outside() {
        let mut model = cm("|");
        type_text(&mut model, "```abc");
        model.enter();
        model.enter();
        type_text(&mut model, "after");
        let html = tx(&model);
        assert_eq!(html, "<pre><code>abc</code></pre><p>after|</p>");
        model.enter();
        type_text(&mut model, "more");
        let html = tx(&model);
        assert_eq!(
            html,
            "<pre><code>abc</code></pre><p>after</p><p>more|</p>"
        );
    }

    #[test]
    fn toolbar_state_after_exiting_a_fence_code_block_is_not_code_block() {
        use crate::ComposerAction;
        let mut model = cm("|");
        type_text(&mut model, "line 1");
        model.enter();
        type_text(&mut model, "```code");
        assert!(model.action_is_reversed(ComposerAction::CodeBlock));
        model.enter();
        type_text(&mut model, "x");
        model.enter();
        assert!(model.action_is_reversed(ComposerAction::CodeBlock));
        // Second enter on the empty line exits the code block.
        let (pos, _) = model.safe_selection();
        let update = model
            .replace_text_in_with_color_shortcuts(
                utf16("\n"),
                pos,
                pos,
                &HashMap::new(),
            )
            .unwrap();
        let html = tx(&model);
        assert!(html.ends_with("</code></pre><p>&nbsp;|</p>"), "unexpected html: {html}");
        assert!(
            !model.action_is_reversed(ComposerAction::CodeBlock),
            "code block still reversed after exit, update: {:?}",
            update.menu_state
        );
        type_text(&mut model, "y");
        assert!(
            !model.action_is_reversed(ComposerAction::CodeBlock),
            "code block reversed after typing outside: {}",
            tx(&model)
        );
    }

    #[test]
    fn selecting_the_line_after_an_exited_fence_code_block_is_not_code_block() {
        use crate::{ComposerAction, Location};
        let mut model = cm("|");
        type_text(&mut model, "line 1");
        model.enter();
        type_text(&mut model, "```code line 2");
        model.enter();
        type_text(&mut model, "code line 3");
        model.enter();
        model.enter();
        type_text(&mut model, "out code line 4");
        let html = tx(&model);
        assert_eq!(
            html,
            "<p>line 1</p><pre><code>code line 2\ncode line 3</code></pre><p>out code line 4|</p>",
            "unexpected html"
        );
        let (_, end) = model.safe_selection();
        let line_len = "out code line 4".len();
        let line_start = end - line_len;
        for (from, to) in [
            (line_start, end),
            (line_start - 1, end),
            (line_start + 1, end),
            (end, end),
            (line_start, line_start),
        ] {
            model.select(Location::from(from), Location::from(to));
            assert!(
                !model.action_is_reversed(ComposerAction::CodeBlock),
                "code block reversed for selection {from}..{to} of {html}"
            );
        }
    }

    /// Mimics the Android toolbar: it only changes when an update carries a new menu state.
    #[test]
    fn toolbar_the_ui_receives_after_exiting_a_fence_code_block_is_not_code_block() {
        use crate::action_state::ActionState;
        use crate::{ComposerAction, Location, MenuState};
        let mut ui: HashMap<ComposerAction, ActionState> = HashMap::new();
        let run = |model: &mut crate::ComposerModel<widestring::Utf16String>,
                       text: &str,
                       ui: &mut HashMap<ComposerAction, ActionState>| {
            let (pos, end) = model.safe_selection();
            let update = model
                .replace_text_in_with_color_shortcuts(
                    utf16(text),
                    pos,
                    end,
                    &HashMap::new(),
                )
                .unwrap();
            if let MenuState::Update(u) = update.menu_state {
                *ui = u.action_states;
            }
        };
        let mut model = cm("|");
        for text in ["l", "i", "n", "e", "\n", "`", "`", "`", "c", "\n", "d", "\n", "\n", "x", "y"] {
            run(&mut model, text, &mut ui);
        }
        let html = tx(&model);
        assert_eq!(
            html,
            "<p>line</p><pre><code>c\nd</code></pre><p>xy|</p>",
            "unexpected html"
        );
        assert_ne!(
            ui.get(&ComposerAction::CodeBlock),
            Some(&ActionState::Reversed),
            "toolbar still shows code block after exiting it"
        );
        // Selecting the last line also must not leave the toolbar on code block.
        let (_, end) = model.safe_selection();
        let update = model.select(Location::from(end - 2), Location::from(end));
        if let MenuState::Update(u) = update.menu_state {
            ui = u.action_states;
        }
        assert_ne!(
            ui.get(&ComposerAction::CodeBlock),
            Some(&ActionState::Reversed),
            "toolbar shows code block when selecting the last line"
        );
    }

    #[test]
    fn typing_space_then_text_after_any_inline_format_continues_as_plain_text() {
        for (html, expected) in [
            ("<strong>abc|</strong>", "<strong>abc</strong> x|"),
            ("<em>abc|</em>", "<em>abc</em> x|"),
            ("<del>abc|</del>", "<del>abc</del> x|"),
            (
                "<a href=\"https://x.y\">abc|</a>",
                "<a href=\"https://x.y\">abc</a> x|",
            ),
            (
                "<font data-mx-color=\"#ff0000\">abc|</font>",
                "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">abc</span> x|",
            ),
        ] {
            let mut model = cm(html);
            type_text(&mut model, " x");
            assert_eq!(tx(&model), expected, "for {html}");
        }
    }

    #[test]
    fn exiting_an_empty_fence_code_block_then_typing_stays_outside() {
        let mut model = cm("|");
        type_text(&mut model, "```");
        model.enter();
        model.enter();
        type_text(&mut model, "after");
        let html = tx(&model);
        assert!(!html.contains("<pre><code>after"), "unexpected html: {html}");
        assert!(html.ends_with("<p>after|</p>"), "unexpected html: {html}");
    }

    #[test]
    fn exiting_a_fence_code_block_after_text_then_typing_stays_outside() {
        let mut model = cm("|");
        type_text(&mut model, "first ```abc");
        model.enter();
        model.enter();
        type_text(&mut model, "after");
        let html = tx(&model);
        assert_eq!(
            html,
            "<p>first&nbsp;</p><pre><code>abc</code></pre><p>after|</p>"
        );
    }

    #[test]
    fn typing_triple_backticks_after_text_splits_the_code_block() {
        let mut model = cm("|");
        type_text(&mut model, "first ```abc");
        let html = tx(&model);
        assert!(html.contains("first"), "{html}");
        assert!(html.ends_with("<pre><code>abc|</code></pre>"), "{html}");
        assert!(!html.contains("```"), "{html}");
    }

    #[test]
    fn typing_triple_backticks_wraps_the_rest_of_the_line() {
        let mut model = cm("first |abc other");
        type_text(&mut model, "```");
        let html = tx(&model);
        assert!(html.contains("<pre><code>|abc other</code></pre>"), "{html}");
    }

    #[test]
    fn shortcut_applies_after_other_text() {
        let mut model = cm("|");
        type_text(&mut model, "hello **abc**");
        assert_eq!(tx(&model), "hello <strong>abc|</strong>");
    }

    #[test]
    fn typing_markdown_link_applies_link() {
        let mut model = cm("|");
        type_text(&mut model, "see [my site](https://example.com)");
        assert_eq!(
            tx(&model),
            "see <a href=\"https://example.com\">my site|</a>"
        );
    }

    #[test]
    fn invalid_markdown_links_are_left_alone() {
        let mut model = cm("|");
        type_text(&mut model, "[](x) [a](b c) [a]()");
        assert_eq!(tx(&model), "[](x) [a](b c) [a]()|");
    }

    #[test]
    fn typing_space_after_formatted_text_resets_the_format() {
        for (shortcut, expected) in [
            ("**abc**", "<strong>abc</strong> x|"),
            ("_abc_", "<em>abc</em> x|"),
            ("<del>abc</del>", "<del>abc</del> x|"),
            ("`abc`", "<code>abc</code> x|"),
            (
                "[abc](https://e.com)",
                "<a href=\"https://e.com\">abc</a> x|",
            ),
        ] {
            let mut model = cm("|");
            type_text(&mut model, &format!("{shortcut} x"));
            assert_eq!(tx(&model), expected, "for {shortcut}");
        }
    }

    #[test]
    fn typing_space_in_the_middle_of_formatted_text_keeps_the_format() {
        let mut model = cm("<strong>ab|cd</strong>");
        type_text(&mut model, " ");
        assert_eq!(tx(&model), "<strong>ab |cd</strong>");
    }

    #[test]
    fn snake_case_is_not_italic() {
        let mut model = cm("|");
        type_text(&mut model, "my_var_name");
        assert_eq!(tx(&model), "my_var_name|");
    }

    #[test]
    fn spaces_inside_delimiters_are_not_formatted() {
        let mut model = cm("|");
        type_text(&mut model, "** abc **");
        assert_eq!(tx(&model), "** abc **|");
    }

    #[test]
    fn empty_delimiters_are_not_formatted() {
        let mut model = cm("|");
        type_text(&mut model, "****");
        assert_eq!(tx(&model), "****|");
    }

    #[test]
    fn disabled_shortcuts_are_not_applied_while_typing() {
        let config = super::HandoverConfig {
            bold: false,
            italic: false,
            inline_code: false,
            strike_through: false,
            code_block: false,
            link: false,
            text_color: true,
            list: false,
        };
        let mut model = cm("|");
        let text = "**a** _b_ `c` <del>d</del> [e](f) ```g";
        type_with(&mut model, text, &config);
        // `tx` escapes `<` and misplaces the cursor marker, so compare the plain text instead.
        assert_eq!(model.get_content_as_plain_text().to_string(), text);
        let html = tx(&model);
        for tag in ["<strong>", "<em>", "<code>", "<del>", "<a ", "<pre>"] {
            assert!(!html.contains(tag), "unexpected {tag} in {html}");
        }
    }

    #[test]
    fn only_the_disabled_shortcut_is_skipped() {
        let config = super::HandoverConfig {
            bold: false,
            ..Default::default()
        };
        let mut model = cm("|");
        type_with(&mut model, "**a** _b_", &config);
        assert_eq!(tx(&model), "**a** <em>b|</em>");
    }

    #[test]
    fn pasting_markdown_is_still_converted() {
        let mut model = cm("|");
        model
            .replace_text_in_with_color_shortcuts(
                utf16("**abc**"),
                0,
                0,
                &HashMap::new(),
            )
            .unwrap();
        assert_eq!(tx(&model), "<strong>abc|</strong>");
    }

    fn paste(text: &str) -> String {
        let mut model = cm("|");
        model
            .replace_text_in_with_shortcuts(
                utf16(text),
                0,
                0,
                &HashMap::new(),
                &super::HandoverConfig::default(),
            )
            .unwrap();
        tx(&model)
    }

    #[test]
    fn pasting_several_lines_keeps_their_text() {
        let html = paste("No.7\n\nline 1\nline 2\nline 3\n");
        for part in ["No.7", "line 1", "line 2", "line 3"] {
            assert!(html.contains(part), "missing {part} in {html}");
        }
    }

    #[test]
    fn pasting_a_fenced_code_block_keeps_its_text() {
        let html = paste("No.7\n\n```\nline 1\nline 2\nline 3\n```\n");
        for part in ["No.7", "line 1", "line 2", "line 3"] {
            assert!(html.contains(part), "missing {part} in {html}");
        }
    }

    #[test]
    fn pasting_a_link_in_the_middle_of_the_text_is_converted() {
        let html = paste("[link](https://matrix.org) in a quote");
        assert!(
            html.contains("<a href=\"https://matrix.org\">link</a> in a quote"),
            "{html}"
        );
    }

    #[test]
    fn pasting_a_link_after_a_quote_marker_is_converted() {
        let html = paste("> [link](https://matrix.org) in a quote");
        assert!(
            html.contains("<a href=\"https://matrix.org\">link</a> in a quote"),
            "{html}"
        );
    }

    #[test]
    fn pasting_several_shortcuts_converts_all_of_them() {
        let html = paste("**a** and `b` and [c](https://example.org) end");
        for tag in ["<strong>a</strong>", "<code>b</code>", "<a href=\"https://example.org\">c</a>"] {
            assert!(html.contains(tag), "missing {tag} in {html}");
        }
    }

    #[test]
    fn pasting_a_code_block_in_a_quote_keeps_the_structure() {
        let html = paste(
            "> quote\n>\n> ```\n> code block in a quote\n> second line\n> ```",
        );
        assert!(html.contains("<blockquote>"), "{html}");
        assert!(html.contains("<pre>"), "{html}");
        assert!(html.contains("code block in a quote"), "{html}");
        assert!(html.contains("second line"), "{html}");
        assert!(!html.contains("&gt;"), "{html}");
    }

    #[test]
    fn pasting_a_fenced_code_block_creates_a_code_block() {
        let html = paste("No.7\n\n```\nline 1\nline 2\n```");
        assert!(html.contains("<pre>"), "{html}");
        assert!(html.contains("line 1"), "{html}");
        assert!(!html.contains("```"), "{html}");
    }

    /// Pastes `text` (a line starting with "> ") and quotes it like the platforms do afterwards.
    fn paste_then_quote(text: &str) -> String {
        let mut model = cm("|");
        // Color names are not known by the core: the apps give them in a mapper loaded at runtime
        // (see `setColorMapper`). Here only the `{#RRGGBB}(text)` form is used, so no color is repeated.
        let colors = HashMap::new();
        model
            .replace_text_in_with_shortcuts(
                utf16(text),
                0,
                0,
                &colors,
                &super::HandoverConfig::default(),
            )
            .unwrap();
        model.delete_in(0, 2);
        let end = model.get_content_as_plain_text().len();
        model.select(end.into(), end.into());
        model.quote();
        model.get_content_as_message_html().to_string()
    }

    #[test]
    fn formats_pasted_inside_a_quote_are_applied() {
        let cases = [
            ("> **bold** text", "<strong>bold</strong>"),
            ("> _italic_ text", "<em>italic</em>"),
            ("> <del>strike</del> text", "<del>strike</del>"),
            ("> `code` text", "<code>code</code>"),
            (
                "> [link](https://matrix.org) text",
                "<a href=\"https://matrix.org\">link</a>",
            ),
            ("> {#EB4E3B}(colored text) more", "data-mx-color=\"#eb4e3b\""),
            ("> quoted {#0DBD8B}(colored text)", "data-mx-color=\"#0dbd8b\""),
        ];
        let mut failures = Vec::new();
        for (text, expected) in cases {
            let html = paste_then_quote(text);
            if !html.contains("<blockquote>") || !html.contains(expected) {
                failures.push(format!("{text:?} -> {html}"));
            }
        }
        assert!(failures.is_empty(), "{}", failures.join("\n"));
    }

    #[test]
    fn pasting_a_fenced_block_message_applies_color_shortcuts() {
        let mut model = cm("|");
        let mut mapper = HashMap::new();
        mapper.insert("tone".to_string(), "#EB4E3B".to_string());
        model
            .replace_text_in_with_shortcuts(
                utf16(
                    "No.1\n\n> quoted {tone}(named) {#0DBD8B}(hex)\n\n```\ncode\n```\n\nafter",
                ),
                0,
                0,
                &mapper,
                &super::HandoverConfig::default(),
            )
            .unwrap();
        let html = model.get_content_as_message_html().to_string();
        assert!(html.contains("data-mx-color=\"#eb4e3b\""), "{html}");
        assert!(html.contains("data-mx-color=\"#0dbd8b\""), "{html}");
        assert!(!html.contains("{tone}"), "{html}");
        assert!(html.contains("<pre"), "{html}");
    }

    #[test]
    fn typing_single_asterisks_applies_italic() {
        let mut model = cm("|");
        type_text(&mut model, "*abc*");
        assert_eq!(tx(&model), "<em>abc|</em>");
    }

    #[test]
    fn typing_single_asterisks_inside_a_word_applies_italic() {
        let mut model = cm("|");
        type_text(&mut model, "text*italic*");
        assert_eq!(tx(&model), "text<em>italic|</em>");
    }

    #[test]
    fn double_asterisks_stay_bold_not_italic() {
        let mut model = cm("|");
        type_text(&mut model, "**abc**");
        assert_eq!(tx(&model), "<strong>abc|</strong>");
    }

    #[test]
    fn spaced_asterisks_are_not_italic() {
        let mut model = cm("|");
        type_text(&mut model, "2 * 3 * 4");
        assert_eq!(tx(&model), "2 * 3 * 4|");
    }

    #[test]
    fn pasting_single_asterisks_applies_italic() {
        assert_eq!(paste("text*italic*text"), "text<em>italic</em>text|");
        assert_eq!(paste("*italic*"), "<em>italic|</em>");
        assert_eq!(
            paste("**bold** and *italic*"),
            "<strong>bold</strong> and <em>italic|</em>"
        );
    }

    #[test]
    fn typing_double_underscores_applies_bold() {
        let mut model = cm("|");
        type_text(&mut model, "__abc__");
        assert_eq!(tx(&model), "<strong>abc|</strong>");
    }

    #[test]
    fn dunder_names_inside_words_are_left_alone() {
        let mut model = cm("|");
        type_text(&mut model, "my__var__name");
        assert_eq!(tx(&model), "my__var__name|");
    }

    #[test]
    fn typing_triple_asterisks_applies_bold_and_italic() {
        let mut model = cm("|");
        type_text(&mut model, "***abc***");
        let html = tx(&model);
        assert!(html.contains("<strong>") && html.contains("<em>"), "{html}");
        assert!(html.contains("abc") && !html.contains('*'), "{html}");
    }

    #[test]
    fn pasting_triple_asterisks_applies_bold_and_italic() {
        let html = paste("x ***abc*** y");
        assert!(html.contains("<strong>") && html.contains("<em>"), "{html}");
        assert!(!html.contains('*'), "{html}");
    }

    #[test]
    fn typing_dash_and_space_starts_an_unordered_list() {
        for marker in ["- ", "* ", "+ "] {
            let mut model = cm("|");
            type_text(&mut model, &format!("{marker}item"));
            assert_eq!(tx(&model), "<ul><li>item|</li></ul>", "{marker}");
        }
    }

    #[test]
    fn typing_number_and_space_starts_an_ordered_list() {
        for marker in ["1. ", "12) "] {
            let mut model = cm("|");
            type_text(&mut model, &format!("{marker}item"));
            assert_eq!(tx(&model), "<ol><li>item|</li></ol>", "{marker}");
        }
    }

    #[test]
    fn a_marker_after_text_or_inside_a_list_is_not_a_new_list() {
        let mut model = cm("|");
        type_text(&mut model, "a - b");
        assert_eq!(tx(&model), "a - b|");
        let mut model = cm("|");
        type_text(&mut model, "- one");
        type_text(&mut model, "\n");
        type_text(&mut model, "- two");
        let html = tx(&model);
        assert!(html.contains("- two"), "{html}");
    }

    #[test]
    fn list_shortcut_can_be_disabled() {
        let config = super::HandoverConfig {
            list: false,
            ..Default::default()
        };
        let mut model = cm("|");
        type_with(&mut model, "- item", &config);
        assert_eq!(tx(&model), "- item|");
    }

    #[test]
    fn pasting_a_markdown_list_creates_a_list() {
        let html = paste("- one\n- two\n- three");
        assert!(html.contains("<ul>") && html.contains("<li>"), "{html}");
        assert!(!html.contains("- "), "{html}");
        let html = paste("1. one\n2. two");
        assert!(html.contains("<ol>"), "{html}");
    }

    #[test]
    fn pasting_a_list_with_formats_keeps_them() {
        let html = paste("- **bold** item\n- *italic* item\n- [link](https://matrix.org) item");
        assert!(html.contains("<strong>bold</strong>"), "{html}");
        assert!(html.contains("<em>italic</em>"), "{html}");
        assert!(html.contains("<a "), "{html}");
    }

    #[test]
    fn typing_double_tildes_applies_strike_through() {
        let mut model = cm("|");
        type_text(&mut model, "~~abc~~");
        assert_eq!(tx(&model), "<del>abc|</del>");
    }

    #[test]
    fn tildes_with_spaces_or_a_third_tilde_are_not_strike_through() {
        for text in ["~~ abc ~~", "~~~abc~~~", "~~~"] {
            let mut model = cm("|");
            type_text(&mut model, text);
            assert!(!tx(&model).contains("<del>"), "{text}");
        }
    }

    #[test]
    fn pasting_double_tildes_applies_strike_through() {
        // The cursor stays at the end of the pasted text.
        assert_eq!(paste("a ~~old~~ new"), "a <del>old</del> new|");
        assert_eq!(paste("~~old~~ new"), "<del>old</del> new|");
    }

    #[test]
    fn double_tildes_can_be_disabled_with_strike_through() {
        let config = super::HandoverConfig {
            strike_through: false,
            ..Default::default()
        };
        let mut model = cm("|");
        type_with(&mut model, "~~abc~~", &config);
        assert_eq!(tx(&model), "~~abc~~|");
    }

    #[test]
    fn pasting_a_link_keeps_the_formats_inside_its_text() {
        for (text, tag) in [
            ("[**bold link**](https://example.com)", "<strong>"),
            ("[*italic link*](https://example.com)", "<em>"),
            ("[_italic link_](https://example.com)", "<em>"),
            ("[~~old link~~](https://example.com)", "<del>"),
            ("[`code link`](https://example.com)", "<code>"),
        ] {
            let html = paste(text);
            assert!(html.contains("<a "), "{text}: {html}");
            assert!(html.contains(tag), "{text}: {html}");
            assert!(!html.contains(['*', '_', '~', '`']), "{text}: {html}");
            assert!(!html.contains("]("), "{text}: {html}");
        }
    }

    #[test]
    fn pasting_a_link_with_formatted_and_plain_text_inside() {
        let html = paste("Visit [the **bold** site](https://example.com) now");
        assert!(html.contains("<a "), "{html}");
        assert!(html.contains("<strong>bold</strong>"), "{html}");
        assert!(html.contains("Visit "), "{html}");
        assert!(html.contains(" now"), "{html}");
        assert!(!html.contains("**"), "{html}");
    }

    #[test]
    fn typing_a_link_with_bold_text_keeps_the_bold() {
        let mut model = cm("|");
        type_text(&mut model, "[**bold link**](https://example.com)");
        let html = tx(&model);
        assert!(html.contains("<a "), "{html}");
        assert!(html.contains("<strong>"), "{html}");
        assert!(!html.contains('*'), "{html}");
    }

    #[test]
    fn pasting_a_format_around_other_formats_applies_all_of_them() {
        for (text, outer, inner) in [
            ("*italic with **bold** inside*", "<em>", "<strong>"),
            ("**bold with *italic* inside**", "<strong>", "<em>"),
            ("~~strike with **bold** inside~~", "<del>", "<strong>"),
            ("_italic with **bold** inside_", "<em>", "<strong>"),
        ] {
            let html = paste(text);
            assert!(html.contains(outer), "{text}: {html}");
            assert!(html.contains(inner), "{text}: {html}");
            assert!(!html.contains(['*', '_', '~', '`']), "{text}: {html}");
        }
    }

    #[test]
    fn typing_a_format_around_other_formats_applies_all_of_them() {
        let mut model = cm("|");
        type_text(&mut model, "*italic with **bold** inside*");
        let html = tx(&model);
        assert!(html.contains("<em>") && html.contains("<strong>"), "{html}");
        assert!(!html.contains('*'), "{html}");
    }

    #[test]
    fn pasting_escaped_delimiters_keeps_them_as_text() {
        for (text, plain) in [
            ("\\*not italic\\*", "*not italic*"),
            ("\\*\\*not bold\\*\\*", "**not bold**"),
            ("\\`not code\\`", "`not code`"),
            ("\\[not](link)", "[not](link)"),
            ("\\_not italic\\_", "_not italic_"),
            ("\\~\\~not strike\\~\\~", "~~not strike~~"),
            ("a \\\\ b", "a \\ b"),
        ] {
            let mut model = cm("|");
            model
                .replace_text_in_with_shortcuts(
                    utf16(text),
                    0,
                    0,
                    &HashMap::new(),
                    &super::HandoverConfig::default(),
                )
                .unwrap();
            assert_eq!(model.get_content_as_plain_text().to_string(), plain, "{text}");
            let html = tx(&model);
            for tag in ["<em>", "<strong>", "<code>", "<del>", "<a "] {
                assert!(!html.contains(tag), "{text}: {html}");
            }
        }
    }

    #[test]
    fn pasting_escapes_next_to_real_formats() {
        let html = paste("\\*a\\* and *b* and **c**");
        assert!(html.contains("*a* and "), "{html}");
        assert!(html.contains("<em>b</em>"), "{html}");
        // The cursor stays at the end of the pasted text, inside the last format.
        assert!(html.contains("<strong>c|</strong>"), "{html}");
    }

    #[test]
    fn pasting_other_backslashes_keeps_them() {
        let mut model = cm("|");
        model
            .replace_text_in_with_shortcuts(
                utf16("C:\\Users\\me and \\n and a\\"),
                0,
                0,
                &HashMap::new(),
                &super::HandoverConfig::default(),
            )
            .unwrap();
        assert_eq!(
            model.get_content_as_plain_text().to_string(),
            "C:\\Users\\me and \\n and a\\"
        );
    }

    #[test]
    fn pasting_an_escaped_bracket_and_a_real_link() {
        let html = paste("\\[not](x) and [yes](https://matrix.org)");
        assert!(html.contains("[not](x) and "), "{html}");
        assert_eq!(html.matches("<a ").count(), 1, "{html}");
    }

    #[test]
    fn typing_escaped_delimiters_does_not_apply_formats() {
        let mut model = cm("|");
        type_text(&mut model, "\\*abc\\*");
        let html = tx(&model);
        assert!(!html.contains("<em>"), "{html}");
    }
}
