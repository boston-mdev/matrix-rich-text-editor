# Matrix Rich Text Editor Android

![Latest release badge](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fs01.oss.sonatype.org%2Fcontent%2Fgroups%2Fpublic%2Fio%2Felement%2Fandroid%2Fwysiwyg%2Fmaven-metadata.xml&query=%2Fmetadata%2Fversioning%2Fversions%2Fversion%5Blast()%5D&label=Latest%20release)

## Usage

```kotlin
// Base library
implementation("io.element.android:wysiwyg:$version")

// Compose support
implementation("io.element.android:wysiwyg-compose:$version")
```

### Text color

Select a non-empty range, then set a `#RRGGBB` color:

```kotlin
editorEditText.setTextColor("#ff0000")
// Or, from a coroutine when using Compose:
richTextEditorState.setTextColor("#ff0000")
// Remove colors from the selected range where possible:
richTextEditorState.clearTextColor()
```

Text colors are serialized as
`<span data-mx-color="#rrggbb" style="color: #rrggbb;">`; existing
`<font data-mx-color="...">` content remains readable.
`messageMarkdown` uses the custom format `{#rrggbb}(text)` for colors.
This format is for message output; `setMarkdown()` does not parse it.

When typing or pasting, completed shortcuts with non-empty content anywhere in
the editor become colored text, even if the last character entered is not `)`. A valid
`{#rrggbb}(text)` works without a map. Named shortcuts must match an entry
configured on either View or Compose:

```kotlin
editorEditText.setColorMapper(mapOf("primary" to "#0dbd8b", "red" to "#eb4e3b"))
richTextEditorState.setColorMapper(mapOf("primary" to "#0dbd8b", "red" to "#eb4e3b"))
```

Names may contain spaces and are matched ignoring case: with `"Xanh dương"` in
the map, `{xANH DƯƠNG}(text)` is recognized. Names must be unique ignoring
case. The map is initially empty and each call replaces it. Invalid names or
values throw `IllegalArgumentException`. Unknown names and shortcuts inside
links or code remain text.

`clearTextColor()` also exists on `EditorEditText`. It returns `false` if no
colors could be removed, and throws `TextColorException` for an empty
selection. Unusual nested block structures that cannot be changed safely are
left unchanged; other selected colors are still removed. Undo restores the
previous colors.

Both `setTextColor()` methods return whether the color was applied and throw `TextColorException`
for invalid colors, empty selections, selections containing inline code, or
selections consisting entirely of links or code blocks. Links and code blocks
are skipped in mixed selections; mentions can still be colored.
Creating or editing a link removes text color from the link while preserving
the colors of surrounding text.
The Compose method waits for the editor to process the action.
`InlineFormat.TextColor("#ff0000")` can also be passed to `toggleInlineFormat`;
it applies the color rather than removing an existing one. The `ComposerAction.COLOR`
menu state is reversed when the entire selection has text color, including when
different parts have different colors. It is disabled inside inline code and
when no part of the selection can be colored.
`richTextEditorState.selectedTextColors` contains the distinct effective colors
in document order as lowercase `#rrggbb` strings, or an empty list when no
selected text has a color. At a cursor it reports the color at the cursor.
In the View API, use `selectedTextColorsChangedListener` for the same updates.
Regenerate the Android UniFFI bindings after changing the Rust FFI with
`:library:generateDebugKotlinBindings` and `:library:generateReleaseKotlinBindings`.

### Inline code style

The background of inline code can be customized with a color (gray by default)
and a corner radius (3dp by default):

```kotlin
RichTextEditorDefaults.style(
    inlineCode = RichTextEditorDefaults.inlineCodeStyle(
        backgroundColor = Color.LightGray,
        cornerRadius = 8.dp,
    ),
)
```

For XML-based Views, set `inlineCodeBackgroundColor` and `inlineCodeCornerRadius`
in the style used by the editor or styled text view. When using `StyleConfig`
directly, pass `backgroundColor` and `cornerRadius` (in dp) to
`InlineCodeStyleConfig`. The background drawables are created from them unless
you pass your own (`singleLineBg`, `multiLineBgLeft`, `multiLineBgMid`,
`multiLineBgRight`). Inline code that wraps to several lines only rounds the
outer corners.

### Quote style

The quote indicator, background, and optional quotation mark can be customized
for both View and Compose:

```kotlin
editorEditText.updateStyle(
    editorEditText.styleConfig.copy(
        quote = QuoteStyleConfig(
            indicatorColor = Color.RED,
            indicatorWidth = 2f,
            indicatorPadding = 2f,
            margin = 4f,
            backgroundColor = Color.LTGRAY,
            cornerRadius = 8f,
            isTailIcon = true,
            tailIconColor = Color.DKGRAY,
        ),
    ),
    mentionDisplayHandler = editorEditText.mentionDisplayHandler,
)

val style = RichTextEditorDefaults.style(
    quote = RichTextEditorDefaults.quoteStyle(
        indicatorColor = Color.Red,
        indicatorWidth = 2.dp,
        indicatorPadding = 2.dp,
        margin = 4.dp,
        backgroundColor = Color.LightGray,
        cornerRadius = 8.dp,
        isTailIcon = true,
        tailIconColor = Color.DarkGray,
    ),
)
```

`QuoteStyleConfig` dimensions are in dp. The content indent is the sum of
`marginLeft`, indicator width, and indicator padding.
`marginLeft` and `marginRight` default to 0 and `marginTop` and `marginBottom`
to 8. They add space around the quote, and `paddingTop` and `paddingBottom` (8 by default) add
space inside it, between its edges and the first and last line of text. Left and
right margins are mirrored in RTL. Android can't
limit the right edge of a paragraph, so `marginRight` only insets the background
and the quotation mark, it doesn't change how the text wraps.
The top and bottom margins and paddings are made of extra line height, which would
also stretch the cursor and the selection, so they only apply to displayed text
(`EditorStyledTextView`) and are ignored in the editor.
Text without an explicit color is drawn at `textAlpha` opacity (default 0.6)
inside a quote, text with a color keeps that color.
By default the background is transparent, the corner radius is zero, and the
quotation mark is hidden. The corner radius also rounds the indicator's two
left corners. The mark uses a bold serif font at twice the text size and is drawn over the
top-right of the quote without reserving space for it, so it can overlap long
text.

In Android `EditorEditText`, typing `> ` at the beginning of a paragraph
automatically converts it to a quote once it has non-empty content. Leading
indentation before `>` and whitespace after it are removed; whitespace at the
end of the content is trimmed. A `>` later in the paragraph, such as `a > b`,
does not trigger the conversion.

For XML-based Views, set `quoteIndicatorColor`, `quoteIndicatorWidth`,
`quoteIndicatorPadding`, `quoteMarginLeft`, `quoteMarginRight`, `quoteMarginTop`,
`quoteMarginBottom`, `quotePaddingTop`, `quotePaddingBottom`, `quoteBackgroundColor`,
`quoteCornerRadius`, `quoteIsTailIcon`, and `quoteTailIconColor` in the style
used by the editor or styled text view:

```xml
<style name="AppEditorEditText" parent="EditorEditText">
    <item name="quoteIndicatorColor">#FFFF0000</item>
    <item name="quoteIndicatorWidth">2dp</item>
    <item name="quoteIndicatorPadding">2dp</item>
    <item name="quoteMarginLeft">0dp</item>
    <item name="quoteMarginRight">0dp</item>
    <item name="quoteMarginTop">8dp</item>
    <item name="quoteMarginBottom">8dp</item>
    <item name="quotePaddingTop">8dp</item>
    <item name="quotePaddingBottom">8dp</item>
    <item name="quoteBackgroundColor">#FFE0E0E0</item>
    <item name="quoteCornerRadius">8dp</item>
    <item name="quoteIsTailIcon">true</item>
    <item name="quoteTailIconColor">#FF444444</item>
</style>

<io.element.android.wysiwyg.EditorEditText
    style="@style/AppEditorEditText"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

## Examples

There are two example apps that show how to build an app using this library:

- `<project>/platforms/android/example-compose` contains an example app which shows how to integrate the editor into a Jetpack Compose based app.
- `<project>/platforms/android/example-view` contains an example app which shows how to integrate the editor into a traditional View / XML layout based app.

## Troubleshooting

### UnsatisfiedLinkError
When the bindings are generated, they point to the wrong library name:

```kotlin
return "uniffi_wysiwyg_composer"
```

We can either modify the Cargo setup to generate a library with that name, or modify the generated bindings:

```kotlin
return "wysiwyg_ffi"
```

### Can't find function `some_mangled_name_2345_my_class_new()`

You probably need to re-generate the bindings.

### Cargo crashing while trying to generate the bindings

As mentioned in [wysiwyg-ffi's README](../../bindings/wysiwyg-ffi/README.md), you might need to specify the location of the NDK you want to use by adding `.cargo/config.toml` files with the right contents. 
