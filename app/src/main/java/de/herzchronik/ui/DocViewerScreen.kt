package de.herzchronik.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.herzchronik.R
import de.herzchronik.data.AppLocale

enum class DocType { README, PRIVACY, IMPRINT, LICENSE }

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val level: Int, val text: String) : MarkdownBlock
    data class CodeBlock(val code: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DocViewerScreen(
    docType: DocType,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val isGerman = remember(context) {
        AppLocale.activeLocale(context).language.equals("de", ignoreCase = true)
    }
    var showThirdParty by remember(docType) { mutableStateOf(false) }
    val assetName = when (docType) {
        DocType.README -> if (isGerman) "README.de.md" else "README.md"
        DocType.PRIVACY -> if (isGerman) "PRIVACY.de.md" else "PRIVACY.md"
        DocType.IMPRINT -> if (isGerman) "IMPRINT.de.md" else "IMPRINT.md"
        DocType.LICENSE -> if (showThirdParty) "NOTICE" else "LICENSE"
    }
    val rawContent = remember(assetName) {
        runCatching {
            context.assets.open(assetName).bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    val title = when (docType) {
        DocType.README -> stringResource(R.string.doc_readme_title)
        DocType.PRIVACY -> stringResource(R.string.doc_privacy_title)
        DocType.IMPRINT -> stringResource(R.string.doc_imprint_title)
        DocType.LICENSE -> stringResource(R.string.doc_license_title)
    }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (rawContent == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
            ) {
                Text(
                    stringResource(R.string.doc_load_error),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            return@Scaffold
        }

        SelectionContainer {
            when (docType) {
                DocType.README, DocType.PRIVACY, DocType.IMPRINT -> {
                    val blocks = remember(rawContent) { parseMarkdown(rawContent) }
                    val inlineCodeBg = MaterialTheme.colorScheme.surfaceContainerHighest
                    val linkColor = MaterialTheme.colorScheme.primary
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .consumeWindowInsets(padding),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(blocks) { _, block ->
                            when (block) {
                                is MarkdownBlock.Heading -> {
                                    val topPad = if (block.level == 1) 4.dp else 10.dp
                                    val style = when (block.level) {
                                        1 -> MaterialTheme.typography.headlineSmall
                                        2 -> MaterialTheme.typography.titleMedium
                                        else -> MaterialTheme.typography.titleSmall
                                    }
                                    val color = if (block.level <= 2) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                    Text(
                                        text = formatInlineMarkdown(block.text, inlineCodeBg, linkColor),
                                        style = style,
                                        fontWeight = FontWeight.Bold,
                                        color = color,
                                        modifier = Modifier.padding(top = topPad),
                                    )
                                }
                                is MarkdownBlock.Bullet -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = (block.level * 14).dp),
                                    ) {
                                        Text(
                                            text = if (block.level == 0) "•" else "◦",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = formatInlineMarkdown(block.text, inlineCodeBg, linkColor),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                is MarkdownBlock.CodeBlock -> {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        ),
                                    ) {
                                        Text(
                                            text = block.code,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.padding(12.dp),
                                        )
                                    }
                                }
                                is MarkdownBlock.Paragraph -> {
                                    Text(
                                        text = formatInlineMarkdown(block.text, inlineCodeBg, linkColor),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }
                DocType.LICENSE -> {
                    val paragraphs = remember(rawContent) {
                        rawContent
                            .replace("\r\n", "\n")
                            .split(Regex("\n\\s*\n"))
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .consumeWindowInsets(padding),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "license_tabs") {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilterChip(
                                    selected = !showThirdParty,
                                    onClick = { showThirdParty = false },
                                    label = { Text(stringResource(R.string.doc_license_tab_app)) },
                                )
                                FilterChip(
                                    selected = showThirdParty,
                                    onClick = { showThirdParty = true },
                                    label = { Text(stringResource(R.string.doc_license_tab_third_party)) },
                                )
                            }
                        }
                        if (!showThirdParty) {
                            item(key = "license_header") {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    ),
                                ) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text(
                                            stringResource(R.string.doc_license_header),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            stringResource(R.string.doc_license_copyright),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                        itemsIndexed(paragraphs) { _, para ->
                            Text(
                                text = para,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun parseMarkdown(markdown: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val lines = markdown.replace("\r\n", "\n").lines()
    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val trimmed = raw.trim()
        when {
            trimmed.isEmpty() -> i++
            // HTML-Kommentare (z. B. optionale Platzhalter) beim Rendern ausblenden
            trimmed.startsWith("<!--") -> {
                while (i < lines.size && !lines[i].contains("-->")) i++
                if (i < lines.size) i++
            }
            // HTML-/Bild-Blöcke (z. B. GitHub-README-Screenshots) im In-App-Viewer ausblenden
            trimmed.startsWith("<p") || trimmed.startsWith("<img") || trimmed.startsWith("</p") ||
                trimmed.startsWith("![") -> i++
            // Sprach-Umschalter-Zeile aus dem GitHub-Dokument ausblenden (App wählt Sprache automatisch)
            trimmed.contains(" | ") &&
                (trimmed.contains("README.") || trimmed.contains("PRIVACY.") || trimmed.contains("IMPRINT.")) -> i++
            trimmed.startsWith("```") -> {
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                result.add(MarkdownBlock.CodeBlock(codeLines.joinToString("\n").trimEnd()))
            }
            trimmed.startsWith("### ") -> {
                result.add(MarkdownBlock.Heading(3, trimmed.removePrefix("### ").trim()))
                i++
            }
            trimmed.startsWith("## ") -> {
                result.add(MarkdownBlock.Heading(2, trimmed.removePrefix("## ").trim()))
                i++
            }
            trimmed.startsWith("# ") -> {
                result.add(MarkdownBlock.Heading(1, trimmed.removePrefix("# ").trim()))
                i++
            }
            trimmed.startsWith("- ") -> {
                val indent = raw.takeWhile { it == ' ' }.length
                val level = if (indent >= 2) 1 else 0
                result.add(MarkdownBlock.Bullet(level, trimmed.removePrefix("- ").trim()))
                i++
            }
            else -> {
                val paraLines = mutableListOf<String>()
                while (i < lines.size) {
                    val t = lines[i].trim()
                    if (t.isEmpty() || t.startsWith("#") || t.startsWith("- ") ||
                        t.startsWith("```") || t.startsWith("<!--") ||
                        t.startsWith("<p") || t.startsWith("<img") ||
                        t.startsWith("</p") || t.startsWith("![")
                    ) break
                    paraLines.add(t)
                    i++
                }
                if (paraLines.isNotEmpty()) {
                    result.add(MarkdownBlock.Paragraph(paraLines.joinToString(" ")))
                }
            }
        }
    }
    return result
}

private fun formatInlineMarkdown(
    text: String,
    codeBackground: androidx.compose.ui.graphics.Color,
    linkColor: androidx.compose.ui.graphics.Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground))
                    append(" ${text.substring(i + 1, end)} ")
                    pop()
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '[' -> {
                val closeBracket = text.indexOf(']', i + 1)
                val closeParen = if (closeBracket > i && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                    text.indexOf(')', closeBracket + 2)
                } else {
                    -1
                }
                if (closeParen > closeBracket) {
                    pushStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium))
                    append(text.substring(i + 1, closeBracket))
                    pop()
                    i = closeParen + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}
