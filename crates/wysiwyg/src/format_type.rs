// Copyright 2024 New Vector Ltd.
// Copyright 2022 The Matrix.org Foundation C.I.C.
//
// SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
// Please see LICENSE in the repository root for full details.

use crate::{ComposerAction, UnicodeString};

#[derive(Debug, Clone, Eq, PartialEq)]
pub enum InlineFormatType {
    Bold,
    Italic,
    StrikeThrough,
    Underline,
    InlineCode,
    TextColor(String),
}

impl InlineFormatType {
    pub fn tag(&self) -> &'static str {
        match self {
            InlineFormatType::Bold => "strong",
            InlineFormatType::Italic => "em",
            InlineFormatType::StrikeThrough => "del",
            InlineFormatType::Underline => "u",
            InlineFormatType::InlineCode => "code",
            InlineFormatType::TextColor(_) => "span",
        }
    }

    pub fn action(&self) -> Option<ComposerAction> {
        match self {
            InlineFormatType::Bold => Some(ComposerAction::Bold),
            InlineFormatType::Italic => Some(ComposerAction::Italic),
            InlineFormatType::StrikeThrough => {
                Some(ComposerAction::StrikeThrough)
            }
            InlineFormatType::Underline => Some(ComposerAction::Underline),
            InlineFormatType::InlineCode => Some(ComposerAction::InlineCode),
            InlineFormatType::TextColor(_) => Some(ComposerAction::InlineCode),
        }
    }
}

pub(crate) fn valid_text_color(color: &str) -> bool {
    color.len() == 7
        && color.starts_with('#')
        && color.as_bytes()[1..].iter().all(u8::is_ascii_hexdigit)
}

impl<S: UnicodeString> From<S> for InlineFormatType {
    fn from(value: S) -> Self {
        match value.to_string().as_str() {
            "b" | "strong" => InlineFormatType::Bold,
            "i" | "em" => InlineFormatType::Italic,
            "del" => InlineFormatType::StrikeThrough,
            "u" => InlineFormatType::Underline,
            "code" => InlineFormatType::InlineCode,
            _ => {
                panic!("Unknown format type {}", value.to_string().as_str());
            }
        }
    }
}
