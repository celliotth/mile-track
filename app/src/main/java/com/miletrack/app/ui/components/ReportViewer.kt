package com.miletrack.app.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.miletrack.app.domain.export.ReportFormat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Full-screen viewer for a report that was just saved, so it can be read without leaving the app.
 * PDFs are drawn page by page with the system PdfRenderer; CSVs show as a table.
 */
@Composable
fun ReportViewerDialog(
    title: String,
    format: ReportFormat,
    bytes: ByteArray,
    onShare: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Saved to your phone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Share") }
                }
                when (format) {
                    ReportFormat.PDF -> PdfPages(bytes)
                    ReportFormat.CSV -> CsvTable(bytes)
                }
            }
        }
    }
}

@Composable
private fun PdfPages(bytes: ByteArray) {
    val context = LocalContext.current
    val doc by produceState<PdfDoc?>(null, bytes) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(File(context.cacheDir, "reports").apply { mkdirs() }, "viewing.pdf")
                file.writeBytes(bytes)
                PdfDoc(PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)))
            }.getOrNull()
        }
    }
    DisposableEffect(doc) { onDispose { doc?.close() } }
    val pdf = doc
    if (pdf == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(pdf.pageCount) { index ->
            val page by produceState<Bitmap?>(null, pdf, index) { value = pdf.render(index, 1400) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(pdf.aspect(index))
                    .background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = page
                if (bmp == null) {
                    CircularProgressIndicator()
                } else {
                    Image(bmp.asImageBitmap(), contentDescription = "Page ${index + 1}", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** PdfRenderer allows one open page at a time, so pages are drawn one after another. */
private class PdfDoc(private val renderer: PdfRenderer) {
    private val lock = Mutex()
    private val aspects = (0 until renderer.pageCount).map { i ->
        renderer.openPage(i).use { it.width.toFloat() / it.height.coerceAtLeast(1) }
    }
    private var closed = false
    val pageCount get() = aspects.size
    fun aspect(index: Int) = aspects[index].takeIf { it > 0f } ?: 0.77f

    suspend fun render(index: Int, widthPx: Int): Bitmap? = lock.withLock {
        withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            runCatching {
                renderer.openPage(index).use { p ->
                    val height = (widthPx * p.height.toFloat() / p.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(AndroidColor.WHITE)
                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }.getOrNull()
        }
    }

    fun close() {
        closed = true
        runCatching { renderer.close() }
    }
}

@Composable
private fun CsvTable(bytes: ByteArray) {
    val rows = remember(bytes) { parseCsv(String(bytes, Charsets.UTF_8).removePrefix("﻿")) }
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("This report has no rows.") }
        return
    }
    val columns = rows.maxOf { it.size }
    val scroll = rememberScrollState()
    LazyColumn(
        contentPadding = PaddingValues(vertical = 8.dp),
        modifier = Modifier.fillMaxSize().horizontalScroll(scroll),
    ) {
        itemsIndexed(rows) { i, row ->
            Row(
                Modifier.background(
                    if (i == 0) MaterialTheme.colorScheme.surfaceVariant
                    else if (i % 2 == 0) MaterialTheme.colorScheme.surface
                    else Color.Transparent,
                ),
            ) {
                for (c in 0 until columns) {
                    Text(
                        row.getOrElse(c) { "" },
                        fontSize = 13.sp,
                        fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(150.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** Splits CSV text into rows of cells, honouring quoted cells with commas, quotes and line breaks. */
internal fun parseCsv(text: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        when {
            quoted && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
            ch == '"' -> quoted = !quoted
            !quoted && ch == ',' -> { row.add(cell.toString()); cell.clear() }
            !quoted && (ch == '\n' || ch == '\r') -> {
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                row.add(cell.toString()); cell.clear()
                if (row.any { it.isNotEmpty() }) rows.add(row)
                row = mutableListOf()
            }
            else -> cell.append(ch)
        }
        i++
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) {
        row.add(cell.toString())
        if (row.any { it.isNotEmpty() }) rows.add(row)
    }
    return rows
}
