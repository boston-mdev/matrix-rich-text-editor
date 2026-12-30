// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

//! Typing shortcuts that turn `[text](url)`, `**bold**`, `_italic_`, `<del>strike</del>` and `` `code` `` into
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

struct FormatShortcut {
    open: &'static str,
    close: &'static str,
    format: InlineFormatType,
    /// Underscores are only delimiters at word edges, so snake_case_names are left alone.
    word_edges_only: bool,
}

fn shortcuts() -> [FormatShortcut; 4] {
    [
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
        FormatShortcut {
            open: "<del>",
            close: "</del>",
            format: InlineFormatType::StrikeThrough,
            word_edges_only: false,
        },
        FormatShortcut {
            open: "_",
            close: "_",
            format: InlineFormatType::Italic,
            word_edges_only: true,
        },
    ]
}

struct MarkdownLink<'a> {
    open_byte: usize,
    content_byte: usize,
    content_end_byte: usize,
    url: &'a str,
}

/// Parses `[content](url` (the closing parenthesis already removed) at the end of `text`.
fn parse_link(text: &str) -> Option<MarkdownLink<'_>> {
    let url_open = text.rfind("](")?;
    let url = &text[url_open + 2..];
    if url.is_empty() || url.contains(|c: char| c.is_whitespace() || "()[]".contains(c)) {
        return None;
    }
    let open_byte = text[..url_open].rfind('[')?;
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
            before_cursor.strip_suffix(')').filter(|_| config.link)
        {
            if let Some(link) = parse_link(without_close) {
                let open_start = position(link.open_byte);
                let content_start = position(link.content_byte);
                let content_end = position(link.content_end_byte);
                if self.is_plain_text_range(open_start, cursor) {
                    let url = link.url.to_owned();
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

        for shortcut in shortcuts() {
            if !config.enables(&shortcut.format) {
                continue;
            }
            let before_cursor = &text[..cursor_byte];
            let Some(without_close) = before_cursor.strip_suffix(shortcut.close)
            else {
                continue;
            };
            let Some(open_byte) = without_close.rfind(shortcut.open) else {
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
        };
        let mut model = cm("|");
        let text = "**a** _b_ `c` <del>d</del> [e](f) ```g";
        type_with(&mut model, text, &config);
        assert_eq!(tx(&model), format!("{text}|"));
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
}
