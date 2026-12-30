// Copyright 2024 New Vector Ltd.
// Copyright 2022 The Matrix.org Foundation C.I.C.
//
// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

use std::collections::{HashMap, HashSet};

use crate::composer_model::menu_state::MenuStateComputeType;
use crate::dom::action_list::DomActionList;
use crate::dom::nodes::dom_node::DomNodeKind;
use crate::dom::nodes::{ContainerNodeKind, DomNode};
use crate::dom::range::DomLocationPosition;
use crate::dom::unicode_string::UnicodeStrExt;
use crate::dom::{Dom, DomHandle, DomLocation, Range};
use crate::{
    ComposerModel, ComposerUpdate, InlineFormatType, MenuAction, UnicodeString,
};

#[derive(Eq, PartialEq, Debug)]
enum FormatSelectionType {
    Extend,
    Remove,
}

/// Errors returned when applying a text color.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TextColorError {
    InvalidColor,
    InvalidColorName,
    EmptySelection,
    UnsupportedSelection,
}

impl std::fmt::Display for TextColorError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::InvalidColor => "color must be a #RRGGBB hex value",
            Self::InvalidColorName => "color names must be nonempty, contain no braces or line breaks, and be unique ignoring case",
            Self::EmptySelection => "text color requires a non-empty selection",
            Self::UnsupportedSelection => {
                "text color cannot be applied to this selection"
            }
        })
    }
}

impl std::error::Error for TextColorError {}

impl<S> ComposerModel<S>
where
    S: UnicodeString,
{
    pub fn bold(&mut self) -> ComposerUpdate<S> {
        self.push_state_to_history();
        self.format_or_unformat(InlineFormatType::Bold)
    }

    pub fn italic(&mut self) -> ComposerUpdate<S> {
        self.push_state_to_history();
        self.format_or_unformat(InlineFormatType::Italic)
    }

    pub fn strike_through(&mut self) -> ComposerUpdate<S> {
        self.push_state_to_history();
        self.format_or_unformat(InlineFormatType::StrikeThrough)
    }

    pub fn underline(&mut self) -> ComposerUpdate<S> {
        self.push_state_to_history();
        self.format_or_unformat(InlineFormatType::Underline)
    }

    /// Apply a #RRGGBB color to selected text, excluding links and code blocks.
    pub fn set_text_color(
        &mut self,
        color: &str,
    ) -> Result<ComposerUpdate<S>, TextColorError> {
        if !crate::format_type::valid_text_color(color) {
            return Err(TextColorError::InvalidColor);
        }
        let (start, end) = self.safe_selection();
        if start == end {
            return Err(TextColorError::EmptySelection);
        }

        let range = self.state.dom.find_range(start, end);
        if range.locations.iter().any(|location| {
            location.relative_position() == DomLocationPosition::Inside
                && matches!(
                    location.kind,
                    DomNodeKind::Formatting(InlineFormatType::InlineCode)
                )
        }) {
            return Err(TextColorError::UnsupportedSelection);
        }
        let locations: Vec<_> = range
            .leaves()
            .filter(|location| self.can_apply_text_color_to(location))
            .collect();
        if locations.is_empty() {
            return Err(TextColorError::UnsupportedSelection);
        }
        self.push_state_to_history();
        self.extend_format_in_multiple_nodes(
            locations,
            &InlineFormatType::TextColor(color.to_ascii_lowercase()),
        );
        Ok(self.create_update_replace_all())
    }

    /// Remove text colors from a non-empty selection where the DOM can be
    /// preserved without introducing mixed block and inline siblings.
    pub fn clear_text_color(
        &mut self,
    ) -> Result<ComposerUpdate<S>, TextColorError> {
        let (start, end) = self.safe_selection();
        if start == end {
            return Err(TextColorError::EmptySelection);
        }
        if self.selected_text_colors().is_empty() {
            return Ok(ComposerUpdate::keep());
        }

        if !self.do_clear_text_color_in(start, end, true) {
            return Ok(ComposerUpdate::keep());
        }
        Ok(self.create_update_replace_all())
    }

    pub(crate) fn do_clear_text_color_in(
        &mut self,
        start: usize,
        end: usize,
        push_to_history: bool,
    ) -> bool {
        if start == end {
            return false;
        }
        let range = self.state.dom.find_range(start, end);
        let selected_leaves: Vec<_> = range.leaves().collect();
        let has_color = selected_leaves.iter().any(|location| {
            location.node_handle.with_ancestors().iter().any(|handle| {
                matches!(
                    self.state.dom.lookup_node(handle).kind(),
                    DomNodeKind::Formatting(InlineFormatType::TextColor(_))
                )
            })
        });
        if !has_color {
            return false;
        }
        let leaves: HashMap<_, _> = selected_leaves
            .into_iter()
            .map(|location| (location.node_handle.clone(), location))
            .collect();
        let ancestors: HashSet<_> =
            leaves.keys().flat_map(DomHandle::with_ancestors).collect();
        let (children, changed) = Self::clear_colors_in_children(
            self.state.dom.children(),
            &leaves,
            &ancestors,
            None,
        );
        if !changed {
            return false;
        }
        if push_to_history {
            self.push_state_to_history();
        }
        self.state.dom = Dom::new(children);
        true
    }

    fn clear_colors_in_node(
        node: &DomNode<S>,
        leaves: &HashMap<DomHandle, &DomLocation>,
        ancestors: &HashSet<DomHandle>,
        inherited: Option<&InlineFormatType>,
    ) -> (Vec<DomNode<S>>, bool) {
        if !ancestors.contains(&node.handle()) {
            return (vec![Self::preserve_text_color(node, inherited)], false);
        }

        match node {
            DomNode::Container(container) => {
                let color = match container.kind() {
                    ContainerNodeKind::Formatting(
                        format @ InlineFormatType::TextColor(_),
                    ) => Some(format),
                    _ => inherited,
                };
                let (children, changed) = Self::clear_colors_in_children(
                    container.children(),
                    leaves,
                    ancestors,
                    color,
                );
                if !changed {
                    return (
                        vec![Self::preserve_text_color(node, inherited)],
                        false,
                    );
                }
                if matches!(
                    container.kind(),
                    ContainerNodeKind::Formatting(InlineFormatType::TextColor(
                        _
                    ))
                ) {
                    (children, true)
                } else {
                    (
                        vec![DomNode::Container(
                            container.clone_with_new_children(children),
                        )],
                        true,
                    )
                }
            }
            DomNode::Text(text) if inherited.is_some() => {
                let location = leaves[&node.handle()];
                if location.start_offset == location.end_offset {
                    return (
                        vec![Self::preserve_text_color(node, inherited)],
                        false,
                    );
                }
                let mut result = Vec::new();
                if location.start_offset > 0 {
                    result.push(Self::preserve_text_color(
                        &DomNode::new_text(
                            text.data()[..location.start_offset].to_owned(),
                        ),
                        inherited,
                    ));
                }
                result.push(DomNode::new_text(
                    text.data()[location.start_offset..location.end_offset]
                        .to_owned(),
                ));
                if location.end_offset < location.length {
                    result.push(Self::preserve_text_color(
                        &DomNode::new_text(
                            text.data()[location.end_offset..].to_owned(),
                        ),
                        inherited,
                    ));
                }
                (result, true)
            }
            _ if inherited.is_some() && leaves.contains_key(&node.handle()) => {
                (vec![node.clone()], true)
            }
            _ => (vec![node.clone()], false),
        }
    }

    fn clear_colors_in_children(
        nodes: &[DomNode<S>],
        leaves: &HashMap<DomHandle, &DomLocation>,
        ancestors: &HashSet<DomHandle>,
        inherited: Option<&InlineFormatType>,
    ) -> (Vec<DomNode<S>>, bool) {
        let mut replacements: Vec<_> = nodes
            .iter()
            .map(|node| {
                Self::clear_colors_in_node(node, leaves, ancestors, inherited)
            })
            .collect();
        let has_block = replacements
            .iter()
            .flat_map(|(nodes, _)| nodes)
            .any(DomNode::is_block_node);
        let has_inline = replacements
            .iter()
            .flat_map(|(nodes, _)| nodes)
            .any(|node| !node.is_block_node());
        if has_block && has_inline {
            // Unwrapping a color must not expose block nodes beside inline nodes.
            for (original, (replacement, changed)) in
                nodes.iter().zip(&mut replacements)
            {
                if replacement.iter().any(|node| {
                    node.is_block_node() != original.is_block_node()
                }) {
                    *replacement =
                        vec![Self::preserve_text_color(original, inherited)];
                    *changed = false;
                }
            }
        }
        let mut children = Vec::new();
        let mut changed = false;
        for (replacement, child_changed) in replacements {
            changed |= child_changed;
            for child in replacement {
                Self::append_without_adjacent_text(&mut children, child);
            }
        }
        (children, changed)
    }

    fn preserve_text_color(
        node: &DomNode<S>,
        color: Option<&InlineFormatType>,
    ) -> DomNode<S> {
        let Some(color) = color else {
            return node.clone();
        };
        if node.is_block_node() {
            let container = node.as_container().unwrap();
            let children = container
                .children()
                .iter()
                .map(|child| Self::preserve_text_color(child, Some(color)))
                .collect();
            DomNode::Container(container.clone_with_new_children(children))
        } else {
            DomNode::new_formatting(color.clone(), vec![node.clone()])
        }
    }

    fn append_without_adjacent_text(
        nodes: &mut Vec<DomNode<S>>,
        mut node: DomNode<S>,
    ) {
        if let (Some(DomNode::Text(previous)), DomNode::Text(next)) =
            (nodes.last_mut(), &mut node)
        {
            previous.push(next);
        } else {
            nodes.push(node);
        }
    }

    pub(crate) fn can_apply_text_color_to(
        &self,
        location: &DomLocation,
    ) -> bool {
        !location.node_handle.with_ancestors().iter().any(|handle| {
            matches!(
                self.state.dom.lookup_node(handle).kind(),
                DomNodeKind::Link | DomNodeKind::CodeBlock
            )
        })
    }

    pub fn inline_code(&mut self) -> ComposerUpdate<S> {
        self.push_state_to_history();
        let format_type = InlineFormatType::InlineCode;
        if self.action_is_reversed(format_type.action().unwrap()) {
            self.unformat(format_type)
        } else {
            self.add_inline_code()
        }
    }

    /// Finds the closest structure node ancestor for each leaf node handle and groups it with other
    /// leaves that share it as the common closest structure node ancestor. If none is found,
    /// the root/document node is used instead.
    pub(crate) fn group_leaves_by_closest_structure_ancestors(
        &self,
        leaves: Vec<&DomLocation>,
    ) -> HashMap<DomHandle, Vec<DomLocation>> {
        let mut structure_ancestors = HashMap::new();
        for leaf in leaves {
            let first_structure_ancestor =
                self.state.dom.find_structure_ancestor(&leaf.node_handle);
            // Get the closest ancestor path or the root one (empty Vec) if there is none
            let ancestor_handle =
                first_structure_ancestor.unwrap_or_else(DomHandle::root);
            let list: &mut Vec<DomLocation> =
                structure_ancestors.entry(ancestor_handle).or_default();
            // Add the DomHandle of the leaf to the list of grouped handles by this ancestor
            list.push(leaf.clone());
        }
        structure_ancestors
    }

    fn format_or_unformat(
        &mut self,
        format_type: InlineFormatType,
    ) -> ComposerUpdate<S> {
        if self.action_is_reversed(format_type.action().unwrap()) {
            self.unformat(format_type)
        } else {
            self.format(format_type)
        }
    }

    pub(crate) fn apply_pending_formats(&mut self, start: usize, end: usize) {
        // Reverse to pop and apply in expected order.
        self.state.toggled_format_types.reverse();
        while let Some(format) = self.state.toggled_format_types.pop() {
            if self.action_is_reversed(
                format.action().expect("pending toggle has an action"),
            ) {
                self.format_range(start, end, &format);
            } else {
                self.unformat_range(start, end, &format);
            }
        }
    }

    fn format(&mut self, format: InlineFormatType) -> ComposerUpdate<S> {
        let (s, e) = self.safe_selection();

        if s == e {
            self.toggle_zero_length_format(&format);
            ComposerUpdate::update_menu_state(
                self.compute_menu_state(MenuStateComputeType::KeepIfUnchanged),
                MenuAction::Keep,
            )
        } else {
            self.format_range(s, e, &format);
            self.create_update_replace_all()
        }
    }

    fn format_range(
        &mut self,
        start: usize,
        end: usize,
        format: &InlineFormatType,
    ) {
        assert!(start != end);
        if *format == InlineFormatType::InlineCode {
            self.add_inline_code_in(start, end);
        } else {
            let range = self.state.dom.find_range(start, end);
            self.format_several_nodes(&range, format);
        }
    }

    fn unformat(&mut self, format: InlineFormatType) -> ComposerUpdate<S> {
        let (s, e) = self.safe_selection();

        if s == e {
            self.toggle_zero_length_format(&format);
            ComposerUpdate::update_menu_state(
                self.compute_menu_state(MenuStateComputeType::KeepIfUnchanged),
                MenuAction::Keep,
            )
        } else {
            self.unformat_range(s, e, &format);
            self.create_update_replace_all()
        }
    }

    pub(crate) fn unformat_range(
        &mut self,
        start: usize,
        end: usize,
        format: &InlineFormatType,
    ) {
        let range = self.state.dom.find_range(start, end);
        self.unformat_several_nodes(start, end, &range, format);
    }

    pub(crate) fn toggle_zero_length_format(
        &mut self,
        format: &InlineFormatType,
    ) {
        let index = self
            .state
            .toggled_format_types
            .iter()
            .position(|f| f == format);
        if let Some(index) = index {
            self.state.toggled_format_types.remove(index);
        } else {
            self.state.toggled_format_types.push(format.clone());
        }
    }

    fn check_format_selection_type(
        &self,
        locations: &[DomLocation],
        format: &InlineFormatType,
    ) -> FormatSelectionType {
        let any_format_node = locations.iter().any(|l| {
            let node = self.state.dom.lookup_node(&l.node_handle);
            Self::is_format_node(node, format)
        });

        // If there are no format nodes, we can only create new formatting nodes by Extend
        if !any_format_node {
            FormatSelectionType::Extend
        } else {
            // Find text nodes inside the selection that are not formatted with this format
            let non_formatted_leaf_locations = locations.iter().filter(|l| {
                l.is_leaf()
                    && Self::path_contains_format_node(
                        &self.state.dom,
                        &l.node_handle,
                        format,
                    )
                    .is_none()
            });
            // If there are selected non-formatted text nodes, we need to extend the format to them
            let is_extend = non_formatted_leaf_locations.count() > 0;
            if is_extend {
                FormatSelectionType::Extend
            } else {
                // Otherwise, we found only format notes partially or totally covered by the
                // selection, we need to remove formatting in the selection range
                FormatSelectionType::Remove
            }
        }
    }

    fn format_several_nodes(
        &mut self,
        range: &Range,
        format: &InlineFormatType,
    ) {
        let selection_type =
            self.check_format_selection_type(&range.locations, format);
        match selection_type {
            FormatSelectionType::Remove => {} // TODO: actually implement this
            FormatSelectionType::Extend => self
                .extend_format_in_multiple_nodes(
                    range.leaves().collect(),
                    format,
                ),
        }
    }

    fn unformat_several_nodes(
        &mut self,
        start: usize,
        end: usize,
        range: &Range,
        format: &InlineFormatType,
    ) {
        // Filter locations for formatting nodes.
        let formatting_locations: Vec<&DomLocation> = range
            .locations
            .iter()
            .filter(|l| {
                let n = self.state.dom.lookup_node(&l.node_handle);
                n.is_formatting_node_of_type(format)
            })
            .rev()
            .collect();

        // Find slices of text before and after the selection that will require re-format.
        let mut reformat_to: Option<usize> = None;
        let mut reformat_from: Option<usize> = None;
        if let Some(location) = formatting_locations.first() {
            // Actual last node, find text to reformat after.
            if location.length - location.end_offset > 0 {
                reformat_to = Some(end + location.length - location.end_offset);
            }
        }
        if let Some(location) = formatting_locations.last() {
            // Actual first node, find text to reformat before.
            if location.start_offset > 0 {
                reformat_from = Some(start - location.start_offset);
            }
        }

        // Remove formatting nodes.
        for loc in formatting_locations {
            self.state.dom.remove_and_keep_children(&loc.node_handle);
        }

        // Reformat slices.
        if let Some(reformat_from) = reformat_from {
            self.format_range(reformat_from, start, format);
        }
        if let Some(reformat_to) = reformat_to {
            self.format_range(end, reformat_to, format);
        }
    }

    fn needs_format(
        dom: &Dom<S>,
        loc: &DomLocation,
        format: &InlineFormatType,
    ) -> bool {
        if let InlineFormatType::TextColor(color) = format {
            // Only the closest color determines the rendered color.
            for handle in loc.node_handle.with_ancestors().iter().rev() {
                if let DomNode::Container(node) = dom.lookup_node(handle) {
                    if let ContainerNodeKind::Formatting(
                        InlineFormatType::TextColor(existing),
                    ) = node.kind()
                    {
                        return existing != color;
                    }
                }
            }
            return true;
        }
        Self::path_contains_format_node(dom, &loc.node_handle, format).is_none()
    }

    pub(crate) fn extend_format_in_multiple_nodes(
        &mut self,
        locations: Vec<&DomLocation>,
        format: &InlineFormatType,
    ) {
        let mut action_list = DomActionList::default();
        let mut sorted_locations = locations;
        sorted_locations.sort();

        // Go through the locations in reverse order to prevent Dom modification issues
        for loc in sorted_locations.into_iter().rev() {
            let mut loc = loc.clone();
            let moved_handle =
                action_list.find_moved_parent_or_self(&loc.node_handle);
            if let Some((from_handle, to_handle)) = moved_handle {
                // Careful here, the location's position is no longer valid
                loc.node_handle.replace_ancestor(from_handle, to_handle);
            }
            if Self::needs_format(&self.state.dom, &loc, format) {
                let parent = self.state.dom.parent_mut(&loc.node_handle);
                let index = loc.node_handle.index_in_parent();
                let node = parent.remove_child(index);
                if loc.is_covered() {
                    // Node completely covered by selection, happy path. Just replace the old
                    // text node with a formatting node that contains a copy.
                    let format_node =
                        DomNode::new_formatting(format.clone(), vec![node]);
                    parent.insert_child(index, format_node);
                } else {
                    // Node only partially covered by selection, we need
                    // to split into 2 or 3 nodes and add them to the
                    // parent.
                    let (before, middle, after) =
                        Self::split_text_node_by_offsets(&loc, node);

                    if let Some(after) = after {
                        parent.insert_child(index, after);
                    }
                    let middle =
                        DomNode::new_formatting(format.clone(), vec![middle]);
                    parent.insert_child(index, middle);

                    if let Some(before) = before {
                        parent.insert_child(index, before);
                    }
                }
                // Clean up by removing any empty text nodes and merging formatting nodes
                action_list.extend(
                    self.merge_formatting_node_with_siblings(&loc.node_handle),
                );
            }
        }
    }

    fn path_contains_format_node(
        dom: &Dom<S>,
        handle: &DomHandle,
        format: &InlineFormatType,
    ) -> Option<DomHandle> {
        if Self::is_format_node(dom.lookup_node(handle), format) {
            Some(handle.clone())
        } else if handle.has_parent() {
            let parent_handle = handle.parent_handle();
            if Self::is_format_node(dom.lookup_node(&parent_handle), format) {
                Some(parent_handle)
            } else {
                Self::path_contains_format_node(dom, &parent_handle, format)
            }
        } else {
            None
        }
    }

    fn is_format_node(node: &DomNode<S>, format: &InlineFormatType) -> bool {
        if let DomNode::Container(n) = node {
            if let ContainerNodeKind::Formatting(kind) = n.kind() {
                if kind == format {
                    return true;
                }
            }
        }
        false
    }

    fn split_text_node_by_offsets(
        loc: &DomLocation,
        node: DomNode<S>,
    ) -> (Option<DomNode<S>>, DomNode<S>, Option<DomNode<S>>) {
        if loc.is_start() {
            let (before, middle) =
                Self::split_text_node(Some(node), loc.start_offset);
            (before, middle.unwrap_or_else(DomNode::new_empty_text), None)
        } else if loc.is_end() {
            let (middle, after) =
                Self::split_text_node(Some(node), loc.end_offset);
            (None, middle.unwrap_or_else(DomNode::new_empty_text), after)
        } else {
            let (before, middle) =
                Self::split_text_node(Some(node), loc.start_offset);
            let (middle, after) = Self::split_text_node(
                middle,
                loc.end_offset - loc.start_offset,
            );
            (
                before,
                middle.unwrap_or_else(DomNode::new_empty_text),
                after,
            )
        }
    }

    fn split_text_node(
        node: Option<DomNode<S>>,
        position: usize,
    ) -> (Option<DomNode<S>>, Option<DomNode<S>>) {
        if let Some(node) = node {
            if let DomNode::Text(text_node) = node {
                if text_node.data().is_empty() {
                    (None, None)
                } else {
                    let split_data_orig =
                        text_node.data()[..position].to_owned();
                    let split_data_new =
                        text_node.data()[position..].to_owned();
                    let before = if split_data_orig.is_empty() {
                        None
                    } else {
                        let mut node = DomNode::new_text(split_data_orig);
                        node.set_handle(text_node.handle());
                        Some(node)
                    };
                    let after = if split_data_new.is_empty() {
                        None
                    } else {
                        Some(DomNode::new_text(split_data_new))
                    };
                    (before, after)
                }
            } else {
                panic!("Node was not a text node so can't be split!");
            }
        } else {
            (None, None)
        }
    }

    pub(crate) fn merge_formatting_node_with_siblings(
        &mut self,
        handle: &DomHandle,
    ) -> DomActionList<S> {
        // Lists of handles that have been moved by merging nodes
        let mut action_list = DomActionList::default();
        // If has next sibling, try to join it with the current node
        let parent = self.state.dom.parent(handle);
        if parent.children().len() - handle.index_in_parent() > 1 {
            self.state.dom.join_format_node_with_prev(
                &handle.next_sibling(),
                &mut action_list,
            );
        }
        // Merge current node with previous if possible
        self.state
            .dom
            .join_format_node_with_prev(handle, &mut action_list);
        action_list
    }
}

#[cfg(test)]
mod test {
    use crate::tests::testutils_composer_model::{cm, tx};

    use super::*;

    fn find_range<S: UnicodeString>(model: &ComposerModel<S>) -> Range {
        let (start, end) = model.get_selection();
        model.state.dom.find_range(start.into(), end.into())
    }

    #[test]
    fn selection_type_extend_if_different_type() {
        let model = cm("{hello <b>wor}|ld</b>");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Italic,
        );
        assert_eq!(selection_type, FormatSelectionType::Extend);
    }

    #[test]
    fn selection_type_extending_start() {
        let model = cm("hell{o <b>w}|orld</b>");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Bold,
        );
        assert_eq!(selection_type, FormatSelectionType::Extend);
    }

    #[test]
    fn selection_type_extending_end() {
        let model = cm("<b>hell{o </b>wor}|ld");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Bold,
        );
        assert_eq!(selection_type, FormatSelectionType::Extend);
    }

    #[test]
    fn selection_type_extending_middle() {
        let model = cm("<b>h{el</b>lo <b>wor}|ld</b>");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Bold,
        );
        assert_eq!(selection_type, FormatSelectionType::Extend);
    }

    #[test]
    fn selection_type_remove() {
        let model = cm("<b>hel{lo</b><i><b>wor}|ld</b></i>");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Bold,
        );
        assert_eq!(selection_type, FormatSelectionType::Remove);
    }

    #[test]
    fn selection_type_remove_on_start_edge() {
        let model = cm("{<b>hello </b><i><b>wor}|ld</b></i>");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Bold,
        );
        assert_eq!(selection_type, FormatSelectionType::Remove);
    }

    #[test]
    fn selection_type_remove_on_ending_edge() {
        let model = cm("<b>hel{lo </b><i><b>world}|</b></i>");
        let range = find_range(&model);
        let selection_type = model.check_format_selection_type(
            &range.locations,
            &InlineFormatType::Bold,
        );
        assert_eq!(selection_type, FormatSelectionType::Remove);
    }

    #[test]
    fn formatting_several_nodes_works_with_different_format() {
        let mut model = cm("{hello <i>wor}|ld</i>");
        model.format(InlineFormatType::Bold);
        assert_eq!(
            model.state.dom.to_string(),
            "<strong>hello\u{A0}</strong><i><strong>wor</strong>ld</i>"
        );
    }

    #[test]
    fn formatting_several_nodes_works_with_same_format() {
        let mut model = cm("{hello <b>wor}|ld</b>");
        model.format(InlineFormatType::Bold);
        assert_eq!(model.state.dom.to_string(), "<strong>hello world</strong>");
    }

    #[test]
    fn formatting_several_nodes_works_with_plain_text_between() {
        let mut model = cm("<b>{hello</b> <b>wor}|ld</b>");
        model.format(InlineFormatType::Bold);
        assert_eq!(model.state.dom.to_string(), "<b>hello world</b>");
    }

    #[test]
    fn formatting_several_nodes_works_with_same_format_rev() {
        let mut model = cm("|{hello <b>wor}ld</b>");
        model.format(InlineFormatType::Bold);
        assert_eq!(model.state.dom.to_string(), "<strong>hello world</strong>");
    }

    #[test]
    fn unformat_across_overlapping_nodes_removes_tag() {
        let mut model = cm("<strong><em>{abc</em>def<em>ghi}|</em></strong>");
        model.unformat(InlineFormatType::Bold);
        assert_eq!(model.state.dom.to_string(), "<em>abc</em>def<em>ghi</em>");
    }

    #[test]
    fn unformat_partial_node_creates_new_formatting_nodes() {
        let mut model = cm("<strong><em>a{bc</em>def<em>gh}|i</em></strong>");
        model.unformat(InlineFormatType::Bold);
        assert_eq!(
            model.state.dom.to_string(),
            "<em><strong>a</strong>bc</em>def<em>gh<strong>i</strong></em>",
        );
    }

    #[test]
    fn unformat_on_edge_creates_new_formatting_node_on_single_side() {
        let mut model = cm("<em>{abc}|def</em>");
        model.unformat(InlineFormatType::Italic);
        assert_eq!(model.state.dom.to_string(), "abc<em>def</em>");

        let mut model = cm("<em>abcd{ef}|</em>");
        model.unformat(InlineFormatType::Italic);
        assert_eq!(model.state.dom.to_string(), "<em>abcd</em>ef");
    }

    #[test]
    fn unformat_across_list_items_removes_tag() {
        let mut model = cm("<ol><li><strong>{abc</strong></li><li><strong>def}|</strong></li></ol>");
        model.unformat(InlineFormatType::Bold);
        assert_eq!(
            model.state.dom.to_string(),
            "<ol><li>abc</li><li>def</li></ol>"
        );
    }

    #[test]
    fn partially_formatted_selection_triggers_format() {
        let mut model = cm("<em>a{bc</em>de}|f");
        model.italic();
        assert_eq!(model.state.dom.to_string(), "<em>abcde</em>f");
    }

    #[test]
    fn completely_formatted_selection_triggers_unformat() {
        let mut model = cm("<del>a{bcd}|ef</del>");
        model.strike_through();
        assert_eq!(model.state.dom.to_string(), "<del>a</del>bcd<del>ef</del>");
    }

    #[test]
    fn format_and_unformat_empty_selection() {
        let mut model = cm("AAA |");
        model.bold();
        assert_eq!(tx(&model), "AAA&nbsp;|");
        model.bold();
        assert_eq!(tx(&model), "AAA&nbsp;|");
    }
}
