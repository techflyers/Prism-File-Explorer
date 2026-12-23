package com.techflyers.compose.file.explorer.screen.preferences.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MdText
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

private val changelogMarkdownParser: Parser by lazy {
    Parser.builder()
        .extensions(
            listOf(
                StrikethroughExtension.create(),
                TablesExtension.create(),
                TaskListItemsExtension.create(),
                AutolinkExtension.create()
            )
        )
        .build()
}

internal fun hasRenderableMarkdown(markdown: String): Boolean =
    markdown.isNotBlank()

@Composable
internal fun ChangelogMarkdown(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val document = remember(markdown) {
        changelogMarkdownParser.parse(markdown) as? Document
    } ?: return

    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val bodyColor = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        RenderBlockChildren(
            parent = document,
            listDepth = 0,
            linkColor = linkColor,
            codeBg = codeBg,
            bodyColor = bodyColor
        )
    }
}

@Composable
private fun RenderBlockChildren(
    parent: Node,
    listDepth: Int,
    linkColor: Color,
    codeBg: Color,
    bodyColor: Color
) {
    var child = parent.firstChild
    while (child != null) {
        when (child) {
            is Heading -> {
                val text = rememberInlineAnnotated(child, linkColor, codeBg)
                val style = when (child.level) {
                    1 -> MaterialTheme.typography.titleMedium
                    2 -> MaterialTheme.typography.titleSmall
                    else -> MaterialTheme.typography.bodyMedium
                }
                Text(
                    text = text,
                    style = style.copy(fontWeight = FontWeight.Bold),
                    color = if (child.level <= 2) linkColor else bodyColor,
                    modifier = Modifier.padding(top = if (child.level <= 2) 6.dp else 3.dp)
                )
            }
            is Paragraph -> {
                val text = rememberInlineAnnotated(child, linkColor, codeBg)
                if (text.isNotEmpty()) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = bodyColor
                    )
                }
            }
            is BulletList -> {
                RenderList(
                    list = child,
                    ordered = false,
                    startNumber = 1,
                    listDepth = listDepth,
                    linkColor = linkColor,
                    codeBg = codeBg,
                    bodyColor = bodyColor
                )
            }
            is OrderedList -> {
                RenderList(
                    list = child,
                    ordered = true,
                    startNumber = child.startNumber,
                    listDepth = listDepth,
                    linkColor = linkColor,
                    codeBg = codeBg,
                    bodyColor = bodyColor
                )
            }
            is FencedCodeBlock -> {
                CodeBlockSurface(child.literal.trimEnd('\n'))
            }
            is IndentedCodeBlock -> {
                CodeBlockSurface(child.literal.trimEnd('\n'))
            }
            is BlockQuote -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(linkColor.copy(alpha = 0.6f), RoundedCornerShape(2.dp))
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RenderBlockChildren(
                            parent = child,
                            listDepth = listDepth,
                            linkColor = linkColor,
                            codeBg = codeBg,
                            bodyColor = bodyColor.copy(alpha = 0.85f)
                        )
                    }
                }
            }
            is ThematicBreak -> {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }
            is TableBlock -> {
                RenderMarkdownTable(child, linkColor, codeBg, bodyColor)
            }
        }
        child = child.next
    }
}

@Composable
private fun RenderList(
    list: ListBlock,
    ordered: Boolean,
    startNumber: Int,
    listDepth: Int,
    linkColor: Color,
    codeBg: Color,
    bodyColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (listDepth * 12).dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        var idx = startNumber
        var item = list.firstChild
        while (item != null) {
            if (item is ListItem) {
                val taskMarker = findTaskListMarker(item)
                val marker = when {
                    taskMarker != null -> if (taskMarker.isChecked) "☑" else "☐"
                    ordered -> "$idx."
                    listDepth == 0 -> "•"
                    else -> "◦"
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = marker,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (taskMarker != null) linkColor else bodyColor,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        RenderBlockChildren(
                            parent = item,
                            listDepth = listDepth + 1,
                            linkColor = linkColor,
                            codeBg = codeBg,
                            bodyColor = bodyColor
                        )
                    }
                }
                idx++
            }
            item = item.next
        }
    }
}

@Composable
private fun CodeBlockSurface(code: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = code,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun RenderMarkdownTable(
    table: TableBlock,
    linkColor: Color,
    codeBg: Color,
    bodyColor: Color
) {
    val rows = remember(table) {
        buildList {
            var section = table.firstChild
            while (section != null) {
                val isHeader = section is TableHead
                if (section is TableHead || section is TableBody) {
                    var row = section.firstChild
                    while (row != null) {
                        if (row is TableRow) {
                            val cells = mutableListOf<TableCell>()
                            var cell = row.firstChild
                            while (cell != null) {
                                if (cell is TableCell) cells.add(cell)
                                cell = cell.next
                            }
                            add(isHeader to cells)
                        }
                        row = row.next
                    }
                }
                section = section.next
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        rows.forEach { (isHeader, cells) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                cells.forEach { cell ->
                    Text(
                        text = rememberInlineAnnotated(cell, linkColor, codeBg),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = bodyColor,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
            if (isHeader) HorizontalDivider()
        }
    }
}

private fun findTaskListMarker(item: ListItem): TaskListItemMarker? {
    var child = item.firstChild
    while (child != null) {
        if (child is TaskListItemMarker) return child
        child = child.next
    }
    return null
}

@Composable
private fun rememberInlineAnnotated(
    node: Node,
    linkColor: Color,
    codeBg: Color
): AnnotatedString = remember(node, linkColor, codeBg) {
    buildAnnotatedString {
        appendInlineChildren(node, linkColor, codeBg)
    }
}

private fun AnnotatedString.Builder.appendInlineChildren(
    parent: Node,
    linkColor: Color,
    codeBg: Color
) {
    var child = parent.firstChild
    while (child != null) {
        when (child) {
            is MdText -> append(child.literal)
            is Code -> {
                val start = length
                append(child.literal)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBg,
                        fontSize = 11.sp
                    ),
                    start,
                    length
                )
            }
            is StrongEmphasis -> {
                val start = length
                appendInlineChildren(child, linkColor, codeBg)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
            }
            is Emphasis -> {
                val start = length
                appendInlineChildren(child, linkColor, codeBg)
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
            }
            is Strikethrough -> {
                val start = length
                appendInlineChildren(child, linkColor, codeBg)
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, length)
            }
            is Link -> {
                val dest = child.destination.orEmpty()
                val linkStyles = TextLinkStyles(
                    style = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    )
                )
                val start = length
                if (dest.startsWith("http://", ignoreCase = true) ||
                    dest.startsWith("https://", ignoreCase = true)
                ) {
                    pushLink(LinkAnnotation.Url(dest, linkStyles))
                    appendInlineChildren(child, linkColor, codeBg)
                    pop()
                } else {
                    appendInlineChildren(child, linkColor, codeBg)
                    addStyle(SpanStyle(color = linkColor), start, length)
                }
            }
            is SoftLineBreak -> append(" ")
            is HardLineBreak -> append("\n")
            is TaskListItemMarker -> Unit
            else -> appendInlineChildren(child, linkColor, codeBg)
        }
        child = child.next
    }
}
