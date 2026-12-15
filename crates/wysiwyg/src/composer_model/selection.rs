// Copyright 2024 New Vector Ltd.
// Copyright 2022 The Matrix.org Foundation C.I.C.
//
// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

use std::collections::HashSet;

use crate::dom::nodes::ContainerNodeKind;
use crate::dom::range::DomLocationPosition;
use crate::{
    ComposerModel, ComposerUpdate, DomHandle, DomNode, InlineFormatType,
    Location, UnicodeString,
};

impl<S> ComposerModel<S>
where
    S: UnicodeString,
{
    /// Select the text at the supplied code unit positions.
    /// The cursor is at end.
    pub fn select(
        &mut self,
        start: Location,
        end: Location,
    ) -> ComposerUpdate<S> {
        if self.state.start == start && self.state.end == end {
            return ComposerUpdate::keep();
        }
        self.state.toggled_format_types.clear();
        self.state.start = start;
        self.state.end = end;

        self.create_update_update_selection()
    }

    /// Return the start and end of the selection, ensuring the first number
    /// returned is <= the second, and they are both between 0 and the number
    /// of code units in the string representation of the Dom.
    pub(crate) fn safe_selection(&self) -> (usize, usize) {
        self.safe_locations_from(self.state.start, self.state.end)
    }

    pub(crate) fn safe_locations_from(
        &self,
        start: Location,
        end: Location,
    ) -> (usize, usize) {
        let len = self.state.dom.text_len();

        let mut s: usize = start.into();
        let mut e: usize = end.into();
        s = s.clamp(0, len);
        e = e.clamp(0, len);
        if s > e {
            (e, s)
        } else {
            (s, e)
        }
    }

    /// Return a boolean to let us know if we have a selection
    pub fn has_selection(&self) -> bool {
        let (s, e) = self.safe_selection();
        s != e
    }

    /// Return a boolean to let us know if we have a cursor, ie a zero length selection
    pub fn has_cursor(&self) -> bool {
        let (s, e) = self.safe_selection();
        s == e
    }

    /// Distinct effective text colors in document order for the selection.
    pub fn selected_text_colors(&self) -> Vec<String> {
        let (start, end) = self.safe_selection();
        let range = self.state.dom.find_range(start, end);
        if start == end {
            let leaf = range
                .leaves()
                .find(|loc| {
                    loc.relative_position() != DomLocationPosition::After
                })
                .or_else(|| range.leaves().next());
            let handle = leaf.map(|loc| &loc.node_handle).or_else(|| {
                range
                    .deepest_container_node(None)
                    .map(|loc| &loc.node_handle)
            });
            return handle
                .and_then(|handle| self.effective_text_color(handle))
                .into_iter()
                .collect();
        }

        let mut seen = HashSet::new();
        range
            .leaves()
            .filter_map(|loc| self.effective_text_color(&loc.node_handle))
            .filter(|color| seen.insert(color.clone()))
            .collect()
    }

    fn effective_text_color(&self, handle: &DomHandle) -> Option<String> {
        handle.with_ancestors().iter().rev().find_map(|ancestor| {
            if let DomNode::Container(container) =
                self.state.dom.lookup_node(ancestor)
            {
                if let ContainerNodeKind::Formatting(
                    InlineFormatType::TextColor(color),
                ) = container.kind()
                {
                    return Some(color.clone());
                }
            }
            None
        })
    }
}

#[cfg(test)]
mod test {

    use super::*;
    use crate::tests::testutils_composer_model::cm;

    #[test]
    fn safe_selection_leaves_forward_selection_untouched() {
        let model = cm("out{ <b>bol}|d</b> spot");
        assert_eq!((3, 7), model.safe_selection());
    }

    #[test]
    fn safe_selection_reverses_backward_selection() {
        let model = cm("out|{ <b>bol}d</b> spot");
        assert_eq!((3, 7), model.safe_selection());
    }

    #[test]
    fn safe_selection_fixes_too_wide_selection() {
        let mut model = cm("out <b>bol</b> spot|");
        model.state.start = Location::from(0);
        model.state.end = Location::from(13);
        assert_eq!((0, 12), model.safe_selection());

        let mut model = cm("out <b>bol</b> {spot}|");
        model.state.end = Location::from(33);
        assert_eq!((8, 12), model.safe_selection());
    }

    #[test]
    fn selected_colors_are_distinct_effective_colors_in_document_order() {
        let model = cm("<font data-mx-color=\"#ff0000\">{a<font data-mx-color=\"#00ff00\">b</font>c</font>d<font data-mx-color=\"#0000ff\">e}|</font>");
        assert_eq!(
            model.selected_text_colors(),
            vec!["#ff0000", "#00ff00", "#0000ff"]
        );

        let model = cm("<font data-mx-color=\"#ff0000\"><font data-mx-color=\"#00ff00\">{text}|</font></font>");
        assert_eq!(model.selected_text_colors(), vec!["#00ff00"]);
        assert!(cm("{plain}|").selected_text_colors().is_empty());
    }

    #[test]
    fn selected_colors_follow_cursor_and_reversed_selection() {
        let mut model = cm("<font data-mx-color=\"#ff0000\">a</font><font data-mx-color=\"#0000ff\">b</font>c|");
        model.select(Location::from(1), Location::from(1));
        assert_eq!(model.selected_text_colors(), vec!["#ff0000"]);
        model.select(Location::from(2), Location::from(2));
        assert_eq!(model.selected_text_colors(), vec!["#0000ff"]);
        model.select(Location::from(3), Location::from(3));
        assert!(model.selected_text_colors().is_empty());
        model.select(Location::from(2), Location::from(0));
        assert_eq!(model.selected_text_colors(), vec!["#ff0000", "#0000ff"]);
    }

    #[test]
    fn selected_colors_change_when_color_is_applied_and_undone() {
        let mut model = cm("{hello}|");
        model.set_text_color("#FF0000").unwrap();
        assert_eq!(model.selected_text_colors(), vec!["#ff0000"]);
        model.set_text_color("#0000ff").unwrap();
        assert_eq!(model.selected_text_colors(), vec!["#0000ff"]);
        model.undo();
        assert_eq!(model.selected_text_colors(), vec!["#ff0000"]);
        model.undo();
        assert!(model.selected_text_colors().is_empty());
    }
}
