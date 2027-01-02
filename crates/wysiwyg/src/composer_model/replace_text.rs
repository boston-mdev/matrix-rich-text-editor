// Copyright 2024 New Vector Ltd.
// Copyright 2022 The Matrix.org Foundation C.I.C.
//
// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

use crate::dom::html_source::HtmlSource;
use crate::dom::nodes::dom_node::DomNodeKind;
use crate::dom::parser::markdown::markdown_html_parser::MarkdownHTMLParser;
use crate::dom::parser::parse;
use crate::dom::nodes::DomNode;
use crate::dom::unicode_string::UnicodeStrExt;
use crate::dom::{DomLocation, Range};
use crate::{
    ComposerModel, ComposerUpdate, DomHandle, HandoverConfig, Location,
    SuggestionPattern, UnicodeString,
};
use std::cmp::min;
use std::collections::HashMap;

/// Pasted texts longer than this are not scanned for markdown shortcuts.
const MAX_PASTED_SHORTCUT_LEN: usize = 4000;

fn translate_position(
    position: usize,
    removed_ranges: &[(usize, usize)],
) -> usize {
    position
        - removed_ranges
            .iter()
            .filter(|(_, end)| *end <= position)
            .map(|(start, end)| end - start)
            .sum::<usize>()
}

impl<S> ComposerModel<S>
where
    S: UnicodeString,
{
    fn clear_colors_on_spaces(&mut self, text: &str, start: usize) -> bool {
        let mut offset = 0;
        let mut spaces = Vec::new();
        for ch in text.chars() {
            let char_text = ch.to_string();
            let char_len = S::from(char_text.as_str()).len();
            if ch == ' ' {
                spaces.push((start + offset, start + offset + char_len));
            }
            offset += char_len;
        }
        spaces.into_iter().rev().fold(
            false,
            |cleared, (space_start, space_end)| {
                self.do_clear_text_color_in(space_start, space_end, false)
                    || cleared
            },
        )
    }

    /// Replaces text in the current selection with new_text.
    /// Treats its input as plain text, so any HTML code will show up in
    /// the document (i.e. it will be escaped).
    pub fn replace_text(&mut self, new_text: S) -> ComposerUpdate<S> {
        self.push_state_to_history();
        let text = new_text.to_string();
        let (start, _) = self.safe_selection();
        let update = self.do_replace_text(new_text);
        let color_cleared = self.clear_colors_on_spaces(&text, start);
        if color_cleared {
            self.create_update_replace_all()
        } else {
            update
        }
    }

    /// Replaces text in the an arbitrary start..end range with new_text.
    pub fn replace_text_in(
        &mut self,
        new_text: S,
        start: usize,
        end: usize,
    ) -> ComposerUpdate<S> {
        self.push_state_to_history();
        self.do_replace_text_in(new_text, start, end)
    }

    /// Replace user input and convert completed color shortcuts.
    /// All shortcuts are enabled, which is what pasting uses.
    pub fn replace_text_in_with_color_shortcuts(
        &mut self,
        new_text: S,
        start: usize,
        end: usize,
        color_mapper: &HashMap<String, String>,
    ) -> Result<ComposerUpdate<S>, crate::TextColorError> {
        self.replace_text_in_with_shortcuts(
            new_text,
            start,
            end,
            color_mapper,
            &HandoverConfig::default(),
        )
    }

    /// Replace user input and convert the completed typing shortcuts that are
    /// enabled in `config`.
    pub fn replace_text_in_with_shortcuts(
        &mut self,
        new_text: S,
        start: usize,
        end: usize,
        color_mapper: &HashMap<String, String>,
        config: &HandoverConfig,
    ) -> Result<ComposerUpdate<S>, crate::TextColorError> {
        let is_space = new_text.to_string() == " ";
        let has_new_line = new_text.to_string().contains('\n');
        let new_text_has_color_shortcut = new_text.to_string().contains("}(");
        // Pasted text with a fenced code block is read as markdown as a whole, line by line the
        // markers would end up in the wrong blocks.
        if has_new_line {
            if let Some(html) = Self::block_markdown_to_html(&new_text, config)
            {
                self.state.start = Location::from(start);
                self.state.end = Location::from(end);
                self.replace_html(html, HtmlSource::Matrix);
                // Markdown cannot express `{color}(text)`: it stays literal text in the html, so
                // the color shortcuts are applied afterwards, with the colors of the mapper.
                if config.text_color && new_text_has_color_shortcut {
                    let (_, cursor) = self.safe_selection();
                    self.replace_text_with_color_shortcuts_only(
                        S::default(),
                        cursor,
                        cursor,
                        color_mapper,
                    )?;
                }
                return Ok(self.create_update_replace_all_with_menu_state());
            }
        }
        let inserted_len = new_text.len();
        let update = if config.text_color {
            self.replace_text_with_color_shortcuts_only(
                new_text,
                start,
                end,
                color_mapper,
            )?
        } else {
            self.push_state_to_history();
            let text = new_text.to_string();
            let update = self.do_replace_text_in(new_text, start, end);
            if self.clear_colors_on_spaces(&text, start) {
                self.create_update_replace_all()
            } else {
                update
            }
        };
        // `**bold**`, `_italic_`, `<del>strike</del>`, `` `code` ``, links and ``` are applied as they are typed.
        // Pasted markdown is converted wherever it ends, not only right before the cursor.
        let pasted_converted = if (2..=MAX_PASTED_SHORTCUT_LEN)
            .contains(&inserted_len)
        {
            let (_, cursor) = self.safe_selection();
            self.apply_format_shortcuts_between(
                cursor.saturating_sub(inserted_len),
                cursor,
                config,
            )
        } else {
            false
        };
        if pasted_converted
            || self.apply_format_shortcuts(config)
            || (is_space && self.reset_formats_after_space())
        {
            Ok(self.create_update_replace_all_with_menu_state())
        } else if has_new_line {
            // A new line can leave or enter a block (e.g. exiting a code block or a quote). The
            // menu state is computed several times while the model changes, and the unchanged
            // check would then drop the update the UI needs, so always send the final one.
            Ok(self.create_update_replace_all_with_menu_state())
        } else {
            Ok(update)
        }
    }

    /// The html of `text` when it holds a fenced code block (alone or in a quote) that can be
    /// converted as markdown, `None` when it should be inserted as plain text.
    fn block_markdown_to_html(
        text: &S,
        config: &HandoverConfig,
    ) -> Option<S> {
        let source = text.to_string();
        let has_fence = config.code_block
            && source.lines().any(|line| {
                line.trim_start()
                    .trim_start_matches('>')
                    .trim_start()
                    .starts_with("```")
            });
        let has_list = config.list
            && source
                .lines()
                .filter(|line| {
                    super::format_shortcuts::is_markdown_list_line(
                        line.trim_start().trim_start_matches('>').trim_start(),
                    )
                })
                .count()
                > 0;
        // Quotes alone are applied line by line by the platforms; the markers only need to be read
        // together with a code block or a list, which they would otherwise split.
        if !has_fence && !has_list {
            return None;
        }
        let html = MarkdownHTMLParser::to_html(text).ok()?;
        parse::<S>(&html.to_string()).ok()?;
        Some(html)
    }

    fn replace_text_with_color_shortcuts_only(
        &mut self,
        new_text: S,
        start: usize,
        end: usize,
        color_mapper: &HashMap<String, String>,
    ) -> Result<ComposerUpdate<S>, crate::TextColorError> {
        if color_mapper.keys().any(|name| {
            name.is_empty() || name.contains(['{', '}', '\n', '\r'])
        }) {
            return Err(crate::TextColorError::InvalidColorName);
        }
        if color_mapper
            .values()
            .any(|color| !crate::format_type::valid_text_color(color))
        {
            return Err(crate::TextColorError::InvalidColor);
        }
        let mut normalized_colors = HashMap::with_capacity(color_mapper.len());
        for (name, color) in color_mapper {
            if normalized_colors
                .insert(name.to_lowercase(), color)
                .is_some()
            {
                return Err(crate::TextColorError::InvalidColorName);
            }
        }
        self.push_state_to_history();
        let text = new_text.to_string();
        let initial_update = self.do_replace_text_in(new_text, start, end);
        let color_cleared = self.clear_colors_on_spaces(&text, start);
        let (_, cursor) = self.safe_selection();
        let mut segments: Vec<(usize, String)> = Vec::new();
        let range = self.state.dom.find_range(0, self.state.dom.text_len());
        for leaf in range.leaves() {
            if let DomNode::Text(text) =
                self.state.dom.lookup_node(&leaf.node_handle)
            {
                let part = text.data().to_string();
                if let Some((pos, previous)) = segments.last_mut() {
                    if *pos + S::from(previous.as_str()).len() == leaf.position
                    {
                        previous.push_str(&part);
                        continue;
                    }
                }
                segments.push((leaf.position, part));
            }
        }
        let mut shortcuts = Vec::new();
        for (base, text) in &segments {
            for (open, _) in text.match_indices('{') {
                let rest = &text[open + 1..];
                let Some(close) = rest.find("}(") else {
                    continue;
                };
                let name = &rest[..close];
                let color = if crate::format_type::valid_text_color(name) {
                    name
                } else if let Some(color) =
                    normalized_colors.get(&name.to_lowercase())
                {
                    color.as_str()
                } else {
                    continue;
                };
                let body_start = open + 1 + close + 2;
                let mut depth = 1usize;
                let mut body_end = None;
                for (offset, ch) in text[body_start..].char_indices() {
                    match ch {
                        '(' => depth += 1,
                        ')' => {
                            depth -= 1;
                            if depth == 0 {
                                body_end = Some(body_start + offset);
                                break;
                            }
                        }
                        '\n' | '\r' => break,
                        _ => {}
                    }
                }
                let Some(body_end) = body_end else { continue };
                if body_start == body_end {
                    continue;
                }
                let position =
                    |byte: usize| *base + S::from(&text[..byte]).len();
                let (begin, content, finish, after) = (
                    position(open),
                    position(body_start),
                    position(body_end),
                    position(body_end + 1),
                );
                let range = self.state.dom.find_range(begin, after);
                let safe = range
                    .leaves()
                    .filter(|loc| loc.start_offset < loc.end_offset)
                    .all(|loc| {
                        matches!(
                            self.state.dom.lookup_node(&loc.node_handle),
                            DomNode::Text(_)
                        ) && !loc.node_handle.with_ancestors().iter().any(
                            |handle| {
                                matches!(
                                    self.state.dom.lookup_node(handle).kind(),
                                    DomNodeKind::Link
                                        | DomNodeKind::CodeBlock
                                        | DomNodeKind::Formatting(
                                            crate::InlineFormatType::InlineCode
                                        )
                                )
                            },
                        )
                    });
                if safe {
                    shortcuts.push((
                        begin,
                        content,
                        finish,
                        after,
                        color.to_ascii_lowercase(),
                    ));
                }
            }
        }
        shortcuts.sort_by_key(|shortcut| shortcut.0);
        if shortcuts.is_empty() {
            return Ok(if color_cleared {
                self.create_update_replace_all()
            } else {
                initial_update
            });
        }
        let mut removed_ranges = Vec::with_capacity(shortcuts.len() * 2);
        for (begin, content, finish, after, _) in &shortcuts {
            removed_ranges.push((*begin, *content));
            removed_ranges.push((*finish, *after));
        }
        removed_ranges.sort_by_key(|range| range.0);

        let mut color_runs = Vec::new();
        for (base, text) in &segments {
            let mut run: Option<(usize, usize, String)> = None;
            for (byte, ch) in text.char_indices() {
                let start = *base + S::from(&text[..byte]).len();
                let char_text = ch.to_string();
                let end = start + S::from(char_text.as_str()).len();
                if removed_ranges.iter().any(|(removed_start, removed_end)| {
                    *removed_start <= start && start < *removed_end
                }) {
                    continue;
                }

                let color = if ch == ' ' {
                    None
                } else {
                    shortcuts
                        .iter()
                        .filter(|(_, content, finish, _, _)| {
                            *content <= start && start < *finish
                        })
                        .min_by_key(|(_, content, finish, _, _)| {
                            finish - content
                        })
                        .map(|shortcut| shortcut.4.clone())
                };
                let mapped_start = translate_position(start, &removed_ranges);
                let mapped_end = translate_position(end, &removed_ranges);
                match (run.take(), color) {
                    (Some((run_start, run_end, run_color)), Some(color))
                        if run_end == mapped_start && run_color == color =>
                    {
                        run = Some((run_start, mapped_end, run_color));
                    }
                    (previous, color) => {
                        if let Some(previous) = previous {
                            color_runs.push(previous);
                        }
                        run = color
                            .map(|color| (mapped_start, mapped_end, color));
                    }
                }
            }
            if let Some(run) = run {
                color_runs.push(run);
            }
        }

        let adjust_cursor = |cursor: usize, start: usize, end: usize| {
            if cursor <= start {
                cursor
            } else {
                cursor - (cursor.min(end) - start)
            }
        };
        let mut cursor = cursor;
        for (start, end) in removed_ranges.iter().rev() {
            self.do_replace_text_in(S::default(), *start, *end);
            cursor = adjust_cursor(cursor, *start, *end);
        }
        for (start, end, color) in color_runs {
            let range = self.state.dom.find_range(start, end);
            let leaves = range.leaves().collect();
            self.extend_format_in_multiple_nodes(
                leaves,
                &crate::InlineFormatType::TextColor(color),
            );
        }
        self.state.start = Location::from(cursor);
        self.state.end = self.state.start;
        Ok(self.create_update_replace_all_with_menu_state())
    }

    pub fn replace_text_suggestion(
        &mut self,
        new_text: S,
        suggestion: SuggestionPattern,
        append_space: bool,
    ) -> ComposerUpdate<S> {
        self.push_state_to_history();
        let replace_suggestion_update =
            self.do_replace_text_in(new_text, suggestion.start, suggestion.end);
        if append_space {
            self.do_replace_text(" ".into())
        } else {
            replace_suggestion_update
        }
    }

    #[deprecated(since = "0.20.0")]
    pub fn add_line_break(&mut self) -> ComposerUpdate<S> {
        self.push_state_to_history();
        self.do_add_line_break()
    }

    fn do_add_line_break(&mut self) -> ComposerUpdate<S> {
        let (s, e) = self.safe_selection();

        if s == e {
            let range = self.state.dom.find_range(s, e);
            self.enter_with_zero_length_selection(range)
        } else {
            // Clear selection then enter.
            self.do_replace_text_in("".into(), s, e);
            self.do_add_line_break()
        }
    }

    fn enter_with_zero_length_selection(
        &mut self,
        range: Range,
    ) -> ComposerUpdate<S> {
        let position = range.start();
        let leaf_at_cursor: Option<&DomLocation> = range.leaves().find(|loc| {
            loc.position <= position && position <= loc.position + loc.length
        });

        match leaf_at_cursor {
            None => {
                // Selection doesn't contain any text like nodes. We can assume it's an empty Dom.
                self.state
                    .dom
                    .document_mut()
                    .append_child(DomNode::new_line_break());
                self.state.start += 1;
                self.state.end = self.state.start;
                self.create_update_replace_all()
            }
            Some(leaf) => {
                if leaf.length == 0 {
                    // Special case, there is an empty text node at the cursor position
                    self.enter_with_zero_length_selection_and_empty_text_nodes(
                        range,
                    );
                    self.create_update_replace_all()
                } else {
                    let handle = &leaf.node_handle;
                    self.do_enter_in_text(handle, leaf.start_offset)
                }
            }
        }
    }

    pub(crate) fn find_closest_ancestor_of_kind(
        &self,
        handle: &DomHandle,
        kind: DomNodeKind,
    ) -> Option<DomHandle> {
        self.do_find_closest_ancestor_of_kind(handle, kind, false)
    }

    #[allow(dead_code)]
    pub(crate) fn find_closest_ancestor_of_kind_or_self(
        &self,
        handle: &DomHandle,
        kind: DomNodeKind,
    ) -> Option<DomHandle> {
        self.do_find_closest_ancestor_of_kind(handle, kind, true)
    }

    fn do_find_closest_ancestor_of_kind(
        &self,
        handle: &DomHandle,
        kind: DomNodeKind,
        check_self: bool,
    ) -> Option<DomHandle> {
        let mut cur = if check_self {
            handle.clone()
        } else if handle.has_parent() {
            handle.parent_handle()
        } else {
            return None;
        };
        loop {
            let node = self.state.dom.lookup_node(&cur);
            if node.kind() == kind {
                return Some(cur.clone());
            }
            if cur.has_parent() {
                cur = cur.parent_handle();
            } else {
                break;
            }
        }
        None
    }

    fn enter_with_zero_length_selection_and_empty_text_nodes(
        &mut self,
        range: Range,
    ) {
        let leaves = range.leaves();
        let empty_text_leaves: Vec<&DomLocation> = leaves
            .into_iter()
            .filter(|l| {
                if let DomNode::Text(t) =
                    self.state.dom.lookup_node(&l.node_handle)
                {
                    t.data().is_empty()
                } else {
                    false
                }
            })
            .collect();
        for (i, leaf) in empty_text_leaves.iter().enumerate().rev() {
            if i == 0 {
                self.state.dom.replace(
                    &leaf.node_handle,
                    vec![DomNode::new_line_break()],
                );
            } else {
                self.state.dom.remove(&leaf.node_handle);
            }
        }
        self.state.start += 1;
        self.state.end = self.state.start;
    }

    pub(crate) fn do_replace_text(&mut self, new_text: S) -> ComposerUpdate<S> {
        let (s, e) = self.safe_selection();
        self.do_replace_text_in(new_text, s, e)
    }

    /// Internal: replace some text without modifying the undo/redo state.
    pub(crate) fn do_replace_text_in(
        &mut self,
        new_text: S,
        start: usize,
        end: usize,
    ) -> ComposerUpdate<S> {
        let text_string = new_text.to_string();
        // If passed start, end don't match the model's state, we can't fix them
        let (s, e) = self.safe_selection();
        let needs_to_recalculate_selection = s == start && e == end;
        // If the inserted text contains newlines, slice it and
        // insert each slice while simulating calls to the
        // enter function in betweeen.
        if text_string.contains('\n') {
            let mut slices = text_string.split('\n').peekable();
            while let Some(slice) = slices.next() {
                let (s, e) = self.safe_selection();
                if !slice.is_empty() && slice != "\u{A0}" {
                    self.do_replace_text_in(S::from(slice), s, e);
                }
                if slices.peek().is_some() {
                    self.do_enter();
                }
            }
        } else {
            let len = new_text.len();
            self.state.dom.replace_text_in(new_text, start, end);
            self.apply_pending_formats(start, start + len);
            let start = if needs_to_recalculate_selection {
                let (new_start, _) = self.safe_selection();
                min(start, new_start)
            } else {
                start
            };
            self.state.start =
                Location::from(min(start + len, self.state.dom.text_len()));
            self.state.end = self.state.start;
        }

        // TODO: for now, we replace every time, to check ourselves, but
        // at least some of the time we should not
        self.create_update_replace_all()
    }
}

#[cfg(test)]
mod test {
    use std::collections::HashMap;

    use widestring::Utf16String;

    use crate::action_state::ActionState;
    use crate::link_action::LinkActionUpdate;
    use crate::menu_state::MenuStateUpdate;
    use crate::tests::testutils_composer_model::cm;
    use crate::tests::testutils_conversion::utf16;
    use crate::{
        ComposerAction, ComposerUpdate, LinkAction, Location, MenuAction,
        MenuState,
    };
    use strum::IntoEnumIterator;

    fn colors() -> HashMap<String, String> {
        HashMap::from([
            ("red".into(), "#eb4e3b".into()),
            ("blue".into(), "#238cf5".into()),
        ])
    }

    #[test]
    fn typing_and_pasting_color_shortcuts() {
        let mut model = cm("|");
        model.replace_text(utf16("😀 {red}(hello"));
        let (pos, _) = model.safe_selection();
        model
            .replace_text_in_with_color_shortcuts(
                utf16(")"),
                pos,
                pos,
                &colors(),
            )
            .unwrap();
        assert_eq!(model.get_content_as_message_html().to_string(), "😀 <span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">hello</span>");
        model.undo();
        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "😀 {red}(hello"
        );

        let mut model = cm("|");
        let update = model
            .replace_text_in_with_color_shortcuts(
                utf16("{#0DBD8B}(x) {blue}(a(b)c)"),
                0,
                0,
                &colors(),
            )
            .unwrap();
        assert!(matches!(
            update.menu_state,
            MenuState::Update(MenuStateUpdate { ref action_states })
                if action_states.get(&ComposerAction::Undo) == Some(&ActionState::Enabled)
        ));
        assert_eq!(model.get_content_as_message_html().to_string(), "<span data-mx-color=\"#0dbd8b\" style=\"color: #0dbd8b;\">x</span> <span data-mx-color=\"#238cf5\" style=\"color: #238cf5;\">a(b)c</span>");
        model.undo();
        assert_eq!(model.get_content_as_message_html().to_string(), "");
    }

    #[test]
    fn nested_color_shortcuts_are_flattened() {
        let mut model = cm("|");
        let color_map = HashMap::from([
            ("red".to_owned(), "#eb4e3b".to_owned()),
            ("green".to_owned(), "#00ff00".to_owned()),
            ("yellow".to_owned(), "#ffff00".to_owned()),
            ("blue".to_owned(), "#238cf5".to_owned()),
        ]);
        model
            .replace_text_in_with_color_shortcuts(
                utf16("{red}({green}({yellow}(123)a)b)c"),
                0,
                0,
                &color_map,
            )
            .unwrap();

        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "<span data-mx-color=\"#ffff00\" style=\"color: #ffff00;\">123</span><span data-mx-color=\"#00ff00\" style=\"color: #00ff00;\">a</span><span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">b</span>c"
        );

        let mut model = cm("|");
        model
            .replace_text_in_with_color_shortcuts(
                utf16("{#eb4e3b}(fdf)jd{#238cf5}(sl{#64c564}(k)){#64c564}(fd)"),
                0,
                0,
                &color_map,
            )
            .unwrap();
        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">fdf</span>jd<span data-mx-color=\"#238cf5\" style=\"color: #238cf5;\">sl</span><span data-mx-color=\"#64c564\" style=\"color: #64c564;\">kfd</span>"
        );
    }

    #[test]
    fn color_shortcuts_complete_with_any_inserted_character() {
        let cases = [
            ("{red}()", 6, 6, "h", "#eb4e3b", "h", 1),
            ("{rd}(hey)", 2, 2, "e", "#eb4e3b", "hey", 0),
            ("{#12G456}(hex)", 4, 5, "3", "#123456", "hex", 0),
        ];
        for (initial, start, end, input, color, body, cursor) in cases {
            let mut model = cm("|");
            model.set_content_from_html(&utf16(initial)).unwrap();
            model
                .replace_text_in_with_color_shortcuts(
                    utf16(input),
                    start,
                    end,
                    &colors(),
                )
                .unwrap();
            assert_eq!(model.get_content_as_message_html().to_string(), format!("<span data-mx-color=\"{color}\" style=\"color: {color};\">{body}</span>"));
            assert_eq!(model.safe_selection(), (cursor, cursor));
            model.undo();
            assert_eq!(model.get_content_as_plain_text().to_string(), initial);
        }
    }

    #[test]
    fn typing_after_color_shortcut_conversion_keeps_color() {
        let mut model = cm("|");
        model.set_content_from_html(&utf16("{red}()")).unwrap();
        model
            .replace_text_in_with_color_shortcuts(utf16("h"), 6, 6, &colors())
            .unwrap();
        model
            .replace_text_in_with_color_shortcuts(utf16("i"), 1, 1, &colors())
            .unwrap();
        assert_eq!(model.get_content_as_message_html().to_string(), "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">hi</span>");
    }

    #[test]
    fn typing_space_clears_text_color_for_following_text() {
        let mut model = cm("<span data-mx-color=\"#eb4e3b\">abc|</span>");
        model.replace_text(utf16(" "));
        model.replace_text(utf16("xyz"));

        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">abc</span> xyz"
        );

        let mut model = cm("<span data-mx-color=\"#eb4e3b\">ab|cd</span>");
        model.replace_text(utf16(" "));
        model.replace_text(utf16("xyz"));
        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">ab</span> xyz<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">cd</span>"
        );

        let mut model = cm("<span data-mx-color=\"#eb4e3b\">abc|</span>");
        let (start, end) = model.safe_selection();
        model
            .replace_text_in_with_color_shortcuts(
                utf16(" "),
                start,
                end,
                &colors(),
            )
            .unwrap();
        let (start, end) = model.safe_selection();
        model
            .replace_text_in_with_color_shortcuts(
                utf16("xyz"),
                start,
                end,
                &colors(),
            )
            .unwrap();
        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">abc</span> xyz"
        );
    }

    #[test]
    fn shortcut_spaces_are_uncolored_without_splitting_the_shortcut() {
        let mut model = cm("|");
        model
            .replace_text_in_with_color_shortcuts(
                utf16("{red}(abc xyz)"),
                0,
                0,
                &colors(),
            )
            .unwrap();

        assert_eq!(
            model.get_content_as_message_html().to_string(),
            "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">abc</span> <span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">xyz</span>"
        );
    }

    #[test]
    fn newline_with_shortcut_detection_preserves_enter_behavior() {
        for html in ["", "hello", "<ol><li>one</li></ol>"] {
            let mut expected = cm("|");
            let mut actual = cm("|");
            for model in [&mut expected, &mut actual] {
                model.set_content_from_html(&utf16(html)).unwrap();
                let pos = model.state.dom.text_len();
                model.select(Location::from(pos), Location::from(pos));
            }
            expected.enter();
            let pos = actual.state.dom.text_len();
            actual
                .replace_text_in_with_color_shortcuts(
                    utf16("\n"),
                    pos,
                    pos,
                    &colors(),
                )
                .unwrap();
            assert_eq!(
                actual.get_content_as_message_html(),
                expected.get_content_as_message_html()
            );
            assert_eq!(actual.safe_selection(), expected.safe_selection());
        }
    }

    #[test]
    fn newline_converts_existing_color_shortcut() {
        let mut model = cm("|");
        model.set_content_from_html(&utf16("{red}(hi)")).unwrap();
        let pos = model.state.dom.text_len();
        model.select(Location::from(pos), Location::from(pos));
        model
            .replace_text_in_with_color_shortcuts(
                utf16("\n"),
                pos,
                pos,
                &colors(),
            )
            .unwrap();
        assert!(model
            .get_content_as_message_html()
            .to_string()
            .contains("<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">hi</span>"));
    }

    #[test]
    fn color_shortcut_conversion_preserves_cursor_outside_shortcut() {
        for (initial, pos, expected, cursor) in [
            ("X {red}(hi)", 0, "!X <span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">hi</span>", 1),
            ("{red}(hi) X", 11, "<span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">hi</span> X!", 5),
        ] {
            let mut model = cm("|");
            model.set_content_from_html(&utf16(initial)).unwrap();
            model
                .replace_text_in_with_color_shortcuts(
                    utf16("!"),
                    pos,
                    pos,
                    &colors(),
                )
                .unwrap();
            assert_eq!(model.get_content_as_message_html().to_string(), expected);
            assert_eq!(model.safe_selection(), (cursor, cursor));
        }
    }

    #[test]
    fn color_shortcuts_preserve_cursor_between_multiple_unicode_segments() {
        let mut model = cm("|");
        model
            .set_content_from_html(&utf16("😀 {red}(one) {blue}(two)"))
            .unwrap();
        let pos = utf16("😀 {red}(one) ").len();
        model
            .replace_text_in_with_color_shortcuts(
                utf16("!"),
                pos,
                pos,
                &colors(),
            )
            .unwrap();
        assert_eq!(model.get_content_as_message_html().to_string(), "😀 <span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">one</span> !<span data-mx-color=\"#238cf5\" style=\"color: #238cf5;\">two</span>");
        let cursor = utf16("😀 one !").len();
        assert_eq!(model.safe_selection(), (cursor, cursor));
    }

    #[test]
    fn incomplete_or_invalid_color_shortcuts_remain_text() {
        for initial in ["{red}()", "{unknown}(x)", "{#12345g}(x)"] {
            let mut model = cm("|");
            model.set_content_from_html(&utf16(initial)).unwrap();
            let pos = model.state.dom.text_len();
            model
                .replace_text_in_with_color_shortcuts(
                    utf16("!"),
                    pos,
                    pos,
                    &colors(),
                )
                .unwrap();
            assert_eq!(
                model.get_content_as_message_html().to_string(),
                format!("{initial}!")
            );
        }
    }

    #[test]
    fn existing_shortcuts_in_links_and_code_are_not_converted() {
        for html in [
            "<a href=\"https://example.org\">{red}(text)</a> x",
            "<code>{red}(text)</code> x",
            "<pre><code>{red}(text)</code></pre><p>x</p>",
        ] {
            let mut model = cm("|");
            model.set_content_from_html(&utf16(html)).unwrap();
            let pos = model.state.dom.text_len();
            model
                .replace_text_in_with_color_shortcuts(
                    utf16("!"),
                    pos,
                    pos,
                    &colors(),
                )
                .unwrap();
            assert!(model
                .get_content_as_plain_text()
                .to_string()
                .contains("{red}(text)"));
            assert!(!model
                .get_content_as_message_html()
                .to_string()
                .contains("data-mx-color"));
        }
    }

    #[test]
    fn shortcuts_preserve_unsupported_context_and_invalid_input() {
        for html in [
            "<a href=\"https://example.org\">{red}(text</a>",
            "<code>{red}(text</code>",
            "<pre><code>{red}(text</code></pre>",
            "{unknown}(text",
        ] {
            let mut model = cm("|");
            model.set_content_from_html(&utf16(html)).unwrap();
            let pos = model.state.dom.text_len();
            model.select(Location::from(pos), Location::from(pos));
            model
                .replace_text_in_with_color_shortcuts(
                    utf16(")"),
                    pos,
                    pos,
                    &colors(),
                )
                .unwrap();
            assert!(model
                .get_content_as_plain_text()
                .to_string()
                .contains("(text)"));
            assert!(!model
                .get_content_as_message_html()
                .to_string()
                .contains("data-mx-color"));
        }
    }

    #[test]
    fn shortcut_names_and_preserving_other_formats() {
        for (name, color) in [("custom", "#aabbcc"), ("red", "#eb4e3b")] {
            let mut model = cm("|");
            let input = format!("{{{name}}}(ok)");
            let map = HashMap::from([(name.to_owned(), color.to_owned())]);
            model
                .replace_text_in_with_color_shortcuts(utf16(&input), 0, 0, &map)
                .unwrap();
            assert_eq!(model.get_content_as_message_html().to_string(), format!("<span data-mx-color=\"{color}\" style=\"color: {color};\">ok</span>"));
        }

        let mut model = cm("|");
        model
            .set_content_from_html(&utf16("{red}(<strong>bold</strong>"))
            .unwrap();
        let pos = model.state.dom.text_len();
        model.select(Location::from(pos), Location::from(pos));
        model
            .replace_text_in_with_color_shortcuts(
                utf16(")"),
                pos,
                pos,
                &colors(),
            )
            .unwrap();
        assert_eq!(model.get_content_as_message_html().to_string(), "<strong><span data-mx-color=\"#eb4e3b\" style=\"color: #eb4e3b;\">bold</span></strong>");
        model.state.dom.assert_invariants();
    }

    #[test]
    fn named_shortcuts_ignore_case_and_allow_spaces() {
        let map = HashMap::from([
            ("Xanh dương".to_owned(), "#238cf5".to_owned()),
            ("XANH NGỌC".to_owned(), "#0dbd8b".to_owned()),
        ]);
        let mut model = cm("|");
        model
            .replace_text_in_with_color_shortcuts(
                utf16("{xANH DƯƠNG}(biển) {xanh ngọc}(lá) {xanh duong}(plain) {#AABBCC}(hex)"),
                0,
                0,
                &map,
            )
            .unwrap();
        assert_eq!(model.get_content_as_message_html().to_string(), "<span data-mx-color=\"#238cf5\" style=\"color: #238cf5;\">biển</span> <span data-mx-color=\"#0dbd8b\" style=\"color: #0dbd8b;\">lá</span> {xanh duong}(plain) <span data-mx-color=\"#aabbcc\" style=\"color: #aabbcc;\">hex</span>");

        let mut model = cm("|");
        for ch in "{xANH DƯƠNG}(biển)".chars() {
            let pos = model.safe_selection().1;
            model
                .replace_text_in_with_color_shortcuts(
                    utf16(&ch.to_string()),
                    pos,
                    pos,
                    &map,
                )
                .unwrap();
        }
        assert_eq!(model.get_content_as_message_html().to_string(), "<span data-mx-color=\"#238cf5\" style=\"color: #238cf5;\">biển</span>");
    }

    #[test]
    fn shortcut_mapper_is_validated_before_editing() {
        let mut model = cm("|");
        let map = HashMap::from([("bad".to_owned(), "red".to_owned())]);
        assert!(matches!(
            model.replace_text_in_with_color_shortcuts(
                utf16("text"),
                0,
                0,
                &map
            ),
            Err(crate::TextColorError::InvalidColor)
        ));
        assert_eq!(model.get_content_as_message_html().to_string(), "");
        let map = HashMap::from([("}".to_owned(), "#ffffff".to_owned())]);
        assert!(matches!(
            model.replace_text_in_with_color_shortcuts(
                utf16("text"),
                0,
                0,
                &map
            ),
            Err(crate::TextColorError::InvalidColorName)
        ));
        let map = HashMap::from([
            ("Xanh dương".to_owned(), "#ffffff".to_owned()),
            ("XANH DƯƠNG".to_owned(), "#000000".to_owned()),
        ]);
        assert!(matches!(
            model.replace_text_in_with_color_shortcuts(
                utf16("text"),
                0,
                0,
                &map
            ),
            Err(crate::TextColorError::InvalidColorName)
        ));
        assert_eq!(model.get_content_as_message_html().to_string(), "");
    }

    #[test]
    fn named_shortcuts_require_a_matching_map_entry() {
        let mut model = cm("|");
        model
            .replace_text_in_with_color_shortcuts(
                utf16("{red}(text) {#AABBCC}(hex)"),
                0,
                0,
                &HashMap::new(),
            )
            .unwrap();
        assert_eq!(model.get_content_as_message_html().to_string(), "{red}(text) <span data-mx-color=\"#aabbcc\" style=\"color: #aabbcc;\">hex</span>");
    }

    #[test]
    fn composer_update_contains_escaped_html() {
        let mut model = cm("|");
        let update = model.replace_text(Utf16String::from_str("<"));
        assert_eq!(
            update,
            ComposerUpdate::replace_all(
                utf16("&lt;"),
                Location::from(1),
                Location::from(1),
                MenuState::Update(MenuStateUpdate {
                    action_states: indent_unindent_redo_disabled()
                }),
                MenuAction::None,
                LinkActionUpdate::Update(LinkAction::CreateWithText),
            ),
        );
    }

    fn indent_unindent_redo_disabled() -> HashMap<ComposerAction, ActionState> {
        let actions = ComposerAction::iter().map(|action| {
            if matches!(
                action,
                ComposerAction::Redo
                    | ComposerAction::Indent
                    | ComposerAction::Unindent
            ) {
                (action, ActionState::Disabled)
            } else {
                (action, ActionState::Enabled)
            }
        });
        HashMap::from_iter(actions)
    }
}
