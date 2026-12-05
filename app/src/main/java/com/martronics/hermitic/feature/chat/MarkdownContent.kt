package com.martronics.hermitic.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val CodeContainerDark = Color(0xFF140E0A)
internal val CodeContainerLight = Color(0xFFEDE2D2)

internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
    data class BlockQuote(val lines: List<String>) : MarkdownBlock
    data class ListBlock(val ordered: Boolean, val items: List<MarkdownListItem>) : MarkdownBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

internal data class MarkdownListItem(
    val marker: String,
    val text: String,
)

@Composable
fun MarkdownContent(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> HeadingBlock(block = block, textColor = textColor)
                    is MarkdownBlock.Paragraph -> ParagraphBlock(text = block.text, textColor = textColor)
                    is MarkdownBlock.CodeBlock -> FencedCodeBlock(language = block.language, code = block.code)
                    is MarkdownBlock.BlockQuote -> BlockQuoteView(lines = block.lines)
                    is MarkdownBlock.ListBlock -> ListBlockView(items = block.items, textColor = textColor)
                    is MarkdownBlock.TableBlock -> TableBlockView(headers = block.headers, rows = block.rows, textColor = textColor)
                    MarkdownBlock.HorizontalRule -> HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeadingBlock(block: MarkdownBlock.Heading, textColor: Color) {
    val (style, bottomPad) = when (block.level) {
        1 -> MaterialTheme.typography.titleLarge.copy(
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
        ) to 8.dp
        2 -> MaterialTheme.typography.titleMedium.copy(
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
        ) to 6.dp
        else -> MaterialTheme.typography.titleSmall.copy(
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        ) to 4.dp
    }
    Text(
        text = rememberInlineAnnotatedString(block.text),
        style = style.copy(color = textColor),
        modifier = Modifier.padding(bottom = bottomPad),
    )
}

@Composable
private fun ParagraphBlock(text: String, textColor: Color) {
    Text(
        text = rememberInlineAnnotatedString(text),
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = textColor,
        ),
    )
}

@Composable
private fun FencedCodeBlock(
    language: String?,
    code: String,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val containerColor = if (isDark) CodeContainerDark else CodeContainerLight
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000L)
            copied = false
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DisableSelection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = language?.takeIf { it.isNotBlank() }?.uppercase() ?: "CODE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                            .clickable(role = Role.Button) {
                                clipboardManager.setText(AnnotatedString(code))
                                copied = true
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val tint = if (copied) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Icon(
                            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = if (copied) "Copied" else "Copy code",
                            tint = tint,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (copied) "Copied!" else "Copy",
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
            )

            Text(
                text = code,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun BlockQuoteView(lines: List<String>) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { line ->
                Text(
                    text = rememberInlineAnnotatedString(line),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ListBlockView(items: List<MarkdownListItem>, textColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = item.marker,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.padding(end = 6.dp),
                )
                Text(
                    text = rememberInlineAnnotatedString(item.text),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = textColor,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TableBlockView(
    headers: List<String>,
    rows: List<List<String>>,
    textColor: Color,
) {
    val columnCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (columnCount == 0) return

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Row {
                for (col in 0 until columnCount) {
                    val cell = headers.getOrElse(col) { "" }
                    Text(
                        text = rememberInlineAnnotatedString(cell),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                        ),
                        modifier = Modifier
                            .width(128.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            HorizontalDivider(
                thickness = 1.5.dp,
                color = MaterialTheme.colorScheme.outline,
            )
            rows.forEachIndexed { rowIdx, row ->
                Row {
                    for (col in 0 until columnCount) {
                        val cell = row.getOrElse(col) { "" }
                        Text(
                            text = rememberInlineAnnotatedString(cell),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = textColor,
                            ),
                            modifier = Modifier
                                .width(128.dp)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
                if (rowIdx < rows.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberInlineAnnotatedString(text: String): AnnotatedString {
    val primary = MaterialTheme.colorScheme.primary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val uriHandler = LocalUriHandler.current
    val linkListener = remember(uriHandler) {
        LinkInteractionListener { link ->
            val url = (link as? LinkAnnotation.Url)?.url.orEmpty()
            val scheme = url.substringBefore(':').lowercase()
            if (scheme == "http" || scheme == "https" || scheme == "mailto") {
                runCatching { uriHandler.openUri(url) }
            }
        }
    }
    return remember(text, primary, surfaceVariant, linkListener) {
        buildInlineAnnotatedString(
            text = text,
            primaryColor = primary,
            codeBgColor = surfaceVariant,
            linkListener = linkListener,
        )
    }
}

internal fun buildInlineAnnotatedString(
    text: String,
    primaryColor: Color,
    codeBgColor: Color,
    linkListener: LinkInteractionListener? = null,
): AnnotatedString = buildAnnotatedString {
    val inlineCodeStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = primaryColor,
        background = codeBgColor,
    )
    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = primaryColor,
            textDecoration = TextDecoration.Underline,
        ),
    )

    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]

        // Escaped markdown punctuation
        if (ch == '\\' && i + 1 < len && text[i + 1] in "\\`*_[](){}#+-!.|") {
            append(text[i + 1])
            i += 2
            continue
        }

        // Inline code: `code`
        if (ch == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                val startIdx = length
                append(text.substring(i + 1, end))
                addStyle(inlineCodeStyle, startIdx, length)
                i = end + 1
                continue
            }
        }

        // Markdown link: [label](url)
        if (ch == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                val closeParen = findClosingLinkParen(text, closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val label = text.substring(i + 1, closeBracket)
                    val url = text.substring(closeBracket + 2, closeParen).trim()
                    val scheme = url.substringBefore(':').lowercase()
                    if (scheme == "http" || scheme == "https" || scheme == "mailto") {
                        val startIdx = length
                        append(label)
                        addLink(
                            url = LinkAnnotation.Url(
                                url = url,
                                styles = linkStyle,
                                linkInteractionListener = linkListener,
                            ),
                            start = startIdx,
                            end = length,
                        )
                    } else {
                        append(label)
                    }
                    i = closeParen + 1
                    continue
                }
            }
        }

        // Bold + italic: ***text*** or ___text___
        if ((text.startsWith("***", i) || text.startsWith("___", i))) {
            val delim = text.substring(i, i + 3)
            val end = text.indexOf(delim, i + 3)
            if (end > i + 3) {
                val startIdx = length
                append(buildInlineAnnotatedString(text.substring(i + 3, end), primaryColor, codeBgColor, linkListener))
                addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic), startIdx, length)
                i = end + 3
                continue
            }
        }

        // Bold: **text** or __text__
        if ((text.startsWith("**", i) || text.startsWith("__", i))) {
            val delim = text.substring(i, i + 2)
            val end = text.indexOf(delim, i + 2)
            if (end > i + 2) {
                val startIdx = length
                append(buildInlineAnnotatedString(text.substring(i + 2, end), primaryColor, codeBgColor, linkListener))
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), startIdx, length)
                i = end + 2
                continue
            }
        }

        // Italic: *text* or _text_
        if ((ch == '*' || ch == '_') && (i + 1 < len && !text[i + 1].isWhitespace())) {
            val end = findClosingEmphasis(text, ch, i + 1)
            if (end > i + 1) {
                val startIdx = length
                append(buildInlineAnnotatedString(text.substring(i + 1, end), primaryColor, codeBgColor, linkListener))
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), startIdx, length)
                i = end + 1
                continue
            }
        }

        // Bare URL: https://... or http://...
        if ((text.startsWith("https://", i) || text.startsWith("http://", i)) &&
            (i == 0 || text[i - 1].isWhitespace() || text[i - 1] == '(')
        ) {
            var end = i
            while (end < len && !text[end].isWhitespace() && text[end] !in ")\"]'<>") {
                end++
            }
            val url = text.substring(i, end).trimEnd('.', ',', ';', ':')
            if (url.length > 8) {
                val startIdx = length
                append(url)
                addLink(
                    url = LinkAnnotation.Url(
                        url = url,
                        styles = linkStyle,
                        linkInteractionListener = linkListener,
                    ),
                    start = startIdx,
                    end = length,
                )
                i += url.length
                continue
            }
        }

        append(ch)
        i++
    }
}

private fun findClosingLinkParen(text: String, start: Int): Int {
    var depth = 1
    var idx = start
    while (idx < text.length) {
        when (text[idx]) {
            '(' -> depth++
            ')' -> {
                depth--
                if (depth == 0) return idx
            }
            '\n' -> return -1
        }
        idx++
    }
    return -1
}

private fun findClosingEmphasis(text: String, delim: Char, start: Int): Int {
    var idx = start
    while (idx < text.length) {
        if (text[idx] == '\\') {
            idx += 2
            continue
        }
        if (text[idx] == delim) {
            // Avoid matching inside snake_case words for '_'
            val prevOk = idx > start && !text[idx - 1].isWhitespace()
            val nextOk = delim == '*' || idx + 1 >= text.length || !text[idx + 1].isLetterOrDigit()
            if (prevOk && nextOk) return idx
        }
        idx++
    }
    return -1
}

internal fun parseMarkdownBlocks(markdown: String): List<MarkdownBlock> {
    if (markdown.isBlank()) return emptyList()
    val lines = markdown.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // Fenced code block (``` or ~~~); tolerates unclosed fence during streaming
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val fence = if (trimmed.startsWith("```")) "```" else "~~~"
            val language = trimmed.removePrefix(fence).trim().takeIf { it.isNotEmpty() }
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size && lines[i].trim().startsWith(fence)) {
                i++
            }
            blocks.add(MarkdownBlock.CodeBlock(language = language, code = codeLines.joinToString("\n")))
            continue
        }

        // Horizontal rule
        if (HR_REGEX.matches(trimmed)) {
            blocks.add(MarkdownBlock.HorizontalRule)
            i++
            continue
        }

        // Headings (#, ##, ###)
        val headingMatch = HEADING_REGEX.matchEntire(trimmed)
        if (headingMatch != null) {
            val level = headingMatch.groupValues[1].length.coerceIn(1, 3)
            val headingText = headingMatch.groupValues[2].trim()
            blocks.add(MarkdownBlock.Heading(level = level, text = headingText))
            i++
            continue
        }

        // Table (header pipe row + separator pipe row)
        if (isPipeRow(trimmed) && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim())) {
            val headers = splitTableRow(trimmed)
            i += 2
            val tableRows = mutableListOf<List<String>>()
            while (i < lines.size && isPipeRow(lines[i].trim())) {
                tableRows.add(splitTableRow(lines[i].trim()))
                i++
            }
            blocks.add(MarkdownBlock.TableBlock(headers = headers, rows = tableRows))
            continue
        }

        // Blockquote
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                i++
            }
            blocks.add(MarkdownBlock.BlockQuote(quoteLines))
            continue
        }

        // Unordered or ordered list
        if (UNORDERED_LIST_REGEX.matches(trimmed) || ORDERED_LIST_REGEX.matches(trimmed)) {
            val ordered = ORDERED_LIST_REGEX.matches(trimmed)
            val items = mutableListOf<MarkdownListItem>()
            while (i < lines.size) {
                val cur = lines[i].trim()
                val uMatch = UNORDERED_LIST_REGEX.matchEntire(cur)
                val oMatch = ORDERED_LIST_REGEX.matchEntire(cur)
                when {
                    uMatch != null -> {
                        items.add(MarkdownListItem(marker = "•", text = uMatch.groupValues[1].trim()))
                        i++
                    }
                    oMatch != null -> {
                        items.add(
                            MarkdownListItem(
                                marker = "${oMatch.groupValues[1]}.",
                                text = oMatch.groupValues[2].trim(),
                            ),
                        )
                        i++
                    }
                    else -> break
                }
            }
            blocks.add(MarkdownBlock.ListBlock(ordered = ordered, items = items))
            continue
        }

        // Paragraph: gather until blank line or block starter
        val paraLines = mutableListOf<String>()
        while (i < lines.size) {
            val curTrim = lines[i].trim()
            if (curTrim.isEmpty()) break
            if (paraLines.isNotEmpty() && (
                    curTrim.startsWith("```") ||
                        curTrim.startsWith("~~~") ||
                        HEADING_REGEX.matches(curTrim) ||
                        curTrim.startsWith(">") ||
                        HR_REGEX.matches(curTrim) ||
                        UNORDERED_LIST_REGEX.matches(curTrim) ||
                        ORDERED_LIST_REGEX.matches(curTrim)
                    )
            ) {
                break
            }
            paraLines.add(lines[i].trimEnd())
            i++
        }
        blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString("\n")))
    }

    return blocks
}

private fun isPipeRow(line: String): Boolean =
    line.contains('|') && line.trim('|').isNotBlank()

private fun isTableSeparator(line: String): Boolean {
    if (!line.contains('|')) return false
    val cells = splitTableRow(line)
    return cells.isNotEmpty() && cells.all { cell -> TABLE_SEP_CELL_REGEX.matches(cell.trim()) }
}

private fun splitTableRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.+)$")
private val UNORDERED_LIST_REGEX = Regex("^[-*+]\\s+(.+)$")
private val ORDERED_LIST_REGEX = Regex("^(\\d+)[.)]\\s+(.+)$")
private val HR_REGEX = Regex("^(?:-{3,}|\\*{3,}|_{3,})$")
private val TABLE_SEP_CELL_REGEX = Regex("^:?-{3,}:?$")