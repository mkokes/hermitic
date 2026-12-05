package com.martronics.hermitic.feature.chat

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownContentParserTest {

    @Test
    fun parsesHeadingsListsBlockquotesTablesAndUnclosedStreamingCodeFences() {
        val md = """
            # Main Title
            ## Subtitle
            ### Detail

            Paragraph with **bold**, *italic*, `inline`, and [link](https://example.com).

            > Quoted insight
            > Second line

            - First item
            - Second item

            | Key | Value |
            | --- | --- |
            | mode | live |

            ```kotlin
            fun greet() = println("streaming")
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals(1, (blocks[0] as MarkdownBlock.Heading).level)
        assertEquals("Main Title", (blocks[0] as MarkdownBlock.Heading).text)

        assertTrue(blocks[1] is MarkdownBlock.Heading)
        assertEquals(2, (blocks[1] as MarkdownBlock.Heading).level)
        assertTrue(blocks[2] is MarkdownBlock.Heading)
        assertEquals(3, (blocks[2] as MarkdownBlock.Heading).level)

        assertTrue(blocks[3] is MarkdownBlock.Paragraph)
        val inline = buildInlineAnnotatedString(
            text = (blocks[3] as MarkdownBlock.Paragraph).text,
            primaryColor = Color.Yellow,
            codeBgColor = Color.DarkGray,
        )
        assertEquals("Paragraph with bold, italic, inline, and link.", inline.text)
        assertTrue(inline.getLinkAnnotations(0, inline.length).isNotEmpty())

        val quote = blocks[4] as MarkdownBlock.BlockQuote
        assertEquals(listOf("Quoted insight", "Second line"), quote.lines)

        val list = blocks[5] as MarkdownBlock.ListBlock
        assertEquals(2, list.items.size)
        assertEquals("•", list.items[0].marker)

        val table = blocks[6] as MarkdownBlock.TableBlock
        assertEquals(listOf("Key", "Value"), table.headers)
        assertEquals(listOf(listOf("mode", "live")), table.rows)

        val code = blocks[7] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("fun greet() = println(\"streaming\")", code.code)
    }

    @Test
    fun stripsUnsafeLinkSchemes() {
        val inline = buildInlineAnnotatedString(
            text = "[click](javascript:alert(1))",
            primaryColor = Color.Yellow,
            codeBgColor = Color.DarkGray,
        )
        assertEquals("click", inline.text)
        assertTrue(inline.getLinkAnnotations(0, inline.length).isEmpty())
    }
}