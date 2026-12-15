// Copyright 2024 New Vector Ltd.
// Copyright 2022 The Matrix.org Foundation C.I.C.
//
// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

use crate::tests::testutils_composer_model::{cm, tx};
use crate::tests::testutils_conversion::utf16;
use widestring::Utf16String;

use crate::InlineFormatType::Bold;
use crate::Location;
use crate::{ComposerModel, InlineFormatType};

#[test]
fn text_color_formats_selection_and_round_trips() {
    let mut model = cm("a{b<strong>c</strong>}|d");
    model.set_text_color("#FF0080").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "a<span data-mx-color=\"#ff0080\" style=\"color: #ff0080;\">b</span><strong><span data-mx-color=\"#ff0080\" style=\"color: #ff0080;\">c</span></strong>d"
    );
    let html = model.get_content_as_html();
    assert!(html.to_string().contains("style=\"color: #ff0080;\""));
    let mut restored = ComposerModel::<Utf16String>::new();
    restored.set_content_from_html(&html).unwrap();
    assert_eq!(restored.get_content_as_html(), html);
    let mut simple = cm("{hello}|");
    simple.set_text_color("#ff0080").unwrap();
    let markdown = simple.get_content_as_markdown();
    let mut from_markdown = ComposerModel::<Utf16String>::new();
    from_markdown.set_content_from_markdown(&markdown).unwrap();
    assert_eq!(
        from_markdown.get_content_as_message_html(),
        simple.get_content_as_message_html()
    );
}

#[test]
fn legacy_font_color_is_read_and_serialized_as_span() {
    let mut model = cm("<font data-mx-color=\"#FF0000\">{hello}|</font>");
    assert_eq!(model.selected_text_colors(), vec!["#ff0000".to_owned()]);
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">hello</span>"
    );
    model.clear_text_color().unwrap();
    assert_eq!(model.get_content_as_message_html().to_string(), "hello");
}

#[test]
fn text_color_replaces_mixed_existing_colors_and_preserves_other_formats() {
    let mut model = cm("{ab}|<strong>cd</strong>ef");
    model.set_text_color("#ff0000").unwrap();
    model.select(Location::from(2), Location::from(4));
    model.set_text_color("#00ff00").unwrap();
    model.select(Location::from(1), Location::from(5));
    model.set_text_color("#0000ff").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a<span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">b</span></span><strong><span data-mx-color=\"#00ff00\" style=\"color: #00ff00;\"><span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">cd</span></span></strong><span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">e</span>f"
    );
}

#[test]
fn text_color_replaces_only_the_selected_portion_and_undoes() {
    let mut model = cm("{abcdef}|");
    model.set_text_color("#ff0000").unwrap();
    model.select(Location::from(2), Location::from(4));
    model.set_text_color("#0000ff").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">ab<span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">cd</span>ef</span>"
    );
    model.undo();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">abcdef</span>"
    );
    model.redo();
    assert!(model
        .get_content_as_message_html()
        .to_string()
        .contains("#0000ff"));
}

#[test]
fn text_color_rejects_invalid_input_without_changing_content() {
    let mut model = cm("{hello}|");
    assert!(matches!(
        model.set_text_color("#fff; color:red"),
        Err(crate::TextColorError::InvalidColor)
    ));
    assert_eq!(tx(&model), "{hello}|");
    model.select(Location::from(2), Location::from(2));
    assert!(matches!(
        model.set_text_color("#ffffff"),
        Err(crate::TextColorError::EmptySelection)
    ));
    assert_eq!(model.get_content_as_html().to_string(), "hello");
}

#[test]
fn text_color_rejects_inline_code() {
    let mut code = cm("<code>{hello}|</code>");
    assert!(matches!(
        code.set_text_color("#ffffff"),
        Err(crate::TextColorError::UnsupportedSelection)
    ));
    assert_eq!(tx(&code), "<code>{hello}|</code>");
}

#[test]
fn clear_text_color_preserves_outside_colors_and_other_formats() {
    let mut model = cm("<span data-mx-color=\"#ff0000\">a<span data-mx-color=\"#00ff00\"><strong>b{cd}|e</strong></span>f</span>");
    let before = model.get_content_as_message_html();
    model.clear_text_color().unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a</span><strong><span data-mx-color=\"#00ff00\" style=\"color: #00ff00;\">b</span>cd<span data-mx-color=\"#00ff00\" style=\"color: #00ff00;\">e</span></strong><span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">f</span>"
    );
    assert!(model.selected_text_colors().is_empty());
    model.undo();
    assert_eq!(model.get_content_as_message_html(), before);
    model.redo();
    assert!(model.selected_text_colors().is_empty());
}

#[test]
fn clear_text_color_across_colors_and_uncolored_text() {
    let mut model = cm("<span data-mx-color=\"#ff0000\">a{b</span>c<span data-mx-color=\"#0000ff\">de}|f</span>");
    model.clear_text_color().unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a</span>bcde<span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">f</span>"
    );
}

#[test]
fn clear_text_color_clears_legacy_colored_links_and_inline_code() {
    let mut model = cm("<span data-mx-color=\"#ff0000\"><a href=\"https://example.org\">{link</a><code>code}|</code></span>");
    model.clear_text_color().unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<a href=\"https://example.org\">link</a><code>code</code>"
    );
}

#[test]
fn clear_text_color_handles_reversed_selection_and_mentions() {
    let mut model = cm("<span data-mx-color=\"#ff0000\">😀<a data-mention-type=\"user\" href=\"https://matrix.to/#/@alice:matrix.org\" contenteditable=\"false\">Alice</a>z</span>|");
    model.select(Location::from(3), Location::from(2));
    model.clear_text_color().unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">😀</span><a href=\"https://matrix.to/#/@alice:matrix.org\">Alice</a><span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">z</span>"
    );
}

#[test]
fn clear_text_color_across_paragraphs_preserves_text_and_selection() {
    let mut model =
        cm("<span data-mx-color=\"#ff0000\"><p>a{b</p><p>c}|d</p></span>");
    let before = model.get_content_as_plain_text();
    let selection = model.get_selection();
    model.clear_text_color().unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a</span>b<br />c<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">d</span>"
    );
    assert_eq!(model.get_content_as_plain_text(), before);
    assert_eq!(model.get_selection(), selection);
    model.state.dom.assert_invariants();
}

#[test]
fn clear_text_color_preserves_structure_next_to_inline_content() {
    let mut model =
        cm("<span data-mx-color=\"#ff0000\"><p>a{b}|c</p></span>tail");
    let before = model.get_content_as_plain_text();
    assert_eq!(
        model.clear_text_color().unwrap(),
        crate::ComposerUpdate::keep()
    );
    assert_eq!(model.get_content_as_plain_text(), before);
    assert_eq!(model.selected_text_colors(), vec!["#ff0000".to_owned()]);
    assert!(model.action_is_disabled(crate::ComposerAction::Undo));
    model.state.dom.assert_invariants();
}

#[test]
fn clear_text_color_skips_unsafe_structure_and_clears_other_colors() {
    let mut model = cm("<span data-mx-color=\"#ff0000\"><p>{ab</p></span><span data-mx-color=\"#0000ff\">cd}|</span>");
    let before = model.get_content_as_plain_text();
    model.clear_text_color().unwrap();
    assert_eq!(model.get_content_as_plain_text(), before);
    assert_eq!(model.selected_text_colors(), vec!["#ff0000".to_owned()]);
    model.state.dom.assert_invariants();
}

#[test]
fn clear_text_color_rejects_empty_selection_and_skips_uncolored_selection() {
    let mut model = cm("hello|");
    assert!(matches!(
        model.clear_text_color(),
        Err(crate::TextColorError::EmptySelection)
    ));
    model.select(Location::from(0), Location::from(5));
    let before = tx(&model);
    assert_eq!(
        model.clear_text_color().unwrap(),
        crate::ComposerUpdate::keep()
    );
    assert_eq!(tx(&model), before);
    assert!(model.action_is_disabled(crate::ComposerAction::Undo));
}

#[test]
fn text_color_rejects_selection_only_in_link_or_code_block() {
    for input in [
        "<a href=\"https://example.org\">h{ell}|o</a>",
        "<pre><code>h{ell}|o</code></pre>",
    ] {
        let mut model = cm(input);
        let before = tx(&model);
        assert!(matches!(
            model.set_text_color("#ff0000"),
            Err(crate::TextColorError::UnsupportedSelection)
        ));
        assert_eq!(tx(&model), before);
        assert!(model.action_is_disabled(crate::ComposerAction::Undo));
    }
}

#[test]
fn text_color_skips_links_and_preserves_undo() {
    let mut model =
        cm("a{b<a href=\"https://example.org\"><strong>li</strong>nk</a>c}|d");
    let before = model.get_content_as_message_html();
    model.set_text_color("#ff0000").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "a<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">b</span><a href=\"https://example.org\"><strong>li</strong>nk</a><span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">c</span>d"
    );
    model.undo();
    assert_eq!(model.get_content_as_message_html(), before);
}

#[test]
fn text_color_skips_code_blocks_in_mixed_selection() {
    let mut model =
        cm("<p>{before</p><pre><code>code</code></pre><p>after}|</p>");
    model.set_text_color("#123456").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#123456\" style=\"color: #123456;\">before</span><pre><code>code</code></pre><span data-mx-color=\"#123456\" style=\"color: #123456;\">after</span>"
    );
}

#[test]
fn text_color_allows_mentions_in_mixed_link_selection() {
    let mut model = cm(
        "<a href=\"https://example.org\">link</a><a data-mention-type=\"user\" href=\"https://matrix.to/#/@alice:matrix.org\" contenteditable=\"false\">Alice</a>|",
    );
    model.select(Location::from(5), Location::from(0));
    model.set_text_color("#123456").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<a href=\"https://example.org\">link</a><span data-mx-color=\"#123456\" style=\"color: #123456;\"><a href=\"https://matrix.to/#/@alice:matrix.org\">Alice</a></span>"
    );
}

#[test]
fn text_color_recolors_nested_colors_without_affecting_boundaries() {
    let mut model = cm("<span data-mx-color=\"#ff0000\">a<span data-mx-color=\"#00ff00\">b{cd}|e</span>f</span>");
    model.set_text_color("#0000ff").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">a<span data-mx-color=\"#00ff00\" style=\"color: #00ff00;\">b<span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\">cd</span>e</span>f</span>"
    );
}

#[test]
fn text_color_preserves_nested_color_precedence_outside_selection() {
    let mut model = cm("<span data-mx-color=\"#ff0000\">a<span data-mx-color=\"#00ff00\">b<span data-mx-color=\"#ff0000\">c{d}|e</span>f</span>g</span>");
    model.set_text_color("#0000ff").unwrap();
    let html = model.get_content_as_message_html().to_string();
    let mut restored = ComposerModel::<Utf16String>::new();
    restored.set_content_from_html(&utf16(&html)).unwrap();
    restored.select(Location::from(1), Location::from(2));
    restored.set_text_color("#00ff00").unwrap();
    assert_eq!(restored.get_content_as_message_html().to_string(), html);
}

#[test]
fn text_color_can_reapply_an_outer_color_over_an_inner_one() {
    let mut model = cm(
        "<span data-mx-color=\"#ff0000\"><span data-mx-color=\"#0000ff\">{hello}|</span></span>",
    );
    model.set_text_color("#ff0000").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\"><span data-mx-color=\"#0000ff\" style=\"color: #0000ff;\"><span data-mx-color=\"#ff0000\" style=\"color: #ff0000;\">hello</span></span></span>"
    );
}

#[test]
fn text_color_formats_a_mention_as_an_atomic_node() {
    let mut model = cm(
        "<a data-mention-type=\"user\" href=\"https://matrix.to/#/@alice:matrix.org\" contenteditable=\"false\">Alice</a>|",
    );
    model.select(Location::from(0), Location::from(1));
    model.set_text_color("#123456").unwrap();
    assert_eq!(
        model.get_content_as_message_html().to_string(),
        "<span data-mx-color=\"#123456\" style=\"color: #123456;\"><a href=\"https://matrix.to/#/@alice:matrix.org\">Alice</a></span>"
    );
}

#[test]
fn text_color_formats_reversed_selection_across_paragraphs_and_unicode() {
    let mut model = cm("<p>a😀</p><p>bcd|</p>");
    model.select(Location::from(5), Location::from(1));
    model.set_text_color("#123456").unwrap();
    assert_eq!(
        model.get_content_as_html().to_string(),
        "<p>a<span data-mx-color=\"#123456\" style=\"color: #123456;\">😀</span></p><p><span data-mx-color=\"#123456\" style=\"color: #123456;\">b</span>cd</p>"
    );
}

#[test]
fn selecting_and_bolding_multiple_times() {
    let mut model = cm("aabbcc|");
    model.select(Location::from(0), Location::from(2));
    model.bold();
    model.select(Location::from(4), Location::from(6));
    model.bold();
    assert_eq!(
        &model.state.dom.to_string(),
        "<strong>aa</strong>bb<strong>cc</strong>"
    );
}

#[test]
fn bolding_ascii_adds_strong_tags() {
    let mut model = cm("aa{bb}|cc");
    model.bold();
    assert_eq!(tx(&model), "aa<strong>{bb}|</strong>cc");

    let mut model = cm("aa|{bb}cc");
    model.bold();
    assert_eq!(tx(&model), "aa<strong>|{bb}</strong>cc");
}

#[test]
fn format_several_nodes_with_empty_text_nodes() {
    let mut model = cm("{some}| different nodes");
    model.bold();
    model.select(Location::from(5), Location::from(14));
    model.italic();
    model.select(Location::from(2), Location::from(17));
    model.strike_through();
    assert_eq!(tx(&model), "<strong>so<del>{me</del></strong><del>&nbsp;</del><em><del>different</del></em><del>&nbsp;no}|</del>des")
}

#[test]
fn selecting_and_unbolding_multiple_times() {
    let mut model = cm("<strong>aabbcc|</strong>");
    model.select(Location::from(0), Location::from(2));
    model.bold();
    model.select(Location::from(4), Location::from(6));
    model.bold();
    assert_eq!(tx(&model), "aa<strong>bb</strong>{cc}|");
}

#[test]
fn unformat_nested_node() {
    let mut model = cm("aa<em>b<strong>{bc}|</strong></em>c");
    model.bold();
    assert_eq!(tx(&model), "aa<em>b{bc}|</em>c");
}

#[test]
fn partial_unformat_nested_node() {
    let mut model = cm("aa<em>b<strong>b{c}|</strong></em>c");
    model.bold();
    assert_eq!(tx(&model), "aa<em>b<strong>b</strong>{c}|</em>c");
}

#[test]
fn unformat_toplevel_node_moves_nested_nodes() {
    let mut model = cm("aa<em>{b<strong>bc}|</strong></em>c");
    model.italic();
    assert_eq!(tx(&model), "aa{b<strong>bc}|</strong>c");
}

#[test]
fn partial_unformat_toplevel_node_reconstructs_expected_model() {
    let mut model = cm("aa<em>b<strong>b{c}|</strong></em>c");
    model.italic();
    assert_eq!(tx(&model), "aa<em>b</em><strong><em>b</em>{c}|</strong>c");
}

#[test]
fn unformat_several_nodes() {
    let mut model = cm("<strong>so<del>me</del></strong><del> </del><em><del>different</del></em><del> no</del>des|");
    model.select(Location::from(2), Location::from(17));
    model.strike_through();
    model.select(Location::from(5), Location::from(14));
    model.italic();
    model.select(Location::from(0), Location::from(4));
    model.bold();
    assert_eq!(tx(&model), "{some}| different nodes");
}

#[test]
fn formatting_twice_adds_no_formatting() {
    let input = "a{aabbbcc}|c";
    let mut model = cm(input);
    for _i in 0..=1 {
        model.bold();
        model.italic();
        model.strike_through();
        model.underline();
    }
    assert_eq!(tx(&model), input);
}

#[test]
fn formatting_nested_format_nodes_and_line_breaks() {
    let mut model = cm("aa<strong>a<br />{bbb<br />}|cc</strong>c");
    model.italic();
    assert_eq!(
        tx(&model),
        "<p>aa<strong>a</strong></p><p><strong><em>{bbb</em></strong></p><p><strong>cc</strong>c</p>"
    );
}

#[test]
fn formatting_deeper_nested_format_nodes_and_nested_line_breaks() {
    let mut model = cm("aa<strong>a<u><br />{b</u>bb<br />}|cc</strong>c");
    model.italic();
    assert_eq!(
        tx(&model),
        "<p>aa<strong>a<u></u></strong></p><p><strong><u><em>{b</em></u><em>bb</em></strong></p><p><strong>cc</strong>c</p>",
    );
}

#[test]
fn formatting_with_zero_length_selection_apply_on_replace_text() {
    let mut model = cm("aaa|bbb");
    model.bold();
    model.italic();
    model.underline();
    assert_eq!(tx(&model), "aaa|bbb");
    assert_eq!(
        model.state.toggled_format_types,
        Vec::from([
            InlineFormatType::Bold,
            InlineFormatType::Italic,
            InlineFormatType::Underline
        ])
    );
    model.replace_text(utf16("ccc"));
    assert_eq!(tx(&model), "aaa<strong><em><u>ccc|</u></em></strong>bbb");
}

#[test]
fn unformatting_with_zero_length_selection_removes_on_replace_text() {
    let mut model = cm("<strong>aaa|bbb</strong>");
    model.bold();
    assert_eq!(
        model.state.toggled_format_types,
        Vec::from([InlineFormatType::Bold]),
    );
    model.replace_text(utf16("ccc"));
    assert_eq!(tx(&model), "<strong>aaa</strong>ccc|<strong>bbb</strong>");
}

#[test]
fn formatting_and_unformatting_with_zero_length_selection() {
    let mut model = cm("<em>aaa|bbb</em>");
    model.bold();
    model.italic();
    model.replace_text(utf16("ccc"));
    assert_eq!(tx(&model), "<em>aaa</em><strong>ccc|</strong><em>bbb</em>");
}

#[test]
fn selecting_removes_toggled_format_types() {
    let mut model = cm("aaa|");
    model.bold();
    assert_eq!(
        model.state.toggled_format_types,
        Vec::from([InlineFormatType::Bold]),
    );
    model.select(Location::from(2), Location::from(2));
    assert_eq!(model.state.toggled_format_types, Vec::new(),);
    model.replace_text(utf16("ccc"));
    assert_eq!(tx(&model), "aaccc|a");
}

#[test]
fn formatting_again_removes_toggled_format_type() {
    let mut model = cm("aaa|");
    model.bold();
    assert_eq!(
        model.state.toggled_format_types,
        Vec::from([InlineFormatType::Bold]),
    );
    model.bold();
    assert_eq!(model.state.toggled_format_types, Vec::new(),);
}

#[test]
fn unformatting_consecutive_same_formatting_nodes() {
    let mut model = cm("{<strong>Test</strong><strong> </strong><strong>test</strong><strong> test</strong>}|");
    model.bold();
    assert_eq!(tx(&model), "{Test test test}|");
}

#[test]
fn unformatting_consecutive_same_formatting_nodes_with_nested_line_break() {
    let mut model = cm("{<strong>Test</strong><strong> </strong><strong>te<br />st</strong><strong> test</strong>}|");
    model.bold();
    assert_eq!(tx(&model), "<p>{Test te</p><p>st test}|</p>");
}

#[test]
fn unformatting_consecutive_same_formatting_nodes_with_nested_node() {
    let mut model = cm("\
        {<strong>Test</strong>\
        <strong> </strong>\
        <strong>t<em>es</em>t</strong>\
        <strong> test</strong>}|\
    ");

    model.bold();
    assert_eq!(tx(&model), "{Test t<em>es</em>t test}|");
    model.state.dom.explicitly_assert_invariants();
}

#[test]
fn format_empty_model_applies_formatting() {
    let mut model = ComposerModel::<Utf16String>::new();
    model.bold();
    assert!(model.state.toggled_format_types.contains(&Bold));
}

#[test]
fn changing_selection_to_same_doesnt_removes_formatting_state() {
    let mut model = cm("AAA | BBB");
    model.bold();
    model.select(Location::from(4), Location::from(4));
    assert!(model.state.toggled_format_types.contains(&Bold));
}

#[test]
fn formatting_before_typing_anything_applies_formatting() {
    let mut model = cm("|");
    model.bold();
    model.replace_text(utf16("d"));
    assert_eq!(tx(&model), "<strong>d|</strong>");
}

#[test]
fn formatting_in_an_empty_model_applies_formatting() {
    let mut model = ComposerModel::new();
    model.bold();
    model.replace_text(utf16("d"));
    assert_eq!(tx(&model), "<strong>d|</strong>");
}

#[test]
fn formatting_some_char_in_word_with_inline_code() {
    let mut model = cm("w{or}|d");
    model.inline_code();
    assert_eq!(tx(&model), "w<code>{or}|</code>d");
}

#[test]
fn formatting_multiple_lines_with_inline_code() {
    let mut model = cm("fo{o<br />b}|ar");
    model.inline_code();
    assert_eq!(
        tx(&model),
        "<p>fo<code>{o</code></p><p><code>b}|</code>ar</p>"
    );
}

#[test]
fn splitting_a_formatting_tag_across_two_lines() {
    let mut model = cm("|");
    model.strike_through();
    model.replace_text(utf16("foo"));
    assert_eq!(tx(&model), "<del>foo|</del>");
    model.enter();
    assert_eq!(tx(&model), "<p><del>foo</del></p><p><del>|</del></p>");
    model.replace_text(utf16("bar"));
    assert_eq!(tx(&model), "<p><del>foo</del></p><p><del>bar|</del></p>");
}

#[test]
fn splitting_a_formatting_tag_across_multiple_lines() {
    let mut model = cm("|");
    model.strike_through();
    model.replace_text(utf16("foo"));
    assert_eq!(tx(&model), "<del>foo|</del>");
    model.enter();
    assert_eq!(tx(&model), "<p><del>foo</del></p><p><del>|</del></p>");
    model.enter();
    assert_eq!(
        tx(&model),
        "<p><del>foo</del></p><p>&nbsp;</p><p><del>|</del></p>"
    );
    model.replace_text(utf16("bar"));
    assert_eq!(
        tx(&model),
        "<p><del>foo</del></p><p>&nbsp;</p><p><del>bar|</del></p>"
    );
}

#[test]
fn splitting_a_formatting_tag_multiple_times_across_multiple_lines() {
    let mut model = cm("|");
    model.strike_through();
    model.replace_text(utf16("foo"));
    assert_eq!(tx(&model), "<del>foo|</del>");
    model.enter();
    assert_eq!(tx(&model), "<p><del>foo</del></p><p><del>|</del></p>");
    model.enter();
    assert_eq!(
        tx(&model),
        "<p><del>foo</del></p><p>&nbsp;</p><p><del>|</del></p>"
    );
    model.replace_text(utf16("bar"));
    assert_eq!(
        tx(&model),
        "<p><del>foo</del></p><p>&nbsp;</p><p><del>bar|</del></p>"
    );
    model.enter();
    assert_eq!(
        tx(&model),
        "<p><del>foo</del></p><p>&nbsp;</p><p><del>bar</del></p><p><del>|</del></p>"
    );
}

#[test]
fn locations_when_pressing_enter() {
    let mut model = cm("|");
    model.replace_text(utf16("foo"));
    assert_eq!(tx(&model), "foo|");
    model.enter();
    assert_eq!(tx(&model), "<p>foo</p><p>&nbsp;|</p>");
    assert_eq!(model.state.start, Location::from(4));
    model.enter();
    assert_eq!(tx(&model), "<p>foo</p><p>&nbsp;</p><p>&nbsp;|</p>");
    assert_eq!(model.state.start, Location::from(5));
    model.enter();
    assert_eq!(
        tx(&model),
        "<p>foo</p><p>&nbsp;</p><p>&nbsp;</p><p>&nbsp;|</p>"
    );
    assert_eq!(model.state.start, Location::from(6));
    model.enter();
}

#[test]
fn formatting_in_an_empty_paragraph_applies_formatting() {
    let mut model = cm("<p>A</p><p>|</p>");
    model.bold();
    model.replace_text("B".into());
    assert_eq!(tx(&model), "<p>A</p><p><strong>B|</strong></p>");
}
