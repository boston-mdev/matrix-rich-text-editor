/*
 * Copyright 2024 New Vector Ltd.
 * Copyright 2024 The Matrix.org Foundation C.I.C.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial
 * Please see LICENSE in the repository root for full details.
 */

package io.element.android.wysiwyg.utils

import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import io.element.android.wysiwyg.display.MentionDisplayHandler
import io.element.android.wysiwyg.display.TextDisplay
import io.element.android.wysiwyg.test.fakes.createFakeStyleConfig
import io.element.android.wysiwyg.test.utils.dumpSpans
import io.element.android.wysiwyg.view.QuoteStyleConfig
import io.element.android.wysiwyg.view.StyleConfig
import io.element.android.wysiwyg.view.spans.OrderedListSpan
import io.element.android.wysiwyg.view.spans.QuoteSpan
import io.mockk.every
import io.mockk.mockk
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class HtmlToSpansParserTest {
    @Test
    fun quoteUsesConfiguredStyle() {
        val quoteStyle = QuoteStyleConfig(
            indicatorColor = Color.RED,
            indicatorWidth = 3f,
            indicatorPadding = 5f,
            marginLeft = 7f,
            marginRight = 9f,
            marginTop = 2f,
            marginBottom = 3f,
            paddingTop = 5f,
            paddingBottom = 7f,
            backgroundColor = Color.BLUE,
            cornerRadius = 8f,
            isTailIcon = true,
            tailIconColor = Color.GREEN,
        )
        val spanned = convertHtml(
            html = "<blockquote>quote</blockquote>",
            isEditor = false,
            styleConfig = createFakeStyleConfig().copy(quote = quoteStyle),
        )
        val quoteSpan =
            spanned.getSpans(0, spanned.length, QuoteSpan::class.java).single()
        val density =
            RuntimeEnvironment.getApplication().resources.displayMetrics.density

        assertThat(
            quoteSpan.getLeadingMargin(true),
            equalTo(((7f + 3f + 5f) * density).toInt()),
        )
        val layout = mockk<Layout> {
            every { width } returns 100
            every { getLineForOffset(any()) } returns 0
            every { getLineTop(0) } returns 0
            every { getLineBottom(0) } returns 20
        }
        var backgroundColor = Color.TRANSPARENT
        var radius = 0f
        var bounds = listOf<Float>()
        var tailColor = Color.TRANSPARENT
        val canvas = mockk<Canvas>(relaxed = true) {
            every { drawRoundRect(any<Float>(), any<Float>(), any<Float>(), any<Float>(), any(), any(), any()) } answers {
                if (lastArg<Paint>().color == Color.BLUE) {
                    radius = arg(4)
                    bounds = listOf(arg(0), arg(1), arg(2), arg(3))
                    backgroundColor = lastArg<Paint>().color
                }
            }
            every { drawText(any<String>(), any(), any(), any()) } answers {
                tailColor = lastArg<Paint>().color
            }
        }
        quoteSpan.drawLeadingMargin(canvas, Paint(), 0, 1, 0, 10, 20, spanned, 0, spanned.length, true, layout)

        assertThat(backgroundColor, equalTo(Color.BLUE))
        assertThat(radius, equalTo(8f * density))
        // Left/right margins inset the sides, top/bottom margins inset the first and last line
        assertThat(
            bounds,
            equalTo(listOf(7f * density, 2f * density, 100f - 9f * density, 20f - 3f * density)),
        )
        assertThat(tailColor, equalTo(Color.GREEN))
    }

    @Test
    fun verticalQuoteSpacingIsOnlyAppliedWhenNotEditing() {
        fun extraHeight(isEditor: Boolean): Int {
            val spanned = convertHtml("<blockquote>quote</blockquote>", isEditor = isEditor)
            val span = spanned.getSpans(0, spanned.length, QuoteSpan::class.java).single()
            val fm = Paint.FontMetricsInt().apply { top = -20; ascent = -18; descent = 5; bottom = 6 }
            span.chooseHeight(spanned, 0, spanned.length, 0, 0, fm)
            return (fm.descent - fm.ascent) - 23
        }

        assertThat(extraHeight(isEditor = true), equalTo(0))
        assertThat(extraHeight(isEditor = false) > 0, equalTo(true))
    }

    @Test
    fun quoteDefaultMarginsAndTextAlpha() {
        val config = QuoteStyleConfig()

        assertThat(config.marginLeft, equalTo(0f))
        assertThat(config.marginRight, equalTo(0f))
        assertThat(config.marginTop, equalTo(8f))
        assertThat(config.marginBottom, equalTo(8f))
        assertThat(config.paddingTop, equalTo(8f))
        assertThat(config.paddingBottom, equalTo(8f))
        assertThat(config.textAlpha, equalTo(0.6f))
    }

    @Test
    fun spanColorSurvivesSanitizationWithoutAllowingOtherAttributes() {
        val dom = HtmlToDomParser.document(
            """<span data-mx-color="#ff0000" style="color: red" onclick="alert(1)">text</span>""",
        )
        val span = dom.selectFirst("span")!!
        assertThat(span.attr("data-mx-color"), equalTo("#ff0000"))
        assertThat(span.hasAttr("style"), equalTo(false))
        assertThat(span.hasAttr("onclick"), equalTo(false))
    }

    @Test
    fun textColorRendersNestedColorsWithoutLosingText() {
        val spanned = convertHtml(
            """<span data-mx-color="#ff0000">a<span data-mx-color="#0000ff"><b>bc</b></span>d</span>""",
        )
        assertThat(spanned.toString(), equalTo("abcd"))
        assertThat((0 until spanned.length).map { spanned.foregroundColorAt(it) },
            equalTo(listOf(Color.RED, Color.BLUE, Color.BLUE, Color.RED)))
    }

    @Test
    fun textColorOverridesLinkColorInEitherNestingOrder() {
        val spanned = convertHtml(
            """<span data-mx-color="#ff0000"><a href="https://example.org">a</a></span>""" +
                """<a href="https://example.org"><span data-mx-color="#0000ff">b</span></a>""",
        )
        assertThat(spanned.toString(), equalTo("ab"))
        assertThat((0 until spanned.length).map { spanned.foregroundColorAt(it) },
            equalTo(listOf(Color.RED, Color.BLUE)))
    }

    @Test
    fun linksAreUnderlinedAndKeepLinkColorWithoutUnderliningColoredText() {
        val html = """<a href="https://example.org">link</a>""" +
            """<span data-mx-color="#0000ff">blue</span>""" +
            """<u><a href="https://example.org">underlined</a></u>"""
        for (isEditor in listOf(true, false)) {
            val spanned = convertHtml(html, isEditor = isEditor)
            val linkPaint = spanned.paintAt(0)
            val bluePaint = spanned.paintAt(4)
            val underlinedLinkPaint = spanned.paintAt(8)
            assertThat(linkPaint.color, equalTo(Color.GREEN))
            assertThat(linkPaint.isUnderlineText, equalTo(true))
            assertThat(bluePaint.color, equalTo(Color.BLUE))
            assertThat(bluePaint.isUnderlineText, equalTo(false))
            assertThat(underlinedLinkPaint.color, equalTo(Color.GREEN))
            assertThat(underlinedLinkPaint.isUnderlineText, equalTo(true))
        }
    }

    @Test
    fun invalidSpanColorStillPreservesItsText() {
        val spanned = convertHtml("""<span data-mx-color="invalid">kept</span>""")
        assertThat(spanned.toString(), equalTo("kept"))
        assertThat(spanned.getSpans(0, spanned.length, ForegroundColorSpan::class.java).size, equalTo(0))
    }

    @Test
    fun legacyFontColorStillRenders() {
        val spanned = convertHtml("""<font data-mx-color="#ff0000">text</font>""")
        assertThat(spanned.toString(), equalTo("text"))
        assertThat(spanned.foregroundColorAt(0), equalTo(Color.RED))
    }

    @Test
    fun quoteDimsDefaultTextColorButKeepsExplicitColor() {
        val spanned = convertHtml(
            """<blockquote>plain<span data-mx-color="#ff0000">red</span></blockquote>"""
        )

        // Plain text: the default color gets 0.8 opacity
        assertThat(Color.alpha(paintColorAt(spanned, 0)), equalTo(153))
        assertThat(paintColorAt(spanned, 0) and 0xFFFFFF, equalTo(Color.BLACK and 0xFFFFFF))
        // Colored text: the explicit color is applied as is
        assertThat(paintColorAt(spanned, 5), equalTo(Color.RED))
    }

    @Test
    fun textOutsideQuoteIsNotDimmed() {
        val spanned = convertHtml("""plain<blockquote>quote</blockquote>""")

        assertThat(Color.alpha(paintColorAt(spanned, 0)), equalTo(255))
    }

    /** Applies the character styles covering [index] in the order the text layout does. */
    private fun paintColorAt(spanned: Spanned, index: Int): Int {
        val paint = TextPaint().apply { color = Color.BLACK }
        spanned.getSpans(index, index + 1, CharacterStyle::class.java)
            .forEach { it.updateDrawState(paint) }
        return paint.color
    }

    @Test
    fun uncoloredSpanPreservesItsText() {
        assertThat(convertHtml("<span>text</span>").toString(), equalTo("text"))
    }

    private fun Spanned.foregroundColorAt(index: Int): Int = paintAt(index).color

    private fun Spanned.paintAt(index: Int): TextPaint {
        val paint = TextPaint().apply { linkColor = Color.GREEN }
        getSpans(index, index + 1, CharacterStyle::class.java).forEach { it.updateDrawState(paint) }
        return paint
    }

    @Test
    fun testStyles() {
        val html = "<b>bold</b>" +
                "<i>italic</i>" +
                "<u>underline</u>" +
                "<strong>strong</strong>" +
                "<em>emphasis</em>" +
                "<del>strikethrough</del>" +
                "<code>code</code>"
        val spanned = convertHtml(html)

        assertThat(
            spanned.dumpSpans(), equalTo(
                listOf(
                    "bold: android.text.style.StyleSpan (0-4) fl=#17",
                    "italic: android.text.style.StyleSpan (4-10) fl=#17",
                    "underline: android.text.style.UnderlineSpan (10-19) fl=#17",
                    "strong: android.text.style.StyleSpan (19-25) fl=#17",
                    "emphasis: android.text.style.StyleSpan (25-33) fl=#17",
                    "strikethrough: android.text.style.StrikethroughSpan (33-46) fl=#17",
                    "code: io.element.android.wysiwyg.view.spans.InlineCodeSpan (46-50) fl=#17",
                )
            )
        )
    }

    @Test
    fun testStrikethroughTagVariants() {
        val html = "<del>del</del>" +
                "<s>s</s>" +
                "<strike>strike</strike>"
        val spanned = convertHtml(html)

        assertThat(
            spanned.dumpSpans(), equalTo(
                listOf(
                    "del: android.text.style.StrikethroughSpan (0-3) fl=#17",
                    "s: android.text.style.StrikethroughSpan (3-4) fl=#17",
                    "strike: android.text.style.StrikethroughSpan (4-10) fl=#17",
                )
            )
        )
    }

    @Test
    fun testStrikethroughTagVariantsNestedInOtherTags() {
        val html = "<p>kept <s>gone</s></p>"
        val spanned = convertHtml(html)

        assertThat(spanned.toString(), equalTo("kept gone"))
        assertThat(
            spanned.dumpSpans(), contains(
                "gone: android.text.style.StrikethroughSpan (5-9) fl=#17",
            )
        )
    }

    @Test
    fun testLists() {
        val html = """
            <ol>
                <li>ordered1</li>
                <li>ordered2</li>
            </ol>
            <ul> 
                <li>bullet1</li>
                <li>bullet2</li>
            </ul>
        """.trimIndent()
        val spanned = convertHtml(html)

        assertThat(
            spanned.dumpSpans().joinToString(",\n"), equalTo(
                """
                    ordered1: io.element.android.wysiwyg.view.spans.OrderedListSpan (0-8) fl=#17,
                    ordered2: io.element.android.wysiwyg.view.spans.OrderedListSpan (9-17) fl=#17,
                    bullet1: io.element.android.wysiwyg.view.spans.UnorderedListSpan (18-25) fl=#17,
                    bullet2: io.element.android.wysiwyg.view.spans.UnorderedListSpan (26-33) fl=#17
                """.trimIndent()
            )
        )
    }

    @Test
    fun testOrderedListWithStartAttribute() {
        val html = """
            <ol start="3">
                <li>ordered1</li>
                <li>ordered2</li>
            </ol>
        """.trimIndent()
        val spanned = convertHtml(html)

        assertThat(
            spanned.dumpSpans().joinToString(",\n"), equalTo(
                """
                    ordered1: io.element.android.wysiwyg.view.spans.OrderedListSpan (0-8) fl=#17,
                    ordered2: io.element.android.wysiwyg.view.spans.OrderedListSpan (9-17) fl=#17
                """.trimIndent()
            )
        )

        val listItemSpans = spanned.getSpans(0, spanned.length, OrderedListSpan::class.java)
        // The first item should have order 3
        assert(listItemSpans.first().order == 3)
        // The second item should continue the order
        assert(listItemSpans.last().order == 4)
    }

    @Test
    fun testListsWithPreviousText() {
        val html = """
            Hey
            <ol>
                <li>ordered1</li>
                <li>ordered2</li>
            </ol>
            <ul> 
                <li>bullet1</li>
                <li>bullet2</li>
            </ul>
        """.trimIndent()
        val spanned = convertHtml(html)

        assertThat(spanned.toString(), equalTo("Hey\nordered1\nordered2\nbullet1\nbullet2"))

        assertThat(
            spanned.dumpSpans().joinToString(",\n"), equalTo(
                """
                    ordered1: io.element.android.wysiwyg.view.spans.OrderedListSpan (4-12) fl=#17,
                    ordered2: io.element.android.wysiwyg.view.spans.OrderedListSpan (13-21) fl=#17,
                    bullet1: io.element.android.wysiwyg.view.spans.UnorderedListSpan (22-29) fl=#17,
                    bullet2: io.element.android.wysiwyg.view.spans.UnorderedListSpan (30-37) fl=#17
                """.trimIndent()
            )
        )
    }

    @Test
    fun testLineBreaks() {
        val html = "Hello<br>world"
        val spanned = convertHtml(html)
        assertThat(
            spanned.dumpSpans(), equalTo(
                emptyList()
            )
        )
        assertThat(
            spanned.toString(), equalTo("Hello\nworld")
        )
    }

    @Test
    fun messageHtmlWithQuotesDoesNotAddExtraLineBreaks() {
        val html =
            "1.a<br />2. b<blockquote>3.c<br />4.d</blockquote>" +
                "5.e<br />6.f<blockquote>7. g<br />8. h</blockquote>9. i"
        val spanned = convertHtml(html, isEditor = false)

        assertThat(
            spanned.toString(),
            equalTo("1.a\n2. b\n3.c\n4.d\n5.e\n6.f\n7. g\n8. h\n9. i"),
        )
    }

    @Test
    fun testParagraphs() {
        val html = "<p>Hello</p><p>world</p>"
        val spanned = convertHtml(html)
        assertThat(
            spanned.dumpSpans(), equalTo(
                emptyList()
            )
        )
        assertThat(
            spanned.toString(), equalTo("Hello\nworld")
        )
    }

    @Test
    fun testHeadings() {
        val html = "<h1>One</h1><h2>Two</h2><h3>Three</h3><h4>Four</h4><h5>Five</h5><h6>Six</h6>"
        val spanned = convertHtml(html)
        assertThat(
            spanned.dumpSpans().joinToString(",\n"), equalTo(
                """
                    One: android.text.style.StyleSpan (0-3) fl=#17,
                    Two: android.text.style.StyleSpan (4-7) fl=#17,
                    Three: android.text.style.StyleSpan (8-13) fl=#17,
                    Four: android.text.style.StyleSpan (14-18) fl=#17,
                    Five: android.text.style.StyleSpan (19-23) fl=#17,
                    Six: android.text.style.StyleSpan (24-27) fl=#17
                """.trimIndent()
            )
        )
        assertThat(
            spanned.toString(), equalTo("One\nTwo\nThree\nFour\nFive\nSix")
        )
    }

    @Test
    fun testHeadingFollowedByTextKeepsItsOwnLine() {
        val html = """<h4><a href="https://element.io">Title</a></h4>submitted by someone"""
        val spanned = convertHtml(html, isEditor = false)
        assertThat(
            spanned.dumpSpans().joinToString(",\n"), equalTo(
                """
                    Title: io.element.android.wysiwyg.view.spans.LinkSpan (0-5) fl=#17,
                    Title: android.text.style.StyleSpan (0-5) fl=#17
                """.trimIndent()
            )
        )
        assertThat(
            spanned.toString(), equalTo("Title\nsubmitted by someone")
        )
    }

    @Test
    fun testEmptyParagraphs() {
        val html = "<p></p><p></p>"
        val spanned = convertHtml(html)
        assertThat(
            spanned.dumpSpans(), equalTo(
                listOf(
                    "\n: io.element.android.wysiwyg.view.spans.ExtraCharacterSpan (0-1) fl=#17",
                )
            )
        )
        assertThat(
            spanned.toString(), equalTo("\n$NBSP")
        )
    }

    @Test
    fun testLineBreakCanWorkWithParagraphs() {
        val html = "<p>Hello</p><br /><p>world</p>"
        val spanned = convertHtml(html)
        assertThat(
            spanned.dumpSpans(), equalTo(emptyList())
        )
        assertThat(
            spanned.toString(), equalTo("Hello\n\nworld")
        )
    }

    @Test
    fun testMentionDisplayWithCustomMentionDisplayHandler() {
        val html = """
            <a href="https://element.io">link</a>$NBSP
            <a href="https://matrix.to/#/@test:example.org" contenteditable="false">jonny</a>$NBSP@room
        """.trimIndent()
        val spanned = convertHtml(html, mentionDisplayHandler = object : MentionDisplayHandler {
            override fun resolveAtRoomMentionDisplay(): TextDisplay =
                TextDisplay.Pill

            override fun resolveMentionDisplay(text: String, url: String): TextDisplay =
                TextDisplay.Pill
        })
        assertThat(
            spanned.dumpSpans(), equalTo(
                listOf(
                    "link: io.element.android.wysiwyg.view.spans.LinkSpan (0-4) fl=#17",
                    "onny: io.element.android.wysiwyg.view.spans.ExtraCharacterSpan (6-10) fl=#33",
                    "jonny: io.element.android.wysiwyg.view.spans.PillSpan (5-10) fl=#17",
                    "@room: io.element.android.wysiwyg.view.spans.PillSpan (11-16) fl=#33",
                )
            )
        )
        assertThat(
            spanned.toString().replace(NBSP, ' '), equalTo("link jonny @room")
        )
    }

    @Test
    fun testMentionWithNoTextIsIgnored() {
        val html = """
            foo<a href="https://matrix.to/#/@test:example.org" contenteditable="false"></a>bar
        """.trimIndent()
        val spanned = convertHtml(html, mentionDisplayHandler = object : MentionDisplayHandler {
            override fun resolveAtRoomMentionDisplay(): TextDisplay =
                TextDisplay.Pill

            override fun resolveMentionDisplay(text: String, url: String): TextDisplay =
                TextDisplay.Pill
        })
        assertThat(
            spanned.dumpSpans(), not(contains("PillSpan"))
        )
        assertThat(
            spanned.toString(), equalTo("foobar")
        )
    }

    @Test
    fun testParagraphsAreTranslatedToSingleLineBreakWhenEditorModeIsEnabled() {
        val html = """
            <p>Hello</p><p>World!</p>
        """.trimIndent()
        val spanned = convertHtml(html, isEditor = true, mentionDisplayHandler = object : MentionDisplayHandler {
            override fun resolveAtRoomMentionDisplay(): TextDisplay =
                TextDisplay.Pill

            override fun resolveMentionDisplay(text: String, url: String): TextDisplay =
                TextDisplay.Pill
        })
        assertThat(
            spanned.toString(), equalTo("Hello\nWorld!")
        )
    }

    @Test
    fun testParagraphsAreTranslatedToDoubleLineBreakWhenEditorModeIsDisabled() {
        val html = """
            <p>Hello</p><p>World!</p>
        """.trimIndent()
        val spanned = convertHtml(html, isEditor = false, mentionDisplayHandler = object : MentionDisplayHandler {
            override fun resolveAtRoomMentionDisplay(): TextDisplay =
                TextDisplay.Pill

            override fun resolveMentionDisplay(text: String, url: String): TextDisplay =
                TextDisplay.Pill
        })
        assertThat(
            spanned.toString(), equalTo("Hello\n\nWorld!")
        )
    }

    @Test
    fun testLeadingLineBreakCharsInHtmlTextAreIgnored() {
        val html = "<p>First Line</p>\n<p>Line after Empty Line<br />\nThird Line</p>\n"
        val spanned = convertHtml(
            html = html,
            isEditor = false,
        )
        assertThat(
            spanned.toString(), equalTo("First Line\n\nLine after Empty Line\nThird Line")
        )
    }

    @Test
    fun testLineBreakCharsInMiddleOrEndOfHtmlTextAreConvertedToWhitespace() {
        val html = "<p>First Line\n</p><p>Line after Empty Line<br />Third\n\n\n\nWith more</p>"
        val spanned = convertHtml(
            html = html,
            isEditor = false,
        )
        assertThat(
            spanned.toString(),
            equalTo("First Line\n\nLine after Empty Line\nThird With more")
        )
    }

    @Test
    fun testMultipleLineBreaksWithNoBlockTags() {
        val html = "1<br/>2<br/>3<br/>4<br/><br/>5"
        val spanned = convertHtml(
            html = html,
            isEditor = false,
        )
        assertThat(
            spanned.toString(),
            equalTo("1\n2\n3\n4\n\n5")
        )
    }

    @Test
    fun testLineBreakNotAddedAfterStrikethroughOrCodeTags() {
        val htmlStrikethrough = "Testing <del>strikethrough</del>$NBSP"
        val spannedStrikeThrough = convertHtml(
            html = htmlStrikethrough,
            isEditor = false,
        )
        assertThat(
            spannedStrikeThrough.toString(),
            equalTo("Testing strikethrough$NBSP")
        )

        val htmlCode = "Testing <code>inline code</code>$NBSP"
        val spannedStrikeCode = convertHtml(
            html = htmlCode,
            isEditor = false,
        )
        assertThat(
            spannedStrikeCode.toString(),
            equalTo("Testing inline code$NBSP")
        )
    }

    @Test
    fun testNestedListDoesNotShiftTheNumberingOfTheOuterList() {
        val html = "<ol><li>one</li><li>two<ul><li>nested</li></ul></li><li>three</li></ol>"
        val spanned = convertHtml(html)

        val orders = spanned.getSpans(0, spanned.length, OrderedListSpan::class.java)
            .associate { spanned.substring(spanned.getSpanStart(it), spanned.getSpanEnd(it)) to it.order }
        assertThat(orders["one"], equalTo(1))
        assertThat(orders["two\nnested"], equalTo(2))
        assertThat(orders["three"], equalTo(3))
    }

    @Test
    fun testNestedOrderedListRestartsItsOwnNumbering() {
        val html = "<ol><li>one<ol><li>nested one</li><li>nested two</li></ol></li><li>two</li></ol>"
        val spanned = convertHtml(html)

        // Keyed by the text each span covers, since an item's span also covers its nested list
        val orders = spanned.getSpans(0, spanned.length, OrderedListSpan::class.java)
            .associate { spanned.substring(spanned.getSpanStart(it), spanned.getSpanEnd(it)) to it.order }
        assertThat(orders["one\nnested one\nnested two"], equalTo(1))
        assertThat(orders["two"], equalTo(2))
        assertThat(orders["nested one"], equalTo(1))
        assertThat(orders["nested two"], equalTo(2))
    }

    @Test
    fun testDivsAreParsedAsBlocks() {
        val spanned = convertHtml(
            html = "<div>First</div><div>Second</div>",
            isEditor = false,
        )

        assertThat(spanned.toString(), equalTo("First\n\nSecond"))
    }

    @Test
    fun testDetailsAndSummaryAreParsedAsBlocks() {
        val spanned = convertHtml(
            html = "<details><summary>Title</summary>Hidden body</details>",
            isEditor = false,
        )

        assertThat(spanned.toString(), equalTo("Title\nHidden body"))
        assertThat(
            spanned.dumpSpans(), equalTo(
                listOf("Title: android.text.style.StyleSpan (0-5) fl=#17")
            )
        )
    }

    @Test
    fun testDetailsKeepsItsTextAndStartsItsOwnBlock() {
        val spanned = convertHtml(
            html = "<p>Before</p><details><summary>Title</summary>Body</details>",
            isEditor = false,
        )

        assertThat(spanned.toString(), equalTo("Before\n\nTitle\nBody"))
    }

    private fun convertHtml(
        html: String,
        isEditor: Boolean = true,
        mentionDisplayHandler: MentionDisplayHandler? = null,
        styleConfig: StyleConfig = createFakeStyleConfig(),
    ): Spanned {
        val app = RuntimeEnvironment.getApplication()
        return HtmlToSpansParser(
            resourcesHelper = AndroidResourcesHelper(context = app),
            dom = HtmlToDomParser.document(html),
            styleConfig = styleConfig,
            mentionDisplayHandler = mentionDisplayHandler,
            isEditor = isEditor,
            isMention = { _, url ->
                url.startsWith("https://matrix.to/#/@")
            }
        ).convert()
    }
}
