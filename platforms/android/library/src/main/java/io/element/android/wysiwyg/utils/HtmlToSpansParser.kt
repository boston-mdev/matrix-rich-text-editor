/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.utils

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import io.element.android.wysiwyg.BuildConfig
import io.element.android.wysiwyg.display.MentionDisplayHandler
import io.element.android.wysiwyg.display.TextDisplay
import io.element.android.wysiwyg.view.StyleConfig
import io.element.android.wysiwyg.view.models.InlineFormat
import io.element.android.wysiwyg.view.spans.CodeBlockSpan
import io.element.android.wysiwyg.view.spans.CustomMentionSpan
import io.element.android.wysiwyg.view.spans.ExtraCharacterSpan
import io.element.android.wysiwyg.view.spans.InlineCodeMarginSpan
import io.element.android.wysiwyg.view.spans.InlineCodeSpan
import io.element.android.wysiwyg.view.spans.LinkSpan
import io.element.android.wysiwyg.view.spans.OrderedListSpan
import io.element.android.wysiwyg.view.spans.PillSpan
import io.element.android.wysiwyg.view.spans.PlainAtRoomMentionDisplaySpan
import io.element.android.wysiwyg.view.spans.QuoteSpan
import io.element.android.wysiwyg.view.spans.UnorderedListSpan
import org.jsoup.internal.StringUtil
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import timber.log.Timber
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Custom HTML to Span parser so we can customise what each HTML tag will be represented with in the
 * formatted text.
 *
 * This is specially important for lists, since they not only use custom spans, but they also need
 * to create [ExtraCharacterSpan] spans to work properly.
 */
internal class HtmlToSpansParser(
    private val resourcesHelper: ResourcesHelper,
    private val dom: Document,
    private val styleConfig: StyleConfig,
    private val mentionDisplayHandler: MentionDisplayHandler?,
    private val isEditor: Boolean,
    private val isMention: ((text: String, url: String) -> Boolean)? = null,
) {
    /**
     * Convert the HTML string into a [Spanned] text.
     */
    fun convert(): Spanned {
        val text = buildSpannedString {
            val body = dom.body()
            parseChildren(body)
            addAtRoomSpans()
        }
        if (BuildConfig.DEBUG) text.assertOnlyAllowedSpans()
        return text
    }

    private fun SpannableStringBuilder.parseChildren(element: Element, parseTextNodes: Boolean = true) {
        for (child in element.childNodes()) {
            when (child) {
                is Element -> parseElement(child)
                is TextNode -> if (parseTextNodes) parseTextNode(child)
            }
        }
    }

    private fun SpannableStringBuilder.parseElement(element: Element) {
        when (element.tagName()) {
            "a" -> parseLink(element)
            "b", "strong" -> parseInlineFormatting(element, InlineFormat.Bold)
            "i", "em" -> parseInlineFormatting(element, InlineFormat.Italic)
            "u" -> parseInlineFormatting(element, InlineFormat.Underline)
            "del", "s", "strike" -> parseInlineFormatting(element, InlineFormat.StrikeThrough)
            "font", "span" -> parseTextColor(element)
            // Note we're using a different method for inline code
            "code" -> parseInlineCode(element)
            "ul", "ol" -> parseList(element)
            "li" -> parseListItem(element)
            "pre" -> parseCodeBlock(element)
            "blockquote" -> parseQuote(element)
            "p", "div" -> parseParagraph(element)
            "h1", "h2", "h3", "h4", "h5", "h6" -> parseHeading(element)
            "details" -> parseDetails(element)
            "summary" -> parseSummary(element)
            "br" -> parseLineBreak(element)
            else -> if (LoggingConfig.enableDebugLogs) {
                Timber.d("Unsupported tag: ${element.tagName()}")
            }
        }
    }

    // region: Handle parsing of tags into spans

    private fun SpannableStringBuilder.parseList(element: Element) {
        addLeadingLineBreakForBlockNode(element)
        parseChildren(element, parseTextNodes = false)
    }

    private fun SpannableStringBuilder.parseTextNode(child: TextNode) {
        val isPreformattedText = child.anyAncestor { it.nameIs("pre") }
        val text = if (isPreformattedText) {
            child.wholeText
        } else {
            if (child.isBlank) {
                child.normalisedWhitespace(stripLeading = true)
            } else {
                child.normalisedWhitespace(stripLeading = false)
            }
        }
        if (text.isEmpty()) return

        val previousSibling = child.previousSibling() as? Element
        if (previousSibling != null && previousSibling.isBlockElement() && !isLineBreak(previousSibling)) {
            append('\n')
        }
        append(text)
    }

    private fun SpannableStringBuilder.parseInlineFormatting(element: Element, inlineFormat: InlineFormat) {
        val span = when (inlineFormat) {
            InlineFormat.Bold -> StyleSpan(Typeface.BOLD)
            InlineFormat.Italic -> StyleSpan(Typeface.ITALIC)
            InlineFormat.Underline -> UnderlineSpan()
            InlineFormat.StrikeThrough -> StrikethroughSpan()
            // This is handled in parseInlineCode instead
            InlineFormat.InlineCode -> return
            is InlineFormat.TextColor -> return
        }
        inSpans(span) {
            parseChildren(element)
        }
    }

    private fun SpannableStringBuilder.parseTextColor(element: Element) {
        val start = length
        parseChildren(element)
        val end = length
        val color = element.attr("data-mx-color")
        if (!TEXT_COLOR_PATTERN.matches(color)) {
            if (element.hasAttr("data-mx-color")) Timber.w("Invalid text color: %s", color)
            return
        }

        val parsedColor = Color.parseColor(color)
        val innerSpans = getSpans(start, end, ForegroundColorSpan::class.java)
            .sortedBy { getSpanStart(it) }
        var position = start
        for (span in innerSpans) {
            val spanStart = getSpanStart(span).coerceIn(start, end)
            if (position < spanStart) {
                setSpan(ForegroundColorSpan(parsedColor), position, spanStart, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
            position = maxOf(position, getSpanEnd(span).coerceIn(start, end))
        }
        if (position < end) {
            setSpan(ForegroundColorSpan(parsedColor), position, end, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
    }

    private fun SpannableStringBuilder.parseLineBreak(element: Element) {
        var previousSibling = element.previousSibling()
        while (previousSibling is TextNode && previousSibling.isBlank) {
            previousSibling = previousSibling.previousSibling()
        }
        if (previousSibling is Element && previousSibling.isBlockElement() && !isLineBreak(previousSibling)) {
            append('\n')
        }
        append('\n')
    }

    private fun SpannableStringBuilder.parseParagraph(element: Element) {
        addLeadingLineBreakForBlockNode(element)
        val start = this.length
        parseChildren(element)
        handleNbspInBlock(element, start, length)
    }

    private fun SpannableStringBuilder.parseHeading(element: Element) {
        addLeadingLineBreakForBlockNode(element)
        val start = this.length
        inSpans(StyleSpan(Typeface.BOLD)) {
            parseChildren(element)
            handleNbspInBlock(element, start, length)
        }
    }
    
    private fun SpannableStringBuilder.parseDetails(element: Element) {
        addLeadingLineBreakForBlockNode(element)
        val start = this.length
        parseChildren(element)
        handleNbspInBlock(element, start, length)
    }

    /**
     * The summary of a `details` element is the only part of it that is always visible, so it's
     * rendered in bold to tell it apart from the contents that follow it. This matches what the
     * browser default stylesheet does with `summary`.
     */
    private fun SpannableStringBuilder.parseSummary(element: Element) {
        addLeadingLineBreakForBlockNode(element)
        val start = this.length
        inSpans(StyleSpan(Typeface.BOLD)) {
            parseChildren(element)
            handleNbspInBlock(element, start, length)
        }
    }

    private fun SpannableStringBuilder.parseQuote(element: Element) {
        addLeadingLineBreakForBlockNode(element, addExtraNewline = false)
        val start = this.length
        // The vertical margins and paddings are made of extra line height, which would also stretch
        // the cursor and the selection of the editor, so they're only used to display messages.
        inSpansWithFlags(
            QuoteSpan(
                indicatorColor = styleConfig.quote.indicatorColor,
                indicatorWidth =
                    styleConfig.quote.indicatorWidth.dpToPx().toInt(),
                indicatorPadding =
                    styleConfig.quote.indicatorPadding.dpToPx().toInt(),
                marginLeft = styleConfig.quote.marginLeft.dpToPx().toInt(),
                backgroundColor = styleConfig.quote.backgroundColor,
                cornerRadius = styleConfig.quote.cornerRadius.dpToPx(),
                isTailIcon = styleConfig.quote.isTailIcon,
                tailIconColor = styleConfig.quote.tailIconColor,
                textAlpha = styleConfig.quote.textAlpha,
                marginRight = styleConfig.quote.marginRight.dpToPx().toInt(),
                // The margins are applied in the editor too, only the paddings are skipped there.
                marginTop = styleConfig.quote.marginTop.dpToPx().toInt(),
                marginBottom = styleConfig.quote.marginBottom.dpToPx().toInt(),
                paddingTop = styleConfig.quote.paddingTop.dpToPx().toInt(),
                paddingBottom = styleConfig.quote.paddingBottom.dpToPx().toInt(),
            ),
            // Used to blockquote always wraps any internal block element (list, code block, etc.)
            flags = Spanned.SPAN_INCLUSIVE_EXCLUSIVE or (1 shl Spanned.SPAN_PRIORITY_SHIFT)
        ) {
            parseChildren(element)
            handleNbspInBlock(element, start, length)
        }
    }

    private fun SpannableStringBuilder.parseCodeBlock(element: Element) {
        addLeadingLineBreakForBlockNode(element)
        val start = this.length
        val lineColumn = styleConfig.codeBlock.lineColumn
        // Wrapping is unknown here, so the column is sized for up to three wrapped lines per line of code.
        val lineNumberWidth = lineColumn?.let {
            val lineCount = element.wholeText().trimEnd('\n').count { char -> char == '\n' } + 1
            val paint = Paint().apply {
                typeface = Typeface.MONOSPACE
                textSize = it.textSize
            }
            ceil(paint.measureText("0") * (lineCount * 3).toString().length).toInt()
        } ?: 0
        inSpans(
            CodeBlockSpan(
                leadingMargin = styleConfig.codeBlock.leadingMargin,
                verticalPadding = styleConfig.codeBlock.verticalPadding,
                relativeSizeProportion = styleConfig.codeBlock.relativeTextSize,
                topPadding = styleConfig.codeBlock.topPadding,
                lineNumberWidth = lineNumberWidth,
                lineNumberGap = lineColumn?.gap ?: 0,
                lineNumberTextSize = lineColumn?.textSize ?: 0f,
                lineNumberTextColor = lineColumn?.textColor ?: 0,
                lineColumnBackgroundColor = lineColumn?.backgroundColor ?: 0,
                verticalMargin = styleConfig.codeBlock.verticalMargin,
            )
        ) {
            append(element.wholeText())
            handleNbspInBlock(element, start, length)
        }

        // Handle NBSPs for new lines inside the preformatted text
        for (i in start + 1 until length) {
            if (this[i] == NBSP) {
                setSpan(ExtraCharacterSpan(), i, i + 1, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun SpannableStringBuilder.parseListItem(element: Element) {
        val gapWidth = styleConfig.bulletList.bulletGapWidth.roundToInt()
        val bulletRadius = styleConfig.bulletList.bulletRadius.roundToInt()

        val listParent = element.parents().find { it.tagName() == "ul" || it.tagName() == "ol" }
        val span = when (listParent?.tagName()) {
            "ul" -> {
                val level = element.parents().count { it.tagName() == "ul" } - 1
                val typeface = Typeface.defaultFromStyle(Typeface.NORMAL)
                val paint = android.graphics.Paint().apply {
                    this.textSize = 16.dpToPx()
                    this.typeface = typeface
                }
                val bounds = android.graphics.Rect()
                paint.getTextBounds("99.", 0, 3, bounds)
                UnorderedListSpan(gapWidth, bulletRadius, level, bounds.width() + gapWidth)
            }
            "ol" -> {
                val typeface = Typeface.defaultFromStyle(Typeface.NORMAL)
                val textSize = 16.dpToPx()
                // Only direct children count: a `select` here would also match the items of any
                // nested list and shift the numbering of everything after it.
                val siblingItems = listParent.children().filter { it.tagName() == "li" }
                val indexInList = siblingItems.indexOf(element).coerceAtLeast(0)
                val customOrder = listParent.attr("start").toIntOrNull()
                val order = if (customOrder != null) {
                    customOrder + indexInList
                } else {
                    indexInList + 1 // Default to 1-based index
                }
                OrderedListSpan(typeface, textSize, order, gapWidth)
            }
            else -> return
        }
        addLeadingLineBreakForBlockNode(element)
        val start = this.length
        inSpans(span) {
            parseChildren(element)
            handleNbspInBlock(element, start, length)
        }
    }

    private fun SpannableStringBuilder.parseInlineCode(element: Element) {
        if (element.parents().none { it.tagName() == "pre" }) {
            val margin = if (isEditor) styleConfig.inlineCode.margin else 0
            if (margin > 0 && isNotEmpty() && last() != '\n') appendInlineCodeMargin(margin)
            inSpans(InlineCodeSpan(relativeSizeProportion = styleConfig.inlineCode.relativeTextSize)) {
                parseChildren(element)
            }
            if (margin > 0) appendInlineCodeMargin(margin)
        } else {
            parseChildren(element)
        }
    }

    private fun SpannableStringBuilder.appendInlineCodeMargin(margin: Int) {
        val index = length
        append(InlineCodeMarginSpan.MARGIN_CHAR)
        setSpan(ExtraCharacterSpan(), index, index + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(InlineCodeMarginSpan(margin), index, index + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun SpannableStringBuilder.parseLink(element: Element) {
        val start = this.length
        val innerText = element.text()
        if (innerText.isEmpty()) return

        val url = element.attr("href") ?: return
        val data = buildMap<String, String> {
            for (attr in element.attributes()) {
                set(attr.key, attr.value)
            }
        }
        val isMention = isMention?.invoke(innerText, url) == true || data.containsKey("data-mention-type")

        val textDisplay = if (isMention) {
            mentionDisplayHandler?.resolveMentionDisplay(innerText, url) ?: TextDisplay.Plain
        } else {
            TextDisplay.Plain
        }

        val span = when (textDisplay) {
            is TextDisplay.Custom ->  CustomMentionSpan(textDisplay.customSpan, url)
            TextDisplay.Pill -> {
                val pillBackground = styleConfig.pill.backgroundColor
                PillSpan(pillBackground, url)
            }
            TextDisplay.Plain -> LinkSpan(url)
        }
        parseChildren(element)

        // If the link is a mention, tag all but the first character of the anchor text with
        // ExtraCharacterSpans. These characters will then be taken into account when translating
        // between editor and composer model indices (see [EditorIndexMapper]).
        if (isMention && this.length > 1) {
            setSpan(
                ExtraCharacterSpan(), start + 1, this.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        val priority = if (getSpans(start, length, ForegroundColorSpan::class.java).isNotEmpty()) {
            1 shl Spanned.SPAN_PRIORITY_SHIFT
        } else 0
        setSpan(span, start, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE or priority)
    }

    // endregion

    // region: Utils for whitespaces and indexes

    /**
     * Either add an extra NBSP character if missing in the current block element, or, if a NBSP
     * character exists, set it as extra character so it's ignored when mapping indexes.
     */
    private fun SpannableStringBuilder.handleNbspInBlock(element: Element, start: Int, end: Int) {
        if (!element.isBlockElement()) return

        if (element.childNodes().isEmpty() && this.isNotEmpty()) {
            this.append(NBSP)
            setSpan(ExtraCharacterSpan(), end - 1, end, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        } else if (end - start == 1 && this.getOrNull(start) in listOf(' ', NBSP)) {
            setSpan(ExtraCharacterSpan(), start, end, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
    }

    private fun isLineBreak(node: Node?): Boolean {
        return node is Element && node.tagName() == "br"
    }

    private fun SpannableStringBuilder.addLeadingLineBreakForBlockNode(
        element: Element,
        addExtraNewline: Boolean = !isEditor,
    ) {
        fun isBlankTextNode(node: Node?): Boolean {
            return node is TextNode && node.isBlank
        }

        // If current element is not a block there's no need to add line breaks
        if (!element.isBlockElement()) return

        // Pick the previous sibling node in the DOM
        var previousSibling = element.previousSibling()

        // If the previous sibling was a text node with only whitespace we're not interested in it, keep going back
        if (previousSibling != null && isBlankTextNode(previousSibling)) {
            previousSibling = previousSibling.previousSibling()
        }

        // If the previous sibling was a line break or an empty text node, there is no need to add a line break
        if (previousSibling != null && !isLineBreak(previousSibling) && !isBlankTextNode(previousSibling)) {
            append('\n')

            // If we're not in editor mode, add another line break to separate blocks
            if (addExtraNewline) {
                append('\n')
            }
        }
    }

    // endregion

    private fun Int.dpToPx(): Float {
        return resourcesHelper.dpToPx(this)
    }

    private fun Float.dpToPx(): Float {
        return this * resourcesHelper.getDisplayMetrics().density
    }

    private fun Editable.addAtRoomSpans() {
        val display = mentionDisplayHandler?.resolveAtRoomMentionDisplay() ?: return
        Regex(Regex.escape("@room")).findAll(this).forEach eachMatch@{ match ->
            val start = match.range.first
            val end = match.range.last + 1
            if (getSpans(start, end, PlainAtRoomMentionDisplaySpan::class.java).isNotEmpty()) {
                return@eachMatch
            }
            val span = when (display) {
                is TextDisplay.Custom -> CustomMentionSpan(display.customSpan)
                TextDisplay.Pill -> PillSpan(
                    styleConfig.pill.backgroundColor
                )

                TextDisplay.Plain -> null
            }
            setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun Node.anyAncestor(block: (Node) -> Boolean): Boolean {
        var parent = parent()
        while (parent != null) {
            if (block(parent)) return true
            parent = parent.parent()
        }
        return false
    }

    private fun TextNode.normalisedWhitespace(stripLeading: Boolean): String {
        var lastWasWhite = false
        var reachedNonWhite = false
        val text = wholeText
        // Special case for when there's a single space
        if (stripLeading && text == " ") return text
        val result = StringUtil.borrowBuilder()
        var i = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            if (StringUtil.isActuallyWhitespace(c)) {
                if (c == NBSP.code) {
                    result.appendCodePoint(c)
                } else if ((stripLeading && !reachedNonWhite) || lastWasWhite) {
                    i += Character.charCount(c)
                    continue
                } else if (c == '\n'.code && (i == text.length - 1 || !reachedNonWhite)) {
                    // Do nothing, this is probably just an HTML formatting line break
                } else {
                    result.append(' ')
                }
                lastWasWhite = true
            } else {
                result.appendCodePoint(c)
                reachedNonWhite = true
                lastWasWhite = false
            }
            i += Character.charCount(c)
        }
        return StringUtil.releaseBuilder(result)
    }

    private inline fun SpannableStringBuilder.inSpansWithFlags(
        vararg spans: Any,
        flags: Int,
        block: SpannableStringBuilder.() -> Unit
    ) {
        val from = length
        block()
        val to = length
        for (span in spans) {
            setSpan(span, from, to, flags)
        }
    }

    companion object FormattingSpans {
        private val TEXT_COLOR_PATTERN = Regex("#[0-9a-fA-F]{6}")
        /**
         * This list keeps track of the spans used by the editor.
         *
         * This is needed because the editor currently uses Editable.replace
         * to replace the entire contents of the editor when the model changes.
         * This method does not replace spans that are not contained within the
         * range resulting in spans which cover the whole range being duplicated.
         *
         * @see android.text.Editable.replace(int, int, CharSequence)
         * to
         */
        private val spans: HashSet<Class<out Any>> = hashSetOf(
            // Formatting
            StyleSpan::class.java,
            UnderlineSpan::class.java,
            StrikethroughSpan::class.java,
            ForegroundColorSpan::class.java,
            InlineCodeSpan::class.java,

            // Links
            LinkSpan::class.java,
            PillSpan::class.java,
            CustomMentionSpan::class.java,

            // Lists
            UnorderedListSpan::class.java,
            OrderedListSpan::class.java,

            ExtraCharacterSpan::class.java,

            // Blocks
            CodeBlockSpan::class.java,
            QuoteSpan::class.java,
        )

        fun Editable.removeFormattingSpans() = spans.flatMap { type ->
            getSpans(0, length, type).toList()
        }.forEach {
            removeSpan(it)
        }

        fun Spanned.assertOnlyAllowedSpans() {
            val textSpans = getSpans(0, length, Any::class.java)
            assert(textSpans.all { spans.contains(it.javaClass) }) {
                "Spans in text contain invalid spans.\n\n${textSpans.joinToString("\n")}"
            }
        }
    }

    /**
     * Jsoup's [Element.isBlock] method treats various tags incorrectly as block elements, like
     * `del` or `code`, which causes unwanted line breaks in the rendered text.
     * This method implements a check with a subset of known block elements.
     */
    fun Element.isBlockElement(): Boolean {
        return tagName() in listOf(
            "p", "ul", "ol", "li", "hr", "pre", "blockquote", "div", "details", "summary",
            "h1", "h2", "h3", "h4", "h5", "h6",
        )
    }
}
