package com.epdf.reader
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction; import androidx.compose.ui.graphics.drawscope.rotate; import com.github.barteksc.pdfviewer.PDFView; import androidx.compose.foundation.horizontalScroll; import androidx.compose.foundation.rememberScrollState

import android.widget.Toast
import androidx.compose.foundation.gestures.detectDragGestures
import kotlinx.coroutines.delay
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import android.util.LruCache
import android.util.Xml
import android.webkit.WebView
import android.webkit.JavascriptInterface
import androidx.compose.runtime.rememberUpdatedState
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp; import androidx.compose.ui.unit.IntOffset; import androidx.compose.ui.unit.IntSize; import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile

private val BrandTeal = Color(0xFFD97706)
private val BrandTealLight = Color(0xFF14B8A6)
private val BrandTealSoft = Color(0xFFFEF3C7)
private val PdfAccent = Color(0xFF0F766E)
private val WordAccent = Color(0xFF1D4ED8)
private val ExcelAccent = Color(0xFF15803D)
private val SlideAccent = Color(0xFFD97706)
private val TextSlate = Color(0xFF64748B)
private val InkDark = Color(0xFF0F172A)
private val CanvasBg = Color(0xFFF6F8FB)

private enum class DocType(val label: String, val shortLabel: String) {
    PDF("PDF Belgesi", "PDF"),
    WORD("Word Belgesi", "DOC"),
    EXCEL("Excel Tablosu", "XLS"),
    SLIDE("Sunum", "PPT"),
    TEXT("Metin Belgesi", "TXT"),
    UNKNOWN("Belge", "FILE")
}

private enum class HomeFilter(val label: String) {
    ALL("Tümü"),
    PDF("PDF"),
    WORD("Word"),
    EXCEL("Excel"),
    SLIDE("Sunum"),
    FAVORITES("Favoriler")
}

private enum class ConverterAction(val title: String, val subtitle: String, val color: Color, val icon: ImageVector) {
    PDF_TO_WORD("PDF → Word", "Düzenlenebilir .docx", WordAccent, Icons.Default.Description),
    WORD_TO_PDF("Word → PDF", ".docx dosyasını PDF yap", PdfAccent, Icons.Default.PictureAsPdf),
    PPTX_TO_PDF("Sunum → PDF", ".pptx slaytlarını PDF yap", SlideAccent, Icons.Default.Slideshow),
    EXCEL_TO_PDF("Excel → PDF", ".xlsx/.csv tablosunu PDF yap", ExcelAccent, Icons.Default.TableChart),
    IMAGES_TO_PDF("Görsel → PDF", "Fotoğrafları tek PDF yap", Color(0xFF7C3AED), Icons.Default.Image),
    PDF_TO_IMAGES("PDF → PNG", "Sayfaları görsele çevir", Color(0xFFDB2777), Icons.Default.PhotoLibrary),
    MERGE_PDF("PDF Birleştir", "Çoklu PDF tek dosya", Color(0xFF0284C7), Icons.Default.CallMerge),
    SPLIT_PDF("PDF Böl", "Seçili sayfa aralığını ayır", Color(0xFFEA580C), Icons.Default.ContentCut),
    PDF_TO_TXT("PDF → Metin", "Tüm yazıyı .txt çıkar", TextSlate, Icons.Default.TextSnippet)
}

private data class RecentDoc(
    val localPath: String,
    val name: String,
    val type: DocType,
    val sizeBytes: Long,
    val lastOpenedMillis: Long,
    val isFavorite: Boolean = false
)

private data class PendingImport(
    val seq: Long,
    val directFile: File?,
    val pfd: ParcelFileDescriptor?,
    val stream: InputStream?,
    val displayName: String,
    val docType: DocType,
    val expectedSize: Long
)

private data class ExcelSheet(
    val name: String,
    val rows: List<List<String>>,
    val columnCount: Int
)

private data class ExcelWorkbook(
    val sheets: List<ExcelSheet>,
    val note: String? = null
)

class MainActivity : ComponentActivity() {
    private val pendingImportState = mutableStateOf<PendingImport?>(null)
    private var seqCounter = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { kotlinx.coroutines.delay(800); runCatching { PDFBoxResourceLoader.init(applicationContext) } }
        captureIncomingIntent(intent)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = BrandTeal,
                    onPrimary = Color.White,
                    primaryContainer = BrandTealSoft,
                    onPrimaryContainer = Color(0xFF78350F),
                    background = CanvasBg,
                    surface = Color.White,
                    onSurface = InkDark,
                    surfaceVariant = Color(0xFFF1F5F9)
                )
            ) {
                EPdfApp(
                    pendingImport = pendingImportState.value,
                    onPendingConsumed = { pendingImportState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingIntent(intent)
    }

    private fun captureIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val isSupported = intent.action == Intent.ACTION_VIEW ||
            intent.action == Intent.ACTION_SEND ||
            intent.action == Intent.ACTION_EDIT ||
            intent.data != null
        if (!isSupported) return
        @Suppress("DEPRECATION")
        val extraStream = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val uri: Uri? = intent.data
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: extraStream
        if (uri != null) {
            seqCounter++
            pendingImportState.value = captureUriDescriptor(this, uri, intent.type, seqCounter)
        }
    }
}

private fun captureUriDescriptor(context: Context, uri: Uri, fallbackMime: String? = null, seq: Long = System.nanoTime()): PendingImport? {
    var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Belge"
    var expectedSize = -1L


    if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
val f = File(uri.path!!)
if (f.exists() && f.canRead()) {
val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: fallbackMime
val docType = detectDocType(displayName, mime)
return PendingImport(seq, f, null, null, displayName, docType, f.length())
}
}
val stream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()
var cachedFile: File? = null
if (stream != null) {
val docsDir = File(context.cacheDir, "docs").apply { mkdirs() }
val tmpFile = File(docsDir, "miui_tmp_${seq}.tmp")
val copiedOk = runCatching {
stream.use { input -> tmpFile.outputStream().use { output -> expectedSize = input.copyTo(output) } }
tmpFile.exists() && tmpFile.length() > 0L
}.getOrDefault(false)
if (copiedOk) { cachedFile = tmpFile } else { runCatching { tmpFile.delete() } }
}
runCatching {
context.contentResolver.query(uri, null, null, null, null)?.use { c ->
val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
if (c.moveToFirst()) {
if (nIdx >= 0) c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
if (expectedSize <= 0L && sIdx >= 0 && !c.isNull(sIdx)) expectedSize = c.getLong(sIdx)
}
}
}
val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: fallbackMime
val docType = detectDocType(displayName, mime)
if (cachedFile != null) {
val docsDir = File(context.cacheDir, "docs").apply { mkdirs() }
val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\-ğüşöçıİĞÜŞÖÇ ]"), "_").take(80)
val finalFile = File(docsDir, "${seq}_$safeName")
val target = if (runCatching { cachedFile.renameTo(finalFile) }.getOrDefault(false)) finalFile else cachedFile
return PendingImport(seq, target, null, null, displayName, docType, target.length())
}
val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull() ?: runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.parcelFileDescriptor }.getOrNull() ?: return null
if (expectedSize <= 0L) expectedSize = pfd.statSize
return PendingImport(seq, null, pfd, null, displayName, docType, expectedSize)
}

private fun materializePendingImport(
    context: Context,
    pending: PendingImport,
    onProgress: (Long, Long) -> Unit
): RecentDoc? {
    if (pending.directFile != null) {
        return RecentDoc(pending.directFile.absolutePath, pending.displayName, pending.docType, pending.directFile.length(), System.currentTimeMillis())
    }

    val docsDir = File(context.cacheDir, "docs").apply { mkdirs() }
    val safeName = pending.displayName.replace(Regex("[^a-zA-Z0-9._\\-ğüşöçıİĞÜŞÖÇ ]"), "_").take(80)

    if (pending.expectedSize > 0L) {
        val existing = docsDir.listFiles()?.firstOrNull { it.name.endsWith("_$safeName") && it.length() == pending.expectedSize }
        if (existing != null) {
            runCatching { pending.stream?.close() }
            runCatching { pending.pfd?.close() }
            return RecentDoc(existing.absolutePath, pending.displayName, pending.docType, existing.length(), System.currentTimeMillis())
        }
    }

    pruneCacheDir(docsDir, maxTotalBytes = 750L * 1024L * 1024L)
    val destFile = File(docsDir, "${System.currentTimeMillis()}_$safeName")

    val ok = runCatching {
        val ins: InputStream = pending.stream ?: FileInputStream(pending.pfd!!.fileDescriptor)
        ins.use { input ->
            FileOutputStream(destFile).use { outs ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                var read = input.read(buf)
                while (read != -1) {
                    outs.write(buf, 0, read)
                    total += read
                    onProgress(total, pending.expectedSize)
                    read = input.read(buf)
                }
                outs.flush()
            }
        }
        runCatching { pending.pfd?.close() }
        true
    }.getOrDefault(false)

    if (!ok || !destFile.exists() || destFile.length() == 0L) {
        runCatching { destFile.delete() }
        return null
    }

    return RecentDoc(destFile.absolutePath, pending.displayName, pending.docType, destFile.length(), System.currentTimeMillis())
}

private fun pruneCacheDir(dir: File, maxTotalBytes: Long) {
    val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
    var total = files.sumOf { it.length() }
    for (f in files) {
        if (total <= maxTotalBytes) break
        total -= f.length()
        runCatching { f.delete() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EPdfApp(pendingImport: PendingImport?, onPendingConsumed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { RecentDocsStore(context) }
    var recentDocs by remember { mutableStateOf(store.load().filter { File(it.localPath).exists() }) }
    var activeDoc by remember { mutableStateOf<RecentDoc?>(null) }
    var currentTab by remember { mutableIntStateOf(0) } // 0 = Belgeler, 1 = Dönüştür
    var filter by remember { mutableStateOf(HomeFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var loadingLabel by remember { mutableStateOf<String?>(null) }
    var loadingProgress by remember { mutableFloatStateOf(-1f) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var convertedReadyDoc by remember { mutableStateOf<RecentDoc?>(null) }
    var activeConverter by remember { mutableStateOf<ConverterAction?>(null) }
    var splitTargetFile by remember { mutableStateOf<File?>(null) }
    var previewImageFile by remember { mutableStateOf<File?>(null) }
    var convertedFiles by remember { mutableStateOf(DocumentConverters.listConvertedFiles(context)) }
    var lastConvertedImages by remember { mutableStateOf<List<File>>(emptyList()) }

    fun registerAndOpen(doc: RecentDoc, openNow: Boolean = true) {
        val existingFav = recentDocs.find { it.name == doc.name && it.sizeBytes == doc.sizeBytes }?.isFavorite ?: false
        val updatedDoc = doc.copy(isFavorite = existingFav)
        val filtered = recentDocs.filterNot { it.localPath == updatedDoc.localPath || (it.name == updatedDoc.name && it.sizeBytes == updatedDoc.sizeBytes) }
        val updatedList = listOf(updatedDoc) + filtered
        recentDocs = updatedList
        store.save(updatedList)
        if (openNow) activeDoc = updatedDoc
    }

    fun startImport(pending: PendingImport) {
        scope.launch {
            loadingLabel = "${pending.displayName} açılıyor..."
            loadingProgress = -1f
            val doc = withContext(Dispatchers.IO) {
                materializePendingImport(context, pending) { done, total ->
                    if (total > 2 * 1024 * 1024) {
                        loadingProgress = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        loadingLabel = "${pending.displayName} (${formatFileSize(done)} / ${formatFileSize(total)})"
                    }
                }
            }
            loadingLabel = null
            loadingProgress = -1f
            if (doc != null) registerAndOpen(doc, openNow = true)
        }
    }

    var lastHandledSeq by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pendingImport?.seq) {
        val item = pendingImport ?: return@LaunchedEffect
        if (item.seq == lastHandledSeq) return@LaunchedEffect
        lastHandledSeq = item.seq
        scope.launch {
            loadingLabel = "${item.displayName} açılıyor..."
            loadingProgress = -1f
            statusMessage = null
            val doc = withContext(Dispatchers.IO) {
                materializePendingImport(context, item) { done, total ->
                    if (total > 0L) loadingProgress = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                }
            }
            loadingLabel = null
            loadingProgress = -1f
            onPendingConsumed()
            if (doc != null) {
                registerAndOpen(doc, openNow = true)
            } else {
                statusMessage = "Dosya açılamadı. Lütfen tekrar deneyin."
            }
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) captureUriDescriptor(context, uri)?.let { startImport(it) }
    }

    val singleConvertLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val action = activeConverter ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val pending = captureUriDescriptor(context, uri) ?: return@rememberLauncherForActivityResult
        scope.launch {
            loadingLabel = "${action.title} dönüştürülüyor..."
            loadingProgress = -1f
            statusMessage = null
            convertedReadyDoc = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val src = materializePendingImport(context, pending) { _, _ -> } ?: error("Dosya okunamadı")
                    val srcFile = File(src.localPath)
                    val outDir = DocumentConverters.getConvertedDir(context)
                    val base = src.name.substringBeforeLast('.')
                    when (action) {
                        ConverterAction.PDF_TO_WORD -> {
                            val out = DocumentConverters.pdfToDocx(srcFile, File(outDir, "${base}.docx"))
                            DocumentConverters.saveFileToDownloads(context, out, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                            RecentDoc(out.absolutePath, out.name, DocType.WORD, out.length(), System.currentTimeMillis()) to "Word (.docx) Downloads/ePDF klasörüne kaydedildi."
                        }
                        ConverterAction.WORD_TO_PDF -> {
                            val out = DocumentConverters.docxToPdf(srcFile, File(outDir, "${base}.pdf"))
                            DocumentConverters.saveFileToDownloads(context, out, "application/pdf")
                            RecentDoc(out.absolutePath, out.name, DocType.PDF, out.length(), System.currentTimeMillis()) to "PDF dosyası Downloads/ePDF klasörüne kaydedildi."
                        }
                        ConverterAction.PPTX_TO_PDF -> {
                            val out = DocumentConverters.pptxToPdf(srcFile, File(outDir, "${base}.pdf"))
                            DocumentConverters.saveFileToDownloads(context, out, "application/pdf")
                            RecentDoc(out.absolutePath, out.name, DocType.PDF, out.length(), System.currentTimeMillis()) to "Sunum PDF olarak Downloads/ePDF klasörüne kaydedildi."
                        }
                        ConverterAction.EXCEL_TO_PDF -> {
                            val out = DocumentConverters.excelToPdf(srcFile, src.name, File(outDir, "${base}.pdf"))
                            DocumentConverters.saveFileToDownloads(context, out, "application/pdf")
                            RecentDoc(out.absolutePath, out.name, DocType.PDF, out.length(), System.currentTimeMillis()) to "Excel tablosu PDF olarak Downloads/ePDF klasörüne kaydedildi."
                        }
                        ConverterAction.PDF_TO_IMAGES -> {
                            val files = DocumentConverters.pdfToImages(context, srcFile)
                            lastConvertedImages = files
                            convertedFiles = DocumentConverters.listConvertedFiles(context)
                            null to "${files.size} sayfa PNG olarak dönüştürüldü. Aşağıdan hemen açabilir veya paylaşabilirsiniz."
                        }
                        ConverterAction.PDF_TO_TXT -> {
                            val out = DocumentConverters.pdfToTextFile(srcFile, File(outDir, "${base}.txt"))
                            DocumentConverters.saveFileToDownloads(context, out, "text/plain")
                            RecentDoc(out.absolutePath, out.name, DocType.TEXT, out.length(), System.currentTimeMillis()) to "Metin (.txt) Downloads/ePDF klasörüne kaydedildi."
                        }
                        ConverterAction.SPLIT_PDF -> {
                            splitTargetFile = srcFile
                            null to null
                        }
                        else -> null to null
                    }
                }
            }
            loadingLabel = null
            result.onSuccess { (doc, msg) ->
                if (doc != null) { registerAndOpen(doc, openNow = false); convertedReadyDoc = doc; convertedFiles = DocumentConverters.listConvertedFiles(context) }
                if (msg != null) statusMessage = msg
            }.onFailure { err ->
                statusMessage = "Dönüştürme hatası: ${err.localizedMessage ?: "Desteklenmeyen dosya"}"
            }
        }
    }

    val multiConvertLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val action = activeConverter ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            loadingLabel = "${action.title} hazırlanıyor..."
            statusMessage = null; convertedReadyDoc = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val outDir = DocumentConverters.getConvertedDir(context)
                    when (action) {
                        ConverterAction.IMAGES_TO_PDF -> {
                            val out = DocumentConverters.imagesToPdf(context, uris, File(outDir, "Gorseller_${System.currentTimeMillis() % 10000}.pdf"))
                            DocumentConverters.saveFileToDownloads(context, out, "application/pdf")
                            RecentDoc(out.absolutePath, out.name, DocType.PDF, out.length(), System.currentTimeMillis()) to "${uris.size} görsel tek PDF olarak Downloads/ePDF klasörüne kaydedildi."
                        }
                        ConverterAction.MERGE_PDF -> {
                            val files = uris.mapNotNull { u -> captureUriDescriptor(context, u)?.let { materializePendingImport(context, it) { _, _ -> } }?.let { File(it.localPath) } }
                            if (files.size < 2) error("Birleştirmek için en az 2 PDF seçin.")
                            val out = DocumentConverters.mergePdfs(files, File(outDir, "Birlesik_${System.currentTimeMillis() % 10000}.pdf"))
                            DocumentConverters.saveFileToDownloads(context, out, "application/pdf")
                            RecentDoc(out.absolutePath, out.name, DocType.PDF, out.length(), System.currentTimeMillis()) to "${files.size} PDF birleştirilip Downloads/ePDF klasörüne kaydedildi."
                        }
                        else -> null to null
                    }
                }
            }
            loadingLabel = null
            result.onSuccess { (doc, msg) ->
                if (doc != null) { registerAndOpen(doc, openNow = false); convertedReadyDoc = doc; convertedFiles = DocumentConverters.listConvertedFiles(context) }
                if (msg != null) statusMessage = msg
            }.onFailure { statusMessage = "İşlem hatası: ${it.localizedMessage}" }
        }
    }

    fun shareDoc(doc: RecentDoc) {
        runCatching {
            val file = File(doc.localPath)
            val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Belgeyi Paylaş"))
        }
    }

    if (previewImageFile != null) {
        ImageViewerScreen(
            file = previewImageFile!!,
            onBack = { previewImageFile = null },
            onShare = { shareFile(context, previewImageFile!!, "image/png") }
        )
        return
    }

    var showEngineSettings by remember { mutableStateOf(false) }; var homePdfEngine by remember { mutableIntStateOf(EnginePrefs.getPdf(context)) }; var homePptxEngine by remember { mutableIntStateOf(EnginePrefs.getPptx(context)) }; var homeExcelEngine by remember { mutableIntStateOf(EnginePrefs.getExcel(context)) }; if (showEngineSettings) { EngineSettingsDialog(pdfEngine = homePdfEngine, pptxEngine = homePptxEngine, excelEngine = homeExcelEngine, onPdf = { homePdfEngine = it; EnginePrefs.setPdf(context, it) }, onPptx = { homePptxEngine = it; EnginePrefs.setPptx(context, it) }, onExcel = { homeExcelEngine = it; EnginePrefs.setExcel(context, it) }, onDismiss = { showEngineSettings = false }) }; val opened = activeDoc
    if (opened != null) {
        val file = File(opened.localPath)
        when (opened.type) {
            DocType.PDF -> PdfViewerScreen(file, opened.name, { activeDoc = null }, { shareDoc(opened) })
            DocType.EXCEL -> ExcelViewerScreen(file, opened.name, { activeDoc = null }, { shareDoc(opened) })
            DocType.SLIDE -> SlideViewerScreen(file, opened.name, { activeDoc = null }, { shareDoc(opened) })
            else -> WordViewerScreen(file, opened.name, { activeDoc = null }, { shareDoc(opened) })
        }
        return
    }

    val filteredDocs = remember(recentDocs, filter, searchQuery) {
        recentDocs.filter { doc ->
            val matchesFilter = when (filter) {
                HomeFilter.ALL -> true
                HomeFilter.PDF -> doc.type == DocType.PDF
                HomeFilter.WORD -> doc.type == DocType.WORD || doc.type == DocType.TEXT
                HomeFilter.EXCEL -> doc.type == DocType.EXCEL
                HomeFilter.SLIDE -> doc.type == DocType.SLIDE
                HomeFilter.FAVORITES -> doc.isFavorite
            }
            val matchesSearch = searchQuery.isBlank() || doc.name.contains(searchQuery.trim(), ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    Scaffold(
        containerColor = CanvasBg,
        topBar = {
            Surface(color = Color.White, shadowElevation = 1.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(BrandTeal, BrandTealLight))),
                        contentAlignment = Alignment.Center
                    ) { Text("ePDF", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Engin PDF", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = InkDark)
                        Text("Çevrimdışı Belge & Dönüştürme Stüdyosu", fontSize = 12.sp, color = TextSlate)
                    }
                    IconButton(onClick = { showEngineSettings = true }) { Icon(Icons.Default.Settings, contentDescription = "Motor Ayarları", tint = BrandTeal) }; Surface(shape = RoundedCornerShape(20.dp), color = BrandTealSoft) {
                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = BrandTeal, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Çevrimdışı", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = BrandTeal)
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 4.dp) {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Default.Folder, contentDescription = null) },
                    label = { Text("Belgeler", fontWeight = FontWeight.SemiBold) }
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Default.Transform, contentDescription = null) },
                    label = { Text("Dönüştür", fontWeight = FontWeight.SemiBold) }
                )
            }
        },
        floatingActionButton = {
            if (currentTab == 0) {
                ExtendedFloatingActionButton(
                    onClick = {
                        openDocLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/msword",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/vnd.ms-excel",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "application/vnd.ms-powerpoint",
                                "text/csv",
                                "text/plain"
                            )
                        )
                    },
                    containerColor = BrandTeal,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    icon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                    text = { Text("Belge Aç", fontWeight = FontWeight.SemiBold) }
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            if (loadingLabel != null) {
                Spacer(Modifier.height(10.dp))
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth().border(1.dp, BrandTealSoft, RoundedCornerShape(14.dp))) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(loadingLabel!!, style = MaterialTheme.typography.labelLarge, color = BrandTeal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        if (loadingProgress >= 0f) LinearProgressIndicator(progress = { loadingProgress }, modifier = Modifier.fillMaxWidth(), color = BrandTeal)
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = BrandTeal)
                    }
                }
            }

            if (statusMessage != null) {
                Spacer(Modifier.height(10.dp))
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5)), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(statusMessage!!, color = Color(0xFF065F46), fontSize = 13.sp, modifier = Modifier.weight(1f))
                        convertedReadyDoc?.let { d ->
                            TextButton(onClick = { activeDoc = d }) { Text("Aç", fontWeight = FontWeight.Bold, color = BrandTeal) }
                        }
                        IconButton(onClick = { statusMessage = null; convertedReadyDoc = null }) { Icon(Icons.Default.Close, contentDescription = "Kapat", tint = Color(0xFF065F46)) }
                    }
                }
            }

            if (currentTab == 0) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Belgelerde ara...", color = TextSlate) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSlate) },
                    trailingIcon = { if (searchQuery.isNotEmpty()) IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Close, contentDescription = "Temizle") } },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, focusedBorderColor = BrandTeal, unfocusedBorderColor = Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HomeFilter.entries) { item ->
                        FilterChip(
                            selected = filter == item,
                            onClick = { filter = item },
                            label = { Text(item.label) },
                            shape = RoundedCornerShape(12.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BrandTeal, selectedLabelColor = Color.White, containerColor = Color.White)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (filteredDocs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)).background(BrandTealSoft), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.AutoStories, contentDescription = null, tint = BrandTeal, modifier = Modifier.size(42.dp))
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(if (recentDocs.isEmpty()) "Belgeleriniz Burada Görünür" else "Eşleşen belge yok", fontWeight = FontWeight.Bold, color = InkDark)
                            Spacer(Modifier.height(4.dp))
                            Text("PDF, Word, Excel ve Sunum dosyalarınızı çevrimdışı açın.", fontSize = 13.sp, color = TextSlate)
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(filteredDocs, key = { it.localPath }) { doc ->
                            val badgeColor = when (doc.type) {
                                DocType.PDF -> PdfAccent; DocType.WORD -> WordAccent; DocType.EXCEL -> ExcelAccent; DocType.SLIDE -> SlideAccent; else -> TextSlate
                            }
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(16.dp)).clickable { activeDoc = doc }
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(badgeColor.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                        Text(doc.type.shortLabel, color = badgeColor, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = InkDark)
                                        Text("${doc.type.label} • ${formatFileSize(doc.sizeBytes)} • ${formatDate(doc.lastOpenedMillis)}", fontSize = 12.sp, color = TextSlate, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(onClick = {
                                        val next = recentDocs.map { if (it.localPath == doc.localPath) it.copy(isFavorite = !it.isFavorite) else it }
                                        recentDocs = next; store.save(next)
                                    }) { Icon(if (doc.isFavorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = "Favori", tint = if (doc.isFavorite) Color(0xFFF59E0B) else Color(0xFF94A3B8)) }
                                    IconButton(onClick = {
                                        if (doc.localPath.startsWith(context.cacheDir.absolutePath)) runCatching { File(doc.localPath).delete() }
                                        val next = recentDocs.filterNot { it.localPath == doc.localPath }
                                        recentDocs = next; store.save(next)
                                    }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Kaldır", tint = Color(0xFF94A3B8)) }
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(14.dp))
                Text("Çevrimdışı Belge Dönüştürücü", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = InkDark)
                Text("Tüm dönüştürmeler telefonunuzda, internetsiz yapılır ve Downloads/ePDF klasörüne kaydedilir.", fontSize = 12.sp, color = TextSlate)
                Spacer(Modifier.height(14.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(ConverterAction.entries) { action ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(16.dp))
                                .clickable {
                                    activeConverter = action
                                    when (action) {
                                        ConverterAction.PDF_TO_WORD, ConverterAction.PDF_TO_IMAGES, ConverterAction.SPLIT_PDF, ConverterAction.PDF_TO_TXT ->
                                            singleConvertLauncher.launch(arrayOf("application/pdf"))
                                        ConverterAction.WORD_TO_PDF ->
                                            singleConvertLauncher.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                                        ConverterAction.PPTX_TO_PDF ->
                                            singleConvertLauncher.launch(arrayOf("application/vnd.openxmlformats-officedocument.presentationml.presentation"))
                                        ConverterAction.EXCEL_TO_PDF ->
                                            singleConvertLauncher.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/csv"))
                                        ConverterAction.IMAGES_TO_PDF ->
                                            multiConvertLauncher.launch(arrayOf("image/*"))
                                        ConverterAction.MERGE_PDF ->
                                            multiConvertLauncher.launch(arrayOf("application/pdf"))
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(action.color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                                    Icon(action.icon, contentDescription = null, tint = action.color, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(action.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = InkDark)
                                Text(action.subtitle, fontSize = 11.5.sp, color = TextSlate, maxLines = 2)
                            }
                        }
                    }

                    if (lastConvertedImages.isNotEmpty()) {
                        item(span = { GridItemSpan(2) }) {
                            Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Text("Yeni Dönüştürülen Görseller", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = InkDark)
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(lastConvertedImages, key = { it.absolutePath }) { imgFile ->
                                        val thumb = remember(imgFile.absolutePath) {
                                            runCatching {
                                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                                BitmapFactory.decodeFile(imgFile.absolutePath, opts)
                                            }.getOrNull()
                                        }
                                        Card(
                                            shape = RoundedCornerShape(12.dp),
                                            colors = CardDefaults.cardColors(containerColor = Color.White),
                                            modifier = Modifier
                                                .width(120.dp)
                                                .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
                                                .clickable { previewImageFile = imgFile }
                                        ) {
                                            Column(modifier = Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                if (thumb != null) {
                                                    Image(
                                                        bitmap = thumb.asImageBitmap(),
                                                        contentDescription = imgFile.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(8.dp))
                                                    )
                                                } else {
                                                    Box(modifier = Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(8.dp)).background(BrandTealSoft), contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Default.Image, contentDescription = null, tint = BrandTeal)
                                                    }
                                                }
                                                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text(imgFile.name, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                    IconButton(onClick = { shareFile(context, imgFile, "image/png") }, modifier = Modifier.size(26.dp)) {
                                                        Icon(Icons.Default.Share, contentDescription = "Paylaş", tint = BrandTeal, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(span = { GridItemSpan(2) }) {
                        Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Dönüştürülen Dosyalar (Downloads/ePDF)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = InkDark)
                            if (convertedFiles.isEmpty()) {
                                Text("Henüz dönüştürülmüş dosya yok.", fontSize = 12.sp, color = TextSlate)
                            } else {
                                convertedFiles.forEach { f ->
                                    val isPng = f.extension.equals("png", ignoreCase = true) || f.extension.equals("jpg", ignoreCase = true) || f.extension.equals("jpeg", ignoreCase = true)
                                    val ext = f.extension.uppercase(Locale.ROOT).ifBlank { "DOSYA" }
                                    val mime = when (f.extension.lowercase(Locale.ROOT)) {
                                        "png" -> "image/png"
                                        "jpg", "jpeg" -> "image/jpeg"
                                        "pdf" -> "application/pdf"
                                        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                        "txt" -> "text/plain"
                                        else -> "*/*"
                                    }
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = Color.White),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (isPng) {
                                                    previewImageFile = f
                                                } else {
                                                    registerAndOpen(RecentDoc(f.absolutePath, f.name, detectDocType(f.name, null), f.length(), f.lastModified()), openNow = true)
                                                }
                                            }
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (isPng) {
                                                val thumb = remember(f.absolutePath) {
                                                    runCatching {
                                                        val opts = BitmapFactory.Options().apply { inSampleSize = 6 }
                                                        BitmapFactory.decodeFile(f.absolutePath, opts)
                                                    }.getOrNull()
                                                }
                                                if (thumb != null) {
                                                    Image(bitmap = thumb.asImageBitmap(), contentDescription = f.name, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                                                } else {
                                                    Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(BrandTealSoft), contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Default.Image, contentDescription = null, tint = BrandTeal, modifier = Modifier.size(20.dp))
                                                    }
                                                }
                                            } else {
                                                Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(BrandTealSoft), contentAlignment = Alignment.Center) {
                                                    Text(ext.take(4), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF78350F))
                                                }
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(f.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InkDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${formatFileSize(f.length())} • ${formatDate(f.lastModified())}", fontSize = 11.sp, color = TextSlate)
                                            }
                                            IconButton(onClick = { shareFile(context, f, mime) }) {
                                                Icon(Icons.Default.Share, contentDescription = "Paylaş", tint = BrandTeal)
                                            }
                                            IconButton(onClick = {
                                                f.delete()
                                                convertedFiles = DocumentConverters.listConvertedFiles(context)
                                                lastConvertedImages = lastConvertedImages.filterNot { it.absolutePath == f.absolutePath }
                                            }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Sil", tint = Color(0xFFDC2626))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    splitTargetFile?.let { srcFile ->
        var fromStr by remember { mutableStateOf("1") }
        var toStr by remember { mutableStateOf("2") }
        AlertDialog(
            onDismissRequest = { splitTargetFile = null },
            title = { Text("PDF Böl — Sayfa Aralığı") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fromStr, onValueChange = { fromStr = it.filter { c -> c.isDigit() } }, label = { Text("Başlangıç sayfası") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = toStr, onValueChange = { toStr = it.filter { c -> c.isDigit() } }, label = { Text("Bitiş sayfası") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val s = fromStr.toIntOrNull() ?: 1
                    val e = toStr.toIntOrNull() ?: s
                    splitTargetFile = null
                    scope.launch {
                        loadingLabel = "PDF bölünüyor ($s-$e)..."
                        val res = withContext(Dispatchers.IO) {
                            runCatching {
                                val outDir = DocumentConverters.getConvertedDir(context)
                                val out = DocumentConverters.splitPdf(srcFile, s, e, File(outDir, "${srcFile.nameWithoutExtension}_s${s}_${e}.pdf"))
                                DocumentConverters.saveFileToDownloads(context, out, "application/pdf")
                                RecentDoc(out.absolutePath, out.name, DocType.PDF, out.length(), System.currentTimeMillis())
                            }
                        }
                        loadingLabel = null
                        res.onSuccess { d ->
                            registerAndOpen(d, openNow = false)
                            convertedReadyDoc = d; convertedFiles = DocumentConverters.listConvertedFiles(context)
                            statusMessage = "Sayfa $s-$e ayrılıp Downloads/ePDF klasörüne kaydedildi."
                        }.onFailure { statusMessage = "Bölme hatası: ${it.localizedMessage}" }
                    }
                }) { Text("Böl ve Kaydet") }
            },
            dismissButton = { TextButton(onClick = { splitTargetFile = null }) { Text("İptal") } }
        )
    }
}

private fun findNearestWordIndex(words: List<PdfWordBox>, nx: Float, ny: Float): Int {
if (words.isEmpty()) return -1
val hit = words.indexOfFirst { w -> nx >= w.xFrac - 0.008f && nx <= w.xFrac + w.wFrac + 0.008f && ny >= w.yFrac - 0.008f && ny <= w.yFrac + w.hFrac + 0.008f }
if (hit >= 0) return hit
var bestIdx = 0
var bestDist = Float.MAX_VALUE
for (i in words.indices) {
val w = words[i]
val cx = w.xFrac + w.wFrac * 0.5f
val cy = w.yFrac + w.hFrac * 0.5f
val dx = nx - cx
val dy = (ny - cy) * 3f
val d = dx * dx + dy * dy
if (d < bestDist) { bestDist = d; bestIdx = i }
}
return bestIdx
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val ctx = LocalContext.current
    val listState = rememberLazyListState()
    var engine by remember(file.absolutePath) { mutableStateOf<PdfEngine?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
   var readingMode by remember { mutableIntStateOf(0) }; var pdfEngine by remember { mutableIntStateOf(EnginePrefs.getPdf(ctx)) }; var localPptxE by remember { mutableIntStateOf(EnginePrefs.getPptx(ctx)) }; var localExcelE by remember { mutableIntStateOf(EnginePrefs.getExcel(ctx)) }; var showEngineSettings by remember { mutableStateOf(false) }; var pdfViewRef by remember { mutableStateOf<PDFView?>(null) }; var pdfiumPage by remember { mutableIntStateOf(1) }; if (showEngineSettings) { EngineSettingsDialog(pdfEngine = pdfEngine, pptxEngine = localPptxE, excelEngine = localExcelE, onPdf = { pdfEngine = it; EnginePrefs.setPdf(ctx, it) }, onPptx = { localPptxE = it; EnginePrefs.setPptx(ctx, it) }, onExcel = { localExcelE = it; EnginePrefs.setExcel(ctx, it) }, onDismiss = { showEngineSettings = false }) }
var showSearchBar by remember { mutableStateOf(false) }
var searchQuery by remember { mutableStateOf("") }
var isSearching by remember { mutableStateOf(false) }; var searchProgress by remember { mutableStateOf("") }; val keyboardController = LocalSoftwareKeyboardController.current
var searchHits by remember { mutableStateOf<List<PdfEngine.SearchHit>>(emptyList()) }
var activeHitIdx by remember { mutableIntStateOf(-1) }
val eyeCareMatrix = remember { ColorMatrix(floatArrayOf(0.98f, 0f, 0f, 0f, 0f, 0f, 0.95f, 0f, 0f, 0f, 0f, 0f, 0.86f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var showJumpDialog by remember { mutableStateOf(false) }

    var selPageIdx by remember { mutableIntStateOf(-1) }
    var selWords by remember { mutableStateOf<List<PdfWordBox>>(emptyList()) }
    var selStart by remember { mutableIntStateOf(-1) }
    var selEnd by remember { mutableIntStateOf(-1) }

    fun clearSelection() {
        selPageIdx = -1
        selStart = -1
        selEnd = -1
    }

    fun buildSelectedText(): String {
        if (selWords.isEmpty() || selStart < 0 || selEnd < 0) return ""
        val a = minOf(selStart, selEnd).coerceIn(0, selWords.lastIndex)
        val b = maxOf(selStart, selEnd).coerceIn(0, selWords.lastIndex)
        val sb = StringBuilder()
        var lastLine = -1
        for (i in a..b) {
            val w = selWords[i]
            if (sb.isNotEmpty()) {
                sb.append(if (w.lineIndex != lastLine) "\n" else " ")
            }
            sb.append(w.text)
            lastLine = w.lineIndex
        }
        return sb.toString()
    }

    DisposableEffect(file.absolutePath) {
        try {
            val eng = PdfEngine(file)
            engine = eng
            pageCount = eng.pageCount
        } catch (e: Exception) {
            errorMsg = "PDF okunamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"
        }
        onDispose {
            runCatching { engine?.close() }
            engine = null
        }
    }

    val currentPage by remember { derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, maxOf(1, pageCount)) } }
    val invertMatrix = remember {
        ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
    }

    LaunchedEffect(engine, currentPage) {
        val eng = engine ?: return@LaunchedEffect
        delay(140)
        if (currentPage in 0 until eng.pageCount) {
            eng.renderPage(currentPage, targetWidthPx = 1080, highRes = false)
        }
        val prevIdx = currentPage - 2
        if (prevIdx in 0 until eng.pageCount) {
            eng.renderPage(prevIdx, targetWidthPx = 1080, highRes = false)
        }
    }
LaunchedEffect(engine, searchQuery, showSearchBar) {
val eng = engine
if (!showSearchBar || eng == null || searchQuery.trim().length < 2) {
if (searchQuery.trim().length < 2) { searchHits = emptyList(); activeHitIdx = -1; isSearching = false; searchProgress = "" }
return@LaunchedEffect
}
isSearching = true
delay(260)
searchHits = emptyList(); activeHitIdx = -1; searchProgress = "0/$pageCount"; val collected = mutableListOf<PdfEngine.SearchHit>(); val hits = eng.searchPages(searchQuery, startPageIndex = (currentPage - 1).coerceAtLeast(0), onProgress = { s, t -> scope.launch(Dispatchers.Main) { searchProgress = "$s/$t" } }, onHitFound = { hit -> collected.add(hit); val snapshot = collected.toList(); scope.launch(Dispatchers.Main) { searchHits = snapshot; if (activeHitIdx < 0) { activeHitIdx = 0; if (pdfEngine == 0) pdfViewRef?.jumpTo(hit.pageIndex, true) else listState.scrollToItem(hit.pageIndex) } } })
searchHits = hits
isSearching = false
if (hits.isNotEmpty()) {
activeHitIdx = 0
if (pdfEngine == 0) pdfViewRef?.jumpTo(hits[0].pageIndex, true) else listState.scrollToItem(hits[0].pageIndex)
} else {
activeHitIdx = -1
}
}
val searchBoxesByPage = remember(searchHits) { searchHits.associate { it.pageIndex to it.boxes } }
val activeHitPage = if (activeHitIdx in searchHits.indices) searchHits[activeHitIdx].pageIndex else -1
val activeHitBoxes = if (activeHitIdx in searchHits.indices) searchHits[activeHitIdx].boxes else emptyList()

    Scaffold(
        topBar = {
          Column {
              TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    Column {
                        Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        if (pageCount > 0) Text("PDF • $pageCount sayfa • ${(scale * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = BrandTeal)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
                actions = {
                   IconButton(onClick = { showSearchBar = !showSearchBar; if (!showSearchBar) { searchQuery = ""; searchHits = emptyList(); activeHitIdx = -1; isSearching = false } }) { Icon(Icons.Default.Search, contentDescription = "PDF içinde ara", tint = if (showSearchBar) BrandTeal else Color(0xFF1E293B)) }
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        scope.launch {
                            val txt = engine?.getPageFullText(currentPage - 1).orEmpty()
                            if (txt.isNotBlank()) {
                                clipboard.setText(AnnotatedString(txt))
                                Toast.makeText(ctx, "Sayfa $currentPage kopyalandı", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(ctx, "Bu sayfada seçilebilir metin yok (görsel sayfa olabilir)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) { Icon(Icons.Default.ContentCopy, contentDescription = "Metin Kopyala", tint = BrandTeal) }
                   IconButton(onClick = { readingMode = (readingMode + 1) % 3; val lbl = when (readingMode) { 1 -> "Göz Koruma Modu"; 2 -> "Gece Modu"; else -> "Normal Mod" }; Toast.makeText(ctx, lbl, Toast.LENGTH_SHORT).show() }) { Icon(when (readingMode) { 1 -> Icons.Default.Visibility; 2 -> Icons.Default.LightMode; else -> Icons.Default.DarkMode }, contentDescription = "Okuma Modu", tint = if (readingMode == 1) Color(0xFFB45309) else Color(0xFF1E293B)) }; IconButton(onClick = { showEngineSettings = true }) { Icon(Icons.Default.Settings, contentDescription = "Motor Ayarları", tint = BrandTeal) }
                    IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Paylaş") }
                }
            )
if (showSearchBar) {
Surface(color = Color.White, shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, placeholder = { Text("PDF içinde ara...") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide(); if (searchHits.isNotEmpty()) { val targetIdx = if (activeHitIdx in searchHits.indices) activeHitIdx else 0; activeHitIdx = targetIdx; scope.launch { listState.scrollToItem(searchHits[targetIdx].pageIndex) } } }), modifier = Modifier.weight(1f))
if (isSearching) { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = BrandTeal) }; if (isSearching && searchHits.isEmpty()) { Text(searchProgress.ifEmpty { "..." }, style = MaterialTheme.typography.labelSmall, color = BrandTeal, fontWeight = FontWeight.Bold) } else if (searchHits.isNotEmpty()) { Text("${activeHitIdx + 1}/${searchHits.size}", style = MaterialTheme.typography.labelSmall, color = BrandTeal, fontWeight = FontWeight.Bold) } else if (searchQuery.trim().length >= 2) { Text("Sonuç yok", style = MaterialTheme.typography.labelSmall, color = BrandTeal, fontWeight = FontWeight.Bold) }
IconButton(enabled = searchHits.isNotEmpty(), onClick = { if (searchHits.isNotEmpty()) { val prev = if (activeHitIdx <= 0) searchHits.lastIndex else activeHitIdx - 1; activeHitIdx = prev; if (pdfEngine == 0) pdfViewRef?.jumpTo(searchHits[prev].pageIndex, true) else scope.launch { listState.scrollToItem(searchHits[prev].pageIndex) } } }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Önceki") }
IconButton(enabled = searchHits.isNotEmpty(), onClick = { if (searchHits.isNotEmpty()) { val next = if (activeHitIdx >= searchHits.lastIndex) 0 else activeHitIdx + 1; activeHitIdx = next; if (pdfEngine == 0) pdfViewRef?.jumpTo(searchHits[next].pageIndex, true) else scope.launch { listState.scrollToItem(searchHits[next].pageIndex) } } }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Sonraki") }
IconButton(onClick = { showSearchBar = false; searchQuery = ""; searchHits = emptyList(); activeHitIdx = -1; isSearching = false }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, contentDescription = "Kapat") }
}
}
}
          }
          
        }
    ) { padding ->
        val screenWidthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val screenHeightPx = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(when (readingMode) { 1 -> Color(0xFFECE6D6); 2 -> Color(0xFF0F172A); else -> Color(0xFFE2E8F0) })
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val newScale = (scale * event.calculateZoom()).coerceIn(1f, 8.0f)
                                val pan = event.calculatePan()
                                scale = newScale
                                if (newScale > 1.02f) {
                                    val maxX = screenWidthPx * (newScale - 1f) * 0.55f
                                    val maxY = screenHeightPx * (newScale - 1f) * 0.45f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                } else { offsetX = 0f; offsetY = 0f }
                                event.changes.forEach { it.consume() }
                            } else if (pressedCount == 1 && scale > 1.05f && selPageIdx < 0) {
                                val pan = event.calculatePan()
                                val maxX = screenWidthPx * (scale - 1f) * 0.55f
                                val maxY = screenHeightPx * (scale - 1f) * 0.45f
                                if (kotlin.math.abs(pan.x) > 4f || kotlin.math.abs(pan.y) > 4f) {
                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                // consume pan movement
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                engine == null || pageCount == 0 -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center)); pdfEngine == 0 -> { AndroidView(modifier = Modifier.fillMaxSize(), factory = { c -> PDFView(c, null).apply { pdfViewRef = this; fromFile(file).enableSwipe(true).enableDoubletap(true).defaultPage((currentPage - 1).coerceAtLeast(0)).enableAntialiasing(true).spacing(8).nightMode(readingMode == 2).onPageChange { page, _ -> pdfiumPage = page + 1 }.load() } }, update = { pv -> pdfViewRef = pv; pv.setNightMode(readingMode == 2) }); Surface(onClick = { showJumpDialog = true }, shape = RoundedCornerShape(24.dp), color = BrandTeal, shadowElevation = 4.dp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) { Text("Sayfa $pdfiumPage / $pageCount", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) } }; pdfEngine == 2 -> { LazyColumn(state = listState, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) { items(count = pageCount, key = { it }) { pageIndex -> var pageTxt by remember(engine, pageIndex) { mutableStateOf("") }; LaunchedEffect(engine, pageIndex) { pageTxt = engine?.getPagePlainText(pageIndex).orEmpty() }; Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = if (readingMode == 2) Color(0xFF1E293B) else if (readingMode == 1) Color(0xFFFDF8EC) else Color.White), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp), modifier = Modifier.fillMaxWidth()) { Column(modifier = Modifier.padding(16.dp)) { Text("Sayfa ${pageIndex + 1}", style = MaterialTheme.typography.labelSmall, color = BrandTeal, fontWeight = FontWeight.Bold); Spacer(Modifier.height(6.dp)); SelectionContainer { Text(pageTxt.ifBlank { "(Bu sayfada metin bulunamadı)" }, fontSize = 15.sp, lineHeight = 23.sp, color = if (readingMode == 2) Color(0xFFE2E8F0) else InkDark) } } } } } }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 120.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; translationY = offsetY }
                    ) {
                        items(count = pageCount, key = { it }) { pageIndex ->
                            PdfPageCard(
                                engine = engine!!,
                                pageIndex = pageIndex,
                                zoomScale = scale, zoomOffsetX = offsetX, zoomOffsetY = offsetY, screenWidthPx = screenWidthPx.toFloat(), screenHeightPx = screenHeightPx.toFloat(), isCurrentPage = (pageIndex == currentPage - 1), readingMode = readingMode, searchHighlightBoxes = searchBoxesByPage[pageIndex].orEmpty(), activeSearchBoxes = if (activeHitPage == pageIndex) activeHitBoxes else emptyList(), isHdZoom = (scale > 1.15f && kotlin.math.abs(pageIndex - (currentPage - 1)) <= 1),
                                colorFilter = when (readingMode) { 1 -> ColorFilter.colorMatrix(eyeCareMatrix); 2 -> ColorFilter.colorMatrix(invertMatrix); else -> null },
                                isSelectionPage = (selPageIdx == pageIndex),
                                selWords = if (selPageIdx == pageIndex) selWords else emptyList(),
                                selStart = selStart,
                                selEnd = selEnd,
                                onLongPressWord = { nx, ny ->
                                    scope.launch {
                                        val words = engine?.getPageWords(pageIndex).orEmpty()
                                        if (words.isNotEmpty()) {
                                            val idx = findNearestWordIndex(words, nx, ny)
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selPageIdx = pageIndex
                                            selWords = words
                                            selStart = idx
                                            selEnd = idx
                                        } else {
                                            Toast.makeText(ctx, "Bu sayfada seçilebilir metin yok (görsel sayfa olabilir)", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onUpdateSelection = { s, e -> selStart = s; selEnd = e },
                                onClearSelection = { clearSelection() },
                                onDoubleTapZoom = {
                                    if (scale > 1.1f) { scale = 1f; offsetX = 0f; offsetY = 0f } else { scale = 2.3f }
                                }
                            )
                        }
                    }

                    FastScrollbar(listState = listState, itemCount = pageCount, labelPrefix = "Sayfa", modifier = Modifier.align(Alignment.CenterEnd))

                    Column(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (selPageIdx >= 0 && selStart >= 0 && selEnd >= 0 && selWords.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.White,
                                shadowElevation = 10.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    TextButton(onClick = {
                                        clipboard.setText(AnnotatedString(buildSelectedText()))
                                        Toast.makeText(ctx, "Metin kopyalandı", Toast.LENGTH_SHORT).show()
                                        clearSelection()
                                    }) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Color(0xFF2563EB), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Metni kopyala", color = Color(0xFF2563EB), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                    TextButton(onClick = { selStart = 0; selEnd = selWords.lastIndex }) {
                                        Text("Tümünü seç", color = Color(0xFF1E293B), fontSize = 13.sp)
                                    }
                                    IconButton(onClick = {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, buildSelectedText())
                                        }
                                        runCatching { ctx.startActivity(Intent.createChooser(shareIntent, "Metni paylaş")) }
                                    }) {
                                        Icon(Icons.Default.Share, contentDescription = "Paylaş", tint = Color(0xFF1E293B), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { clearSelection() }) {
                                        Icon(Icons.Default.Close, contentDescription = "Kapat", tint = Color(0xFF64748B), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(24.dp), color = Color(0xF2FFFFFF), shadowElevation = 4.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { scale = (scale - 0.4f).coerceAtLeast(1f); if (scale <= 1.02f) { offsetX = 0f; offsetY = 0f } }, modifier = Modifier.size(38.dp)) {
                                        Icon(Icons.Default.Remove, contentDescription = "Küçült", tint = BrandTeal)
                                    }
                                    Text("${(scale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable { scale = 1f; offsetX = 0f; offsetY = 0f }.padding(horizontal = 4.dp))
                                    IconButton(onClick = { scale = (scale + 0.4f).coerceAtMost(8.0f) }, modifier = Modifier.size(38.dp)) {
                                        Icon(Icons.Default.Add, contentDescription = "Büyüt", tint = BrandTeal)
                                    }
                                }
                            }
                            Surface(onClick = { showJumpDialog = true }, shape = RoundedCornerShape(24.dp), color = BrandTeal, shadowElevation = 4.dp) {
                                Text("Sayfa $currentPage / $pageCount", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpDialog && pageCount > 0) {
        var input by remember { mutableStateOf(currentPage.toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Sayfaya Git") },
            text = { OutlinedTextField(value = input, onValueChange = { input = it.filter { c -> c.isDigit() } }, label = { Text("Sayfa (1 - $pageCount)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = {
                TextButton(onClick = {
                    input.toIntOrNull()?.coerceIn(1, pageCount)?.let { t -> scope.launch { listState.scrollToItem(t - 1) } }
                    showJumpDialog = false
                }) { Text("Git") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("İptal") } }
        )
    }
}

@Composable
private fun PdfPageCard(
    engine: PdfEngine,
    pageIndex: Int,
    isHdZoom: Boolean,
zoomScale: Float = 1f, zoomOffsetX: Float = 0f, zoomOffsetY: Float = 0f, screenWidthPx: Float = 1080f, screenHeightPx: Float = 2400f, isCurrentPage: Boolean = false,
readingMode: Int = 0,
searchHighlightBoxes: List<PdfWordBox> = emptyList(),
activeSearchBoxes: List<PdfWordBox> = emptyList(),
    
    colorFilter: ColorFilter?,
    isSelectionPage: Boolean,
    selWords: List<PdfWordBox>,
    selStart: Int,
    selEnd: Int,
    onLongPressWord: (Float, Float) -> Unit,
    onUpdateSelection: (Int, Int) -> Unit,
    onClearSelection: () -> Unit,
    onDoubleTapZoom: () -> Unit
) {
    var bitmap by remember(pageIndex, isHdZoom) { mutableStateOf<Bitmap?>(null) }; var tileBitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }; var tileRect by remember(pageIndex) { mutableStateOf<FloatArray?>(null) }; LaunchedEffect(pageIndex, zoomScale, zoomOffsetX, zoomOffsetY, isCurrentPage) { if (zoomScale > 1.75f && isCurrentPage) { delay(110); val sw = screenWidthPx.coerceAtLeast(1f); val sh = screenHeightPx.coerceAtLeast(1f); val visW = (1f / zoomScale).coerceIn(0.08f, 1f); val visH = (sh / (sw * zoomScale * engine.defaultAspectRatio.coerceAtLeast(0.5f))).coerceIn(0.08f, 1f); val padX = visW * 0.12f; val padY = visH * 0.12f; val cx = (0.5f - (zoomOffsetX / (sw * zoomScale))).coerceIn(0f, 1f); val cy = (0.5f - (zoomOffsetY / (sh * zoomScale))).coerceIn(0f, 1f); val leftFrac = (cx - visW * 0.5f - padX).coerceIn(0f, 0.92f); val topFrac = (cy - visH * 0.5f - padY).coerceIn(0f, 0.92f); val wFrac = (visW + padX * 2f).coerceIn(0.08f, 1f - leftFrac); val hFrac = (visH + padY * 2f).coerceIn(0.08f, 1f - topFrac); val tb = engine.renderZoomTile(pageIndex, 1280, 1600, leftFrac, topFrac, wFrac, hFrac); if (tb != null) { tileBitmap = tb; tileRect = floatArrayOf(leftFrac, topFrac, wFrac, hFrac) } } else { tileBitmap = null; tileRect = null } }
    val latestWords by rememberUpdatedState(selWords)
    val latestStart by rememberUpdatedState(selStart)
    val latestEnd by rememberUpdatedState(selEnd)
    val latestOnUpdate by rememberUpdatedState(onUpdateSelection)
    val latestOnClear by rememberUpdatedState(onClearSelection)
val safeScale = zoomScale.coerceAtLeast(1f)
val latestZoomScale by rememberUpdatedState(safeScale)
val latestIsSelPage by rememberUpdatedState(isSelectionPage)
val haptic = LocalHapticFeedback.current
    

    LaunchedEffect(pageIndex, isHdZoom) {
        bitmap = engine.renderPage(
            pageIndex = pageIndex,
            targetWidthPx = if (isHdZoom) 3200 else 1800,
            highRes = isHdZoom
        )
    }

    Card(
        shape = RoundedCornerShape(6.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (bitmap == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(engine.defaultAspectRatio)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(strokeWidth = 2.5.dp)
            }
        } else {
            val baseModifier = Modifier
                .fillMaxWidth()
                .pointerInput(pageIndex, engine) {
                    detectTapGestures(
                        onDoubleTap = { onDoubleTapZoom() },
                        onLongPress = { pos ->
                            onLongPressWord(
                                (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            )
                        },
                        onTap = { if (latestIsSelPage) latestOnClear() }
                    )
                }
            val dragModifier = if (isSelectionPage) {
                baseModifier.pointerInput(pageIndex, engine) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val words = latestWords
                        val sIdx = latestStart
                        val eIdx = latestEnd
                        if (words.isEmpty() || sIdx < 0 || eIdx < 0) return@awaitEachGesture
                        val a = minOf(sIdx, eIdx).coerceIn(0, words.lastIndex)
                        val b = maxOf(sIdx, eIdx).coerceIn(0, words.lastIndex)
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val sx = words[a].xFrac * w
                        val sy = (words[a].yFrac + words[a].hFrac) * h + (12.dp / latestZoomScale).toPx()
                        val ex = (words[b].xFrac + words[b].wFrac) * w
                        val ey = (words[b].yFrac + words[b].hFrac) * h + (12.dp / latestZoomScale).toPx()
                        val dsx = down.position.x - sx
                        val dsy = down.position.y - sy
                        val dex = down.position.x - ex
                        val dey = down.position.y - ey
                        val dStart = dsx * dsx + dsy * dsy
                        val dEnd = dex * dex + dey * dey
                        val touchR = (44.dp / latestZoomScale).toPx(); val maxDist = touchR * touchR
                        val dragHandle = when {
                            dStart <= maxDist && dStart <= dEnd -> 1
                            dEnd <= maxDist -> 2
                            else -> 0
                        }
                        if (dragHandle == 0) return@awaitEachGesture
                        down.consume()
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change != null && change.pressed) {
                                change.consume()
                                val pos = change.position
                                val nx = (pos.x / w).coerceIn(0f, 1f)
                                val ny = ((pos.y - (12.dp / latestZoomScale).toPx()) / h).coerceIn(0f, 1f)
                                val hit = findNearestWordIndex(latestWords, nx, ny)
                                if (hit >= 0) {
                                    if (dragHandle == 1) {
                                        if (hit != latestStart) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); latestOnUpdate(hit, latestEnd) }
                                    } else {
                                        if (hit != latestEnd) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); latestOnUpdate(latestStart, hit) }
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
            } else {
                baseModifier
            }

            Box(modifier = dragModifier) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = "Sayfa ${pageIndex + 1}",
                    contentScale = ContentScale.FillWidth,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxWidth()
                )
                Canvas(modifier = Modifier.matchParentSize()) {
                    val tb = tileBitmap; val tr = tileRect; if (tb != null && tr != null && zoomScale > 1.75f && isCurrentPage) { drawImage(image = tb.asImageBitmap(), dstOffset = IntOffset((tr[0] * size.width).toInt(), (tr[1] * size.height).toInt()), dstSize = IntSize((tr[2] * size.width).toInt().coerceAtLeast(1), (tr[3] * size.height).toInt().coerceAtLeast(1)), colorFilter = colorFilter) }; for (b in searchHighlightBoxes) { drawRect(color = Color(0x66FACC15), topLeft = Offset(b.xFrac * size.width, b.yFrac * size.height), size = Size(b.wFrac * size.width, b.hFrac * size.height)) }
for (b in activeSearchBoxes) { drawRect(color = Color(0x99F59E0B), topLeft = Offset(b.xFrac * size.width, b.yFrac * size.height), size = Size(b.wFrac * size.width, b.hFrac * size.height)) }
                    if (isSelectionPage && selStart >= 0 && selEnd >= 0 && selWords.isNotEmpty()) {
                        val a = minOf(selStart, selEnd).coerceIn(0, selWords.lastIndex)
                        val b = maxOf(selStart, selEnd).coerceIn(0, selWords.lastIndex)
                        for (i in a..b) {
                            val w = selWords[i]
                            drawRect(
                                color = Color(0x5538BDF8),
                                topLeft = Offset(w.xFrac * size.width, w.yFrac * size.height),
                                size = Size(w.wFrac * size.width, w.hFrac * size.height)
                            )
                        }
                        val handleColor = Color(0xFF2563EB)
                        val dropRadius = (8.5.dp / safeScale).toPx()
                        val dropTipOffset = (12.dp / safeScale).toPx()
                        val stemWidth = (2.dp / safeScale).toPx()
                        val outlineWidth = (1.5.dp / safeScale).toPx()

                        fun drawTeardropHandle(x: Float, yTop: Float, yBottom: Float) {
                            drawLine(color = handleColor, start = Offset(x, yTop), end = Offset(x, yBottom), strokeWidth = stemWidth)
                            val tipY = yBottom
                            val centerY = yBottom + dropTipOffset
                            val path = Path().apply {
                                moveTo(x, tipY)
                                cubicTo(x + dropRadius * 0.9f, tipY + dropTipOffset * 0.45f, x + dropRadius, centerY - dropRadius * 0.25f, x + dropRadius, centerY)
                                cubicTo(x + dropRadius, centerY + dropRadius * 0.58f, x + dropRadius * 0.55f, centerY + dropRadius, x, centerY + dropRadius)
                                cubicTo(x - dropRadius * 0.55f, centerY + dropRadius, x - dropRadius, centerY + dropRadius * 0.58f, x - dropRadius, centerY)
                                cubicTo(x - dropRadius, centerY - dropRadius * 0.25f, x - dropRadius * 0.9f, tipY + dropTipOffset * 0.45f, x, tipY)
                                close()
                            }
                            drawPath(path = path, color = handleColor)
                            drawPath(path = path, color = Color.White, style = Stroke(width = outlineWidth))
                        }

                        val sw = selWords[a]
                        drawTeardropHandle(x = sw.xFrac * size.width, yTop = sw.yFrac * size.height, yBottom = (sw.yFrac + sw.hFrac) * size.height)
                        val ew = selWords[b]
                        drawTeardropHandle(x = (ew.xFrac + ew.wFrac) * size.width, yTop = ew.yFrac * size.height, yBottom = (ew.yFrac + ew.hFrac) * size.height)
                    }
                }
            }
        }
    }
}



@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlideViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var zipFile by remember { mutableStateOf<ZipFile?>(null) }
    var slideNums by remember { mutableStateOf<List<Int>>(emptyList()) }
    var slideSize by remember { mutableStateOf(12192000L to 6858000L) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var showJumpDialog by remember { mutableStateOf(false) }

    val ctx = LocalContext.current; var pptxEngine by remember { mutableIntStateOf(EnginePrefs.getPptx(ctx)) }; var localPdfE by remember { mutableIntStateOf(EnginePrefs.getPdf(ctx)) }; var localExcelE by remember { mutableIntStateOf(EnginePrefs.getExcel(ctx)) }; var showEngineSettings by remember { mutableStateOf(false) }; if (showEngineSettings) { EngineSettingsDialog(pdfEngine = localPdfE, pptxEngine = pptxEngine, excelEngine = localExcelE, onPdf = { localPdfE = it; EnginePrefs.setPdf(ctx, it) }, onPptx = { pptxEngine = it; EnginePrefs.setPptx(ctx, it) }, onExcel = { localExcelE = it; EnginePrefs.setExcel(ctx, it) }, onDismiss = { showEngineSettings = false }) }; val slideCache = remember(file.absolutePath) { LruCache<Int, PositionedSlide>(8) }

    DisposableEffect(file.absolutePath) {
        if (!fileName.lowercase().endsWith(".pptx")) {
            errorMsg = "Eski .ppt formatı desteklenmiyor. Lütfen dosyayı .pptx olarak kaydedin."
        } else {
            try {
                val zf = ZipFile(file)
                zipFile = zf
                slideSize = PptxCanvasEngine.readSlideSize(zf)
                val nums = mutableListOf<Int>()
                val entries = zf.entries()
                val rx = Regex("ppt/slides/slide(\\d+)\\.xml", RegexOption.IGNORE_CASE)
                while (entries.hasMoreElements()) {
                    rx.matchEntire(entries.nextElement().name)?.let { nums.add(it.groupValues[1].toInt()) }
                }
                slideNums = nums.sorted()
                if (slideNums.isEmpty()) errorMsg = "Bu sunumda slayt bulunamadı."
            } catch (e: Exception) {
                errorMsg = "Sunum açılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"
            }
        }
        onDispose { slideCache.evictAll(); runCatching { zipFile?.close() } }
    }

    val currentSlide by remember { derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, maxOf(1, slideNums.size)) } }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    Column {
                        Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(if (slideNums.isNotEmpty()) "Sunum • ${slideNums.size} slayt • Gerçek Ölçek" else "Sunum", style = MaterialTheme.typography.labelSmall, color = SlideAccent)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
                actions = { IconButton(onClick = { showEngineSettings = true }) { Icon(Icons.Default.Settings, contentDescription = "Motor Ayarları", tint = SlideAccent) }; IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Paylaş") } }
            )
        }
    ) { padding ->
        val screenWidthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFFDDE3EA))
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        if (scale > 1.1f) { scale = 1f; offsetX = 0f; offsetY = 0f } else { scale = 2.1f }
                    })
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val cnt = event.changes.count { it.pressed }
                            if (cnt >= 2) {
                                val newScale = (scale * event.calculateZoom()).coerceIn(1f, 4.0f)
                                val pan = event.calculatePan()
                                scale = newScale
                                if (newScale > 1.02f) {
                                    val maxX = screenWidthPx * (newScale - 1f) * 0.55f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + pan.y).coerceIn(-350f * newScale, 350f * newScale)
                                } else { offsetX = 0f; offsetY = 0f }
                                event.changes.forEach { it.consume() }
                            } else if (cnt == 1 && scale > 1.05f) {
                                val pan = event.calculatePan()
                                val maxX = screenWidthPx * (scale - 1f) * 0.55f
                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                if (kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 0.8f) event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                slideNums.isEmpty() -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                pptxEngine == 1 -> { var deckHtml by remember(file.absolutePath) { mutableStateOf<String?>(null) }; LaunchedEffect(file.absolutePath) { deckHtml = withContext(Dispatchers.IO) { PptxCanvasEngine.renderDeckToHtml(file) } }; if (deckHtml == null) { CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = SlideAccent) } else { AndroidView(modifier = Modifier.fillMaxSize(), factory = { c -> WebView(c).apply { settings.javaScriptEnabled = true; settings.setSupportZoom(true); settings.builtInZoomControls = true; settings.displayZoomControls = false; settings.useWideViewPort = true; settings.loadWithOverviewMode = true; loadDataWithBaseURL(null, deckHtml!!, "text/html", "UTF-8", null) } }, update = {}) } }
                pptxEngine == 2 -> { LazyColumn(state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) { itemsIndexed(slideNums) { idx, slideNum -> var s by remember(slideNum) { mutableStateOf(slideCache.get(slideNum)) }; LaunchedEffect(slideNum) { if (s == null) { s = withContext(Dispatchers.IO) { slideCache.get(slideNum) ?: PptxCanvasEngine.loadSlide(zipFile!!, slideNum, slideSize.first, slideSize.second).also { slideCache.put(slideNum, it) } } } }; Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp), modifier = Modifier.fillMaxWidth()) { Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Slayt ${idx + 1} / ${slideNums.size}", style = MaterialTheme.typography.labelSmall, color = SlideAccent, fontWeight = FontWeight.Bold); val loaded = s; if (loaded == null) { CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = SlideAccent) } else { val imgs = loaded.elements.mapNotNull { it.bitmap }; imgs.forEach { bmp -> Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))) }; val txt = loaded.elements.flatMap { it.paragraphs }.joinToString("\n") { p -> p.runs.joinToString("") { it.text } }.trim(); SelectionContainer { Text(txt.ifBlank { "(Bu slaytta metin bulunamadı)" }, fontSize = 14.5.sp, lineHeight = 22.sp, color = InkDark) } } } } } } }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 78.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; translationY = offsetY }
                    ) {
                        itemsIndexed(slideNums) { idx, slideNum ->
                            PositionedSlideCard(zipFile!!, idx + 1, slideNums.size, slideNum, slideSize.first, slideSize.second, slideCache)
                        }
                    }
                    FastScrollbar(listState = listState, itemCount = slideNums.size, labelPrefix = "Slayt", modifier = Modifier.align(Alignment.CenterEnd))
                    Surface(
                        onClick = { showJumpDialog = true },
                        shape = RoundedCornerShape(24.dp),
                        color = SlideAccent,
                        shadowElevation = 4.dp,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
                    ) {
                        Text("Slayt $currentSlide / ${slideNums.size}", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                }
            }
        }
    }

    if (showJumpDialog && slideNums.isNotEmpty()) {
        var input by remember { mutableStateOf(currentSlide.toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Slayta Git") },
            text = { OutlinedTextField(value = input, onValueChange = { input = it.filter { c -> c.isDigit() } }, label = { Text("Slayt (1 - ${slideNums.size})") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = {
                TextButton(onClick = {
                    input.toIntOrNull()?.coerceIn(1, slideNums.size)?.let { t -> scope.launch { listState.scrollToItem(t - 1) } }
                    showJumpDialog = false
                }) { Text("Git") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("İptal") } }
        )
    }
}

@Composable
private fun PositionedSlideCard(
    zipFile: ZipFile,
    displayIndex: Int,
    totalSlides: Int,
    slideNum: Int,
    slideW: Long,
    slideH: Long,
    cache: LruCache<Int, PositionedSlide>
) {
    var slide by remember(slideNum) { mutableStateOf(cache.get(slideNum)) }
    LaunchedEffect(slideNum) {
        if (slide == null) {
            slide = withContext(Dispatchers.IO) {
                cache.get(slideNum) ?: PptxCanvasEngine.loadSlide(zipFile, slideNum, slideW, slideH).also { cache.put(slideNum, it) }
            }
        }
    }
    val fallbackRatio = (slideW.toFloat() / maxOf(1L, slideH).toFloat()).coerceIn(1.25f, 2.0f)
    val s = slide

    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = s?.backgroundColor ?: Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth().aspectRatio(s?.aspectRatio ?: fallbackRatio)
    ) {
        if (s == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = SlideAccent)
            }
        } else {
            val diamondShape = remember {
                GenericShape { size, _ ->
                    moveTo(size.width / 2f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(size.width / 2f, size.height)
                    lineTo(0f, size.height / 2f)
                    close()
                }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(s.aspectRatio)
                    .background(s.backgroundColor)
            ) {
                val density = LocalDensity.current
                val ptToDp = maxWidth.value / maxOf(1f, s.slideWidthPt)
                val cw = maxWidth
                val ch = maxHeight

                s.backgroundBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                s.elements.sortedBy { it.zOrder }.forEach { el ->
                    val ex = cw * el.xFrac
                    val ey = ch * el.yFrac
                    val ew = (cw * el.wFrac).coerceAtLeast(1.dp)
                    val eh = (ch * el.hFrac).coerceAtLeast(1.dp)
                    val strokeWidthDp = (el.borderWidthPt * ptToDp).coerceAtLeast(0.5f).dp

                    if (el.isConnector) {
                        Canvas(
                            modifier = Modifier
                                .offset(x = ex, y = ey)
                                .size(width = ew, height = eh).then(if (el.rotDeg != 0f) Modifier.graphicsLayer { rotationZ = el.rotDeg } else Modifier)
                        ) {
                            val sx = if (el.flipH) size.width else 0f
                            val sy = if (el.flipV) size.height else 0f
                            val endX = if (el.flipH) 0f else size.width
                            val endY = if (el.flipV) 0f else size.height
                            val lineColor = el.borderColor ?: el.bgColor ?: Color(0xFF334155)
                            val strokePx = with(density) { strokeWidthDp.toPx() }.coerceAtLeast(1f)
                            drawLine(color = lineColor, start = Offset(sx, sy), end = Offset(endX, endY), strokeWidth = strokePx)
                            if (el.hasArrowEnd) {
                                val angle = kotlin.math.atan2((endY - sy).toDouble(), (endX - sx).toDouble())
                                val headLen = (strokePx * 4f).coerceIn(6f, 18f)
                                val path = Path().apply {
                                    moveTo(endX, endY)
                                    lineTo(
                                        (endX - headLen * kotlin.math.cos(angle - Math.PI / 6)).toFloat(),
                                        (endY - headLen * kotlin.math.sin(angle - Math.PI / 6)).toFloat()
                                    )
                                    lineTo(
                                        (endX - headLen * kotlin.math.cos(angle + Math.PI / 6)).toFloat(),
                                        (endY - headLen * kotlin.math.sin(angle + Math.PI / 6)).toFloat()
                                    )
                                    close()
                                }
                                drawPath(path = path, color = lineColor)
                            }
                        }
                    } else {
                        val shape = when (el.shapeKind.lowercase(Locale.ROOT)) {
                            "roundrect", "round_rect", "rounded" -> RoundedCornerShape(6.dp)
                            "ellipse", "circle", "oval" -> CircleShape
                            "diamond" -> diamondShape
                            "arrow", "rightarrow", "right_arrow" -> GenericShape { size, _ -> moveTo(0f, size.height * 0.22f); lineTo(size.width * 0.72f, size.height * 0.22f); lineTo(size.width * 0.72f, 0f); lineTo(size.width, size.height * 0.5f); lineTo(size.width * 0.72f, size.height); lineTo(size.width * 0.72f, size.height * 0.78f); lineTo(0f, size.height * 0.78f); close() }; "leftarrow", "left_arrow" -> GenericShape { size, _ -> moveTo(size.width, size.height * 0.22f); lineTo(size.width * 0.28f, size.height * 0.22f); lineTo(size.width * 0.28f, 0f); lineTo(0f, size.height * 0.5f); lineTo(size.width * 0.28f, size.height); lineTo(size.width * 0.28f, size.height * 0.78f); lineTo(size.width, size.height * 0.78f); close() }; "downarrow", "down_arrow" -> GenericShape { size, _ -> moveTo(size.width * 0.22f, 0f); lineTo(size.width * 0.78f, 0f); lineTo(size.width * 0.78f, size.height * 0.68f); lineTo(size.width, size.height * 0.68f); lineTo(size.width * 0.5f, size.height); lineTo(0f, size.height * 0.68f); lineTo(size.width * 0.22f, size.height * 0.68f); close() }; "uparrow", "up_arrow" -> GenericShape { size, _ -> moveTo(size.width * 0.5f, 0f); lineTo(size.width, size.height * 0.32f); lineTo(size.width * 0.78f, size.height * 0.32f); lineTo(size.width * 0.78f, size.height); lineTo(size.width * 0.22f, size.height); lineTo(size.width * 0.22f, size.height * 0.32f); lineTo(0f, size.height * 0.32f); close() }
                            else -> androidx.compose.ui.graphics.RectangleShape
                        }
                        val showBox = el.paragraphs.isNotEmpty() || el.bgColor != null || el.borderColor != null
                        Box(
                            modifier = Modifier
                                .offset(x = ex, y = ey)
                                .size(width = ew, height = eh).then(if (el.rotDeg != 0f) Modifier.graphicsLayer { rotationZ = el.rotDeg } else Modifier)
                                .then(if (showBox && el.bgColor != null) Modifier.clip(shape).background(el.bgColor) else Modifier)
                                .then(if (showBox && el.borderColor != null) Modifier.border(strokeWidthDp, el.borderColor, shape) else Modifier),
                            contentAlignment = if (el.verticalCenter) Alignment.Center else Alignment.TopStart
                        ) {
                            el.bitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            if (el.paragraphs.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(if (el.wFrac < 0.16f || el.hFrac < 0.12f) 1.dp else 3.dp),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    el.paragraphs.forEach { para ->
                                        val align = when (para.align) {
                                            "ctr" -> TextAlign.Center
                                            "r" -> TextAlign.End
                                            else -> TextAlign.Start
                                        }
                                        val annotated = buildAnnotatedString {
                                            if (para.bullet.isNotEmpty()) append("${para.bullet} ")
                                            para.runs.forEach { run ->
                                                val spSize = with(density) { (run.fontSizePt * ptToDp * 0.84f).coerceAtLeast(4.2f).dp.toSp() }
                                                withStyle(
                                                    SpanStyle(
                                                        color = run.color,
                                                        fontSize = spSize,
                                                        fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal,
                                                        fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal
                                                    )
                                                ) {
                                                    append(run.text)
                                                }
                                            }
                                        }
                                        if (annotated.isNotEmpty()) {
                                            Text(
                                                text = annotated,
                                                textAlign = align,
                                                softWrap = true,
                                                overflow = TextOverflow.Visible,
                                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }
                            if (el.tableRows.isNotEmpty()) {
                                val tableFontSp = with(density) { (10f * ptToDp).coerceAtLeast(4.5f).dp.toSp() }
                                Column(modifier = Modifier.fillMaxSize().border(0.6.dp, Color(0xFF94A3B8))) {
                                    el.tableRows.forEachIndexed { rIdx, row ->
                                        Row(modifier = Modifier.fillMaxWidth().background(if (rIdx == 0) Color(0xFFF1F5F9) else Color.White)) {
                                            row.forEach { cell ->
                                                Text(
                                                    text = cell,
                                                    fontSize = tableFontSp,
                                                    lineHeight = tableFontSp * 1.2f,
                                                    color = InkDark,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).border(0.4.dp, Color(0xFFCBD5E1)).padding(1.5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xAA0F172A),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                ) {
                    Text("$displayIndex/$totalSlides", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    var darkReading by remember { mutableStateOf(false) }
    var htmlContent by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val clipboard = LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var showEngineSettings by remember { mutableStateOf(false) }; var localPdfE by remember { mutableIntStateOf(EnginePrefs.getPdf(context)) }; var localPptxE by remember { mutableIntStateOf(EnginePrefs.getPptx(context)) }; var localExcelE by remember { mutableIntStateOf(EnginePrefs.getExcel(context)) }; if (showEngineSettings) { EngineSettingsDialog(pdfEngine = localPdfE, pptxEngine = localPptxE, excelEngine = localExcelE, onPdf = { localPdfE = it; EnginePrefs.setPdf(context, it) }, onPptx = { localPptxE = it; EnginePrefs.setPptx(context, it) }, onExcel = { localExcelE = it; EnginePrefs.setExcel(context, it) }, onDismiss = { showEngineSettings = false }) }
    
    LaunchedEffect(file.absolutePath, darkReading) {
        htmlContent = null; errorMsg = null
        try {
            htmlContent = withContext(Dispatchers.IO) { DocxA4Parser.parseToA4Html(file, fileName, darkReading) }
        } catch (e: Exception) {
            errorMsg = "Belge açılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    if (searchOpen) {
                        OutlinedTextField(value = searchQuery, onValueChange = { q -> searchQuery = q; webViewRef?.findAllAsync(q) }, placeholder = { Text("Belgede ara...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        Column {
                            Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text("Word • A4 Sayfa Düzeni", style = MaterialTheme.typography.labelSmall, color = WordAccent)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
                actions = {
                    if (searchOpen) {
                        IconButton(onClick = { webViewRef?.findNext(true) }) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Sonraki") }
                        IconButton(onClick = { searchOpen = false; searchQuery = ""; webViewRef?.clearMatches() }) { Icon(Icons.Default.Close, contentDescription = "Kapat") }
                    } else {
                        IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, contentDescription = "Ara") }; IconButton(onClick = { showEngineSettings = true }) { Icon(Icons.Default.Settings, contentDescription = "Motor Ayarları", tint = ExcelAccent) }
                        IconButton(onClick = { val wv = webViewRef; if (wv != null) { wv.evaluateJavascript("window.getSelection().toString()") { sel -> val cleanSel = try { if (sel != null && sel != "null") org.json.JSONTokener(sel).nextValue().toString() else "" } catch (_: Exception) { "" }; if (cleanSel.isNotBlank()) { clipboard.setText(androidx.compose.ui.text.AnnotatedString(cleanSel)); android.widget.Toast.makeText(context, "Panoya kopyalandı", android.widget.Toast.LENGTH_SHORT).show() } else { wv.evaluateJavascript("document.body.innerText") { full -> val cleanFull = try { if (full != null && full != "null") org.json.JSONTokener(full).nextValue().toString() else "" } catch (_: Exception) { "" }; if (cleanFull.isNotBlank()) { clipboard.setText(androidx.compose.ui.text.AnnotatedString(cleanFull)); android.widget.Toast.makeText(context, "Panoya kopyalandı", android.widget.Toast.LENGTH_SHORT).show() } } } } } }) { Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala") }
                                        IconButton(onClick = { darkReading = !darkReading }) { Icon(if (darkReading) Icons.Default.LightMode else Icons.Default.DarkMode, contentDescription = "Tema") }
                        IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Paylaş") }
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                htmlContent == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                else -> { Box(modifier = Modifier.fillMaxSize()) { AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.javaScriptEnabled = true
                                    isFocusable = true
                                    isFocusableInTouchMode = true
                                    isLongClickable = true
                                    isVerticalScrollBarEnabled = true
                                    settings.setSupportZoom(true)
                                    settings.builtInZoomControls = true
                                    settings.displayZoomControls = false
                            settings.allowFileAccess = false
                            webViewRef = this
                        }
                    },
                    update = { wv -> wv.loadDataWithBaseURL(null, htmlContent!!, "text/html", "UTF-8", null) }
                )
                WebViewFastScrollbar(webViewProvider = { webViewRef }, modifier = Modifier.align(Alignment.CenterEnd))
            } } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExcelViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    var workbook by remember { mutableStateOf<ExcelWorkbookData?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedSheet by remember { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedCellRef by remember { mutableStateOf("A1") }
    var selectedCellValue by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedKey by remember { mutableStateOf("") }
    val ctx = LocalContext.current; var excelEngine by remember { mutableIntStateOf(EnginePrefs.getExcel(ctx)) }; var localPdfE by remember { mutableIntStateOf(EnginePrefs.getPdf(ctx)) }; var localPptxE by remember { mutableIntStateOf(EnginePrefs.getPptx(ctx)) }; var showEngineSettings by remember { mutableStateOf(false) }; if (showEngineSettings) { EngineSettingsDialog(pdfEngine = localPdfE, pptxEngine = localPptxE, excelEngine = excelEngine, onPdf = { localPdfE = it; EnginePrefs.setPdf(ctx, it) }, onPptx = { localPptxE = it; EnginePrefs.setPptx(ctx, it) }, onExcel = { excelEngine = it; EnginePrefs.setExcel(ctx, it) }, onDismiss = { showEngineSettings = false }) }; val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(file.absolutePath) {
        try {
            workbook = withContext(Dispatchers.IO) { ExcelEngine.parse(file, fileName) }
        } catch (e: Exception) {
            errorMsg = "Excel dosyası okunamadı: " + (e.localizedMessage ?: "Bilinmeyen hata")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    if (searchOpen) OutlinedTextField(value = query, onValueChange = { query = it }, placeholder = { Text("Tabloda ara...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    else Column {
                        Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text("Excel Tablosu", style = MaterialTheme.typography.labelSmall, color = ExcelAccent)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
                actions = {
                    if (searchOpen) IconButton(onClick = { searchOpen = false; query = "" }) { Icon(Icons.Default.Close, contentDescription = "Kapat") }
                    else {
                        IconButton(onClick = { webViewRef?.zoomIn() }) { Icon(Icons.Default.ZoomIn, contentDescription = "Yakınlaştır") }
                        IconButton(onClick = { webViewRef?.zoomOut() }) { Icon(Icons.Default.ZoomOut, contentDescription = "Uzaklaştır") }
                        IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, contentDescription = "Ara") }; IconButton(onClick = { showEngineSettings = true }) { Icon(Icons.Default.Settings, contentDescription = "Motor Ayarları", tint = ExcelAccent) }
                        IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Paylaş") }
                    }
                }
            )
        },
        bottomBar = {
            val sheets = workbook?.sheets.orEmpty()
            if (sheets.isNotEmpty()) {
                ScrollableTabRow(selectedTabIndex = selectedSheet.coerceIn(0, sheets.lastIndex), edgePadding = 12.dp) {
                    sheets.forEachIndexed { idx, sheet -> Tab(selected = selectedSheet == idx, onClick = { selectedSheet = idx; selectedCellRef = "A1"; selectedCellValue = "" }, text = { Text(sheet.name, maxLines = 1) }) }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                workbook == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                workbook!!.sheets.isEmpty() -> Text("Bu Excel dosyasında sayfa bulunamadı.", modifier = Modifier.align(Alignment.Center).padding(24.dp))
                else -> {
                    val safeIdx = selectedSheet.coerceIn(0, workbook!!.sheets.lastIndex)
                    val sheet = workbook!!.sheets[safeIdx]
                    val loadKey = safeIdx.toString() + "|" + query
                    Column(modifier = Modifier.fillMaxSize()) {
                        Surface(color = Color(0xFFF8FAFC), modifier = Modifier.fillMaxWidth().border(0.5.dp, Color(0xFFCBD5E1))) {
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(color = Color(0xFFE2E8F0), shape = RoundedCornerShape(4.dp)) {
                                    Text(selectedCellRef.ifEmpty { "A1" }, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = InkDark, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                                Text("fx", fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, color = ExcelAccent, fontSize = 13.sp)
                                SelectionContainer(modifier = Modifier.weight(1f)) {
                                    Text(selectedCellValue.ifEmpty { " " }, fontSize = 12.5.sp, color = InkDark, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { if (selectedCellValue.isNotEmpty()) clipboard.setText(AnnotatedString(selectedCellValue)) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                    Text("Kopyala", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandTeal)
                                }
                            }
                        }
                        if (excelEngine == 1) { val hScroll = rememberScrollState(); val qLow = query.trim().lowercase(Locale.ROOT); val visibleRows = if (qLow.isEmpty()) sheet.rows else sheet.rows.filterIndexed { i, r -> i == 0 || r.any { it.text.lowercase(Locale.ROOT).contains(qLow) } }; LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth().horizontalScroll(hScroll)) { itemsIndexed(visibleRows) { rIdx, row -> Row(modifier = Modifier.background(if (rIdx == 0) Color(0xFFE2E8F0) else if (rIdx % 2 == 0) Color(0xFFF8FAFC) else Color.White)) { row.forEachIndexed { cIdx, cell -> if (!cell.hiddenByMerge) { val cellRef = "C${cIdx + 1}R${rIdx + 1}"; Box(modifier = Modifier.width(sheet.colWidthsDp.getOrElse(cIdx) { 110 }.coerceIn(72, 240).dp).border(0.4.dp, Color(0xFFCBD5E1)).clickable { selectedCellRef = cellRef; selectedCellValue = cell.text; if (cell.text.isNotEmpty()) clipboard.setText(AnnotatedString(cell.text)) }.padding(horizontal = 8.dp, vertical = 6.dp)) { Text(cell.text, fontSize = 12.sp, fontWeight = if (rIdx == 0 || cell.isBold) FontWeight.Bold else FontWeight.Normal, color = InkDark, maxLines = 3, overflow = TextOverflow.Ellipsis) } } } } } } } else if (excelEngine == 2) { val headers = sheet.rows.firstOrNull().orEmpty().map { it.text }; val qLow = query.trim().lowercase(Locale.ROOT); val dataRows = sheet.rows.drop(1).filter { qLow.isEmpty() || it.any { c -> c.text.lowercase(Locale.ROOT).contains(qLow) } }; LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { itemsIndexed(dataRows) { rIdx, row -> Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp), modifier = Modifier.fillMaxWidth()) { Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text("Satır ${rIdx + 2}", style = MaterialTheme.typography.labelSmall, color = ExcelAccent, fontWeight = FontWeight.Bold); row.forEachIndexed { cIdx, cell -> if (cell.text.isNotBlank()) { val h = headers.getOrNull(cIdx).orEmpty().ifBlank { "Sütun ${cIdx + 1}" }; Row(modifier = Modifier.fillMaxWidth().clickable { selectedCellRef = "C${cIdx + 1}R${rIdx + 2}"; selectedCellValue = cell.text; clipboard.setText(AnnotatedString(cell.text)) }.padding(vertical = 2.dp)) { Text("$h: ", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextSlate); SelectionContainer { Text(cell.text, fontSize = 12.5.sp, color = InkDark) } } } } } } } } } else Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        settings.javaScriptEnabled = true
                                        settings.setSupportZoom(true)
                                        settings.builtInZoomControls = true
                                        settings.displayZoomControls = false
                                        settings.useWideViewPort = true
                                        settings.loadWithOverviewMode = false
                                        isFocusable = true
                                        isFocusableInTouchMode = true
                                        isLongClickable = true
                                        addJavascriptInterface(
                                            object {
                                                @JavascriptInterface
                                                fun onCellSelected(ref: String, text: String) {
                                                    mainHandler.post {
                                                        selectedCellRef = ref
                                                        selectedCellValue = text
                                                    }
                                                }
                                            },
                                            "ExcelBridge"
                                        )
                                        webViewRef = this
                                        lastLoadedKey = loadKey
                                        loadDataWithBaseURL(null, ExcelEngine.renderSheetToHtml(sheet, query), "text/html", "UTF-8", null)
                                    }
                                },
                                update = { webView ->
                                    webViewRef = webView
                                    if (lastLoadedKey != loadKey) {
                                        lastLoadedKey = loadKey
                                        webView.loadDataWithBaseURL(null, ExcelEngine.renderSheetToHtml(sheet, query), "text/html", "UTF-8", null)
                                    }
                                }
                            )
                            WebViewFastScrollbar(webViewProvider = { webViewRef }, modifier = Modifier.align(Alignment.CenterEnd))
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun FastScrollbar(
    listState: LazyListState,
    itemCount: Int,
    labelPrefix: String,
    modifier: Modifier = Modifier
) {
    if (itemCount <= 1) return
    val scope = rememberCoroutineScope()
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    val currentIdx = listState.firstVisibleItemIndex.coerceIn(0, itemCount - 1)
    val fraction = if (isDragging) dragFraction else (currentIdx.toFloat() / (itemCount - 1).coerceAtLeast(1))
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier.fillMaxHeight().width(28.dp).padding(vertical = 8.dp)
    ) {
        val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val thumbH = with(density) { 46.dp.toPx() }
        val thumbW = with(density) { (if (isDragging) 10.dp else 6.dp).toPx() }
        val travel = (maxH - thumbH).coerceAtLeast(1f)
        val thumbTop = (fraction * travel).coerceIn(0f, travel)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(itemCount) {
                    detectTapGestures { pos ->
                        val targetIdx = ((pos.y / maxH) * (itemCount - 1)).toInt().coerceIn(0, itemCount - 1)
                        scope.launch { listState.scrollToItem(targetIdx) }
                    }
                }
                .pointerInput(itemCount) {
                    detectVerticalDragGestures(
                        onDragStart = { pos ->
                            isDragging = true
                            val f = (pos.y / maxH).coerceIn(0f, 1f)
                            dragFraction = f
                            val targetIdx = (f * (itemCount - 1)).toInt().coerceIn(0, itemCount - 1)
                            scope.launch { listState.scrollToItem(targetIdx) }
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val f = (change.position.y / maxH).coerceIn(0f, 1f)
                            dragFraction = f
                            val targetIdx = (f * (itemCount - 1)).toInt().coerceIn(0, itemCount - 1)
                            scope.launch { listState.scrollToItem(targetIdx) }
                        }
                    )
                }
        ) {
            val left = size.width - thumbW - with(density) { 2.dp.toPx() }
            drawRoundRect(
                color = BrandTeal,
                topLeft = Offset(left, thumbTop),
                size = Size(thumbW, thumbH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbW / 2f, thumbW / 2f)
            )
        }
        if (isDragging) {
            val bubbleY = with(density) { (thumbTop + thumbH / 2f - 16.dp.toPx()).coerceAtLeast(0f).toDp() }
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-32).dp, y = bubbleY)
            ) {
                Text(
                    text = labelPrefix + " " + (currentIdx + 1) + " / " + itemCount,
                    color = BrandTeal,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun WebViewFastScrollbar(
    webViewProvider: () -> WebView?,
    modifier: Modifier = Modifier
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier.fillMaxHeight().width(28.dp).padding(vertical = 8.dp)
    ) {
        val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val thumbH = with(density) { 46.dp.toPx() }
        val thumbW = with(density) { (if (isDragging) 10.dp else 6.dp).toPx() }
        val travel = (maxH - thumbH).coerceAtLeast(1f)
        val thumbTop = (dragFraction * travel).coerceIn(0f, travel)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val f = (pos.y / maxH).coerceIn(0f, 1f)
                        dragFraction = f
                        val wv = webViewProvider() ?: return@detectTapGestures
                        val maxScroll = (wv.contentHeight * wv.scale - wv.height).coerceAtLeast(0f)
                        wv.scrollTo(0, (f * maxScroll).toInt())
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { pos ->
                            isDragging = true
                            val f = (pos.y / maxH).coerceIn(0f, 1f)
                            dragFraction = f
                            val wv = webViewProvider() ?: return@detectVerticalDragGestures
                            val maxScroll = (wv.contentHeight * wv.scale - wv.height).coerceAtLeast(0f)
                            wv.scrollTo(0, (f * maxScroll).toInt())
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val f = (change.position.y / maxH).coerceIn(0f, 1f)
                            dragFraction = f
                            val wv = webViewProvider() ?: return@detectVerticalDragGestures
                            val maxScroll = (wv.contentHeight * wv.scale - wv.height).coerceAtLeast(0f)
                            wv.scrollTo(0, (f * maxScroll).toInt())
                        }
                    )
                }
        ) {
            val left = size.width - thumbW - with(density) { 2.dp.toPx() }
            drawRoundRect(
                color = BrandTeal,
                topLeft = Offset(left, thumbTop),
                size = Size(thumbW, thumbH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbW / 2f, thumbW / 2f)
            )
        }
    }
}

private class RecentDocsStore(context: Context) {
    private val prefs = context.getSharedPreferences("epdf_recents_v4", Context.MODE_PRIVATE)
    fun load(): List<RecentDoc> {
        val raw = prefs.getString("docs_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val t = runCatching { DocType.valueOf(o.optString("type")) }.getOrDefault(DocType.UNKNOWN)
                    add(RecentDoc(o.getString("path"), o.getString("name"), t, o.optLong("size", -1L), o.optLong("time", 0L), o.optBoolean("fav", false)))
                }
            }.sortedByDescending { it.lastOpenedMillis }
        }.getOrDefault(emptyList())
    }
    fun save(docs: List<RecentDoc>) {
        val arr = JSONArray()
        docs.take(40).forEach { d ->
            arr.put(JSONObject().apply { put("path", d.localPath); put("name", d.name); put("type", d.type.name); put("size", d.sizeBytes); put("time", d.lastOpenedMillis); put("fav", d.isFavorite) })
        }
        prefs.edit().putString("docs_json", arr.toString()).apply()
    }
}

private object DocxA4Parser {
    fun parseToA4Html(file: File, fileName: String, darkMode: Boolean): String {
        val lower = fileName.lowercase()
        val (pagesHtml, margins) = when {
            lower.endsWith(".docx") -> parseDocxZip(file)
            lower.endsWith(".doc") -> parseLegacyDoc(file) to listOf(64, 64, 64, 64)
            else -> "<div class='a4-page'><pre class='plain'>${escapeHtml(file.readText())}</pre></div>" to listOf(48, 48, 48, 48)
        }
        val deskBg = if (darkMode) "#0F172A" else "#E2E8F0"
        val paperBg = if (darkMode) "#1E293B" else "#FFFFFF"
        val fg = if (darkMode) "#F1F5F9" else "#111827"
        val border = if (darkMode) "#475569" else "#CBD5E1"
        val pad = "${margins[0]}px ${margins[1]}px ${margins[2]}px ${margins[3]}px"
        return """<!DOCTYPE html><html lang="tr"><head><meta charset="utf-8"/>
            <meta name="viewport" content="width=840, initial-scale=0.45, minimum-scale=0.3, maximum-scale=4.5, user-scalable=yes"/>
            <style>
              * { box-sizing: border-box; }
              body { margin: 0; padding: 18px 14px 48px; background: $deskBg; font-family: "Times New Roman", Georgia, -apple-system, Roboto, serif; }
              .a4-page { width: 794px; min-height: 1123px; margin: 0 auto 20px; padding: $pad; background: $paperBg; color: $fg; box-shadow: 0 4px 20px rgba(15,23,42,0.16); border-radius: 3px; font-size: 14.5px; line-height: 1.45; word-wrap: break-word; }
              h1 { font-size: 24px; margin: 12px 0 8px; font-weight: 700; }
              h2 { font-size: 19px; margin: 10px 0 6px; font-weight: 700; }
              h3 { font-size: 16px; margin: 8px 0 5px; font-weight: 600; }
              p { margin: 0 0 8px; }
              .list-item { display: list-item; list-style-type: disc; margin-left: 26px; }
              table { border-collapse: collapse; width: 100%; margin: 10px 0; }
              td { border: 1px solid $border; padding: 6px 8px; vertical-align: top; }
              img { max-width: 100%; height: auto; display: inline-block; margin: 6px 0; }
              .banner { background: #F0FDFA; color: #134E4A; border-left: 4px solid #0F766E; padding: 10px 12px; margin-bottom: 14px; font-family: sans-serif; font-size: 13px; }
              .plain { white-space: pre-wrap; font-family: monospace; font-size: 13.5px; }
            </style></head><body>$pagesHtml</body></html>"""
    }

    private fun parseDocxZip(file: File): Pair<String, List<Int>> {
        ZipFile(file).use { zf ->
            val docEntry = zf.getEntry("word/document.xml") ?: return "<div class='a4-page'><p>Word içeriği okunamadı.</p></div>" to listOf(72, 72, 72, 72)
            val rels = zf.getEntry("word/_rels/document.xml.rels")?.let { parseRels(zf.getInputStream(it).use { s -> s.readBytes() }) }.orEmpty()
            return zf.getInputStream(docEntry).use { convertXml(it, rels, zf) }
        }
    }

    private fun parseRels(bytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.getAttributeValue(null, "Id"); val t = p.getAttributeValue(null, "Target")
                if (id != null && t != null) map[id] = t
            }
            ev = p.next()
        }
        return map
    }

    private fun convertXml(stream: InputStream, rels: Map<String, String>, zf: ZipFile): Pair<String, List<Int>> {
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(stream, "UTF-8") }
        val out = StringBuilder("<div class='a4-page'>")
        val pBuf = StringBuilder()
        var margins = listOf(72, 72, 72, 72)
        var inTbl = false; var inTcPr = false; var inP = false; var inPPr = false; var inR = false; var inRPr = false
        var tcSpan = 1; var tcFill = ""; var tcOpened = false
        var pStyle = ""; var pAlign = ""; var pIndLeft = 0; var pIsList = false
        var b = false; var it = false; var u = false; var strike = false; var rColor = ""; var rSizePt = 0f; var rBg = ""
        var embeddedImages = 0

        fun attr(name: String): String? =
            p.getAttributeValue(null, name)
                ?: p.getAttributeValue("http://schemas.openxmlformats.org/wordprocessingml/2006/main", name)
                ?: p.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", name)

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "pgMar" -> margins = listOf(
                        ((attr("top")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120),
                        ((attr("right")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120),
                        ((attr("bottom")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120),
                        ((attr("left")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120)
                    )
                    "tbl" -> { inTbl = true; out.append("<table>") }
                    "tr" -> if (inTbl) out.append("<tr>")
                    "tc" -> if (inTbl) { tcSpan = 1; tcFill = ""; tcOpened = false }
                    "tcPr" -> if (inTbl) inTcPr = true
                    "gridSpan" -> if (inTcPr) tcSpan = attr("val")?.toIntOrNull() ?: 1
                    "shd" -> {
                        val fill = attr("fill").orEmpty()
                        if (fill.length == 6 && !fill.equals("auto", true)) {
                            if (inTcPr) tcFill = "#$fill" else if (inRPr) rBg = "#$fill"
                        }
                    }
                    "p" -> {
                        if (inTbl && !tcOpened) {
                            val spanAttr = if (tcSpan > 1) " colspan='$tcSpan'" else ""
                            val styleAttr = if (tcFill.isNotEmpty()) " style='background:$tcFill;'" else ""
                            out.append("<td$spanAttr$styleAttr>"); tcOpened = true
                        }
                        inP = true; pStyle = ""; pAlign = ""; pIndLeft = 0; pIsList = false; pBuf.setLength(0)
                    }
                    "pPr" -> if (inP) inPPr = true
                    "pStyle" -> if (inPPr) pStyle = attr("val").orEmpty()
                    "jc" -> if (inPPr) pAlign = when (attr("val")) { "center" -> "center"; "right" -> "right"; "both" -> "justify"; else -> "left" }
                    "ind" -> if (inPPr) pIndLeft = ((attr("left")?.toIntOrNull() ?: 0) / 20f * 1.2f).toInt().coerceIn(0, 180)
                    "numPr" -> if (inPPr) pIsList = true
                    "r" -> { inR = true; b = false; it = false; u = false; strike = false; rColor = ""; rSizePt = 0f; rBg = "" }
                    "rPr" -> if (inR) inRPr = true
                    "b" -> if (inRPr && attr("val") != "0" && attr("val") != "false") b = true
                    "i" -> if (inRPr && attr("val") != "0" && attr("val") != "false") it = true
                    "u" -> if (inRPr && attr("val") != "none") u = true
                    "strike" -> if (inRPr) strike = true
                    "color" -> if (inRPr) { val c = attr("val").orEmpty(); if (c.length == 6 && !c.equals("auto", true)) rColor = "#$c" }
                    "sz" -> if (inRPr) rSizePt = (attr("val")?.toFloatOrNull() ?: 0f) / 2f
                    "blip" -> if (inP && embeddedImages < 30) {
                        val rId = attr("embed")
                        val target = rId?.let { rels[it] }
                        val path = target?.let { if (it.startsWith("word/", true)) it else "word/${it.removePrefix("/")}" }
                        val entry = path?.let { zf.getEntry(it) }
                        if (entry != null) {
                            PptxCanvasEngine.decodeScaledBitmap(zf, entry, maxDim = 900)?.let { bmp ->
                                val baos = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                                bmp.recycle()
                                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                pBuf.append("<img src='data:image/jpeg;base64,$b64'/>")
                                embeddedImages++
                            }
                        }
                    }
                    "t" -> if (inR) {
                        val txt = escapeHtml(p.nextText())
                        if (txt.isNotEmpty()) {
                            val styles = buildString {
                                if (rColor.isNotEmpty()) append("color:$rColor;")
                                if (rSizePt >= 6f) append("font-size:${rSizePt}pt;")
                                if (rBg.isNotEmpty()) append("background:$rBg;")
                                if (b) append("font-weight:700;")
                                if (it) append("font-style:italic;")
                                if (u) append("text-decoration:underline;")
                                if (strike) append("text-decoration:line-through;")
                            }
                            if (styles.isNotEmpty()) pBuf.append("<span style='$styles'>$txt</span>") else pBuf.append(txt)
                        }
                    }
                    "br" -> if (inP) {
                        if (attr("type") == "page" && !inTbl) { out.append("<p>$pBuf</p></div><div class='a4-page'>"); pBuf.setLength(0) }
                        else pBuf.append("<br/>")
                    }
                    "tab" -> if (inP) pBuf.append("&nbsp;&nbsp;&nbsp;&nbsp;")
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "tcPr" -> inTcPr = false; "pPr" -> inPPr = false; "rPr" -> inRPr = false; "r" -> inR = false
                    "p" -> if (inP) {
                        val tag = when {
                            pStyle.contains("Heading1", true) || pStyle.equals("Title", true) -> "h1"
                            pStyle.contains("Heading2", true) -> "h2"
                            pStyle.contains("Heading3", true) -> "h3"
                            else -> "p"
                        }
                        val st = buildString {
                            if (pAlign.isNotEmpty()) append("text-align:$pAlign;")
                            if (pIndLeft > 0) append("margin-left:${pIndLeft}px;")
                        }
                        val cls = if (pIsList) " class='list-item'" else ""
                        val stAttr = if (st.isNotEmpty()) " style='$st'" else ""
                        if (pBuf.isNotBlank()) out.append("<$tag$cls$stAttr>$pBuf</$tag>") else if (!inTbl) out.append("<div style='height:10px'></div>")
                        inP = false
                    }
                    "tc" -> if (inTbl) { if (!tcOpened) out.append("<td>"); out.append("</td>"); tcOpened = false }
                    "tr" -> if (inTbl) out.append("</tr>")
                    "tbl" -> if (inTbl) { inTbl = false; out.append("</table>") }
                }
            }
            ev = p.next()
        }
        out.append("</div>")
        return out.toString() to margins
    }

    private fun parseLegacyDoc(file: File): String {
        val raw = String(file.readBytes().take(2 * 1024 * 1024).toByteArray(), Charset.forName("UTF-16LE"))
        val lines = Regex("[\\p{L}\\p{N}\\p{P} ]{12,}").findAll(raw).map { it.value.trim() }
            .filter { it.length >= 12 && !it.contains("Root Entry") }.distinct().take(400).toList()
        return buildString {
            append("<div class='a4-page'><div class='banner'>Eski .doc formatı metin modunda açıldı. Birebir A4 görünümü için .docx kullanın.</div>")
            lines.forEach { append("<p>").append(escapeHtml(it)).append("</p>") }
            append("</div>")
        }
    }

    private fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

private object XlsxParser {
    fun parse(file: File, fileName: String): ExcelWorkbook {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".csv") -> parseCsv(file)
            lower.endsWith(".xlsx") -> parseXlsx(file)
            else -> ExcelWorkbook(emptyList(), "Eski .xls formatı yerine .xlsx veya .csv dosyası açın.")
        }
    }

    private fun parseCsv(file: File): ExcelWorkbook {
        val lines = file.readLines()
        val rows = lines.take(2000).map { line ->
            val sep = if (line.count { it == ';' } > line.count { it == ',' }) ';' else ','
            line.split(sep).map { it.trim().trim('"') }
        }
        val cols = rows.maxOfOrNull { it.size } ?: 0
        return ExcelWorkbook(listOf(ExcelSheet("CSV", rows.map { if (it.size < cols) it + List(cols - it.size) { "" } else it }, cols)))
    }

    private fun parseXlsx(file: File): ExcelWorkbook {
        ZipFile(file).use { zf ->
            val shared = zf.getEntry("xl/sharedStrings.xml")?.let { parseSharedStrings(zf.getInputStream(it).use { s -> s.readBytes() }) }.orEmpty()
            val rels = zf.getEntry("xl/_rels/workbook.xml.rels")?.let { parseRels(zf.getInputStream(it).use { s -> s.readBytes() }) }.orEmpty()
            val defs = zf.getEntry("xl/workbook.xml")?.let { parseWorkbook(zf.getInputStream(it).use { s -> s.readBytes() }) }.orEmpty()
            val sheets = mutableListOf<ExcelSheet>()
            defs.forEach { (name, rId) ->
                val target = rels[rId] ?: return@forEach
                val path = when { target.startsWith("/xl/") -> target.removePrefix("/"); target.startsWith("xl/") -> target; else -> "xl/$target" }
                zf.getEntry(path)?.let { e -> sheets.add(parseSheet(name, zf.getInputStream(e).use { s -> s.readBytes() }, shared)) }
            }
            if (sheets.isEmpty()) {
                val entries = zf.entries(); val names = mutableListOf<String>()
                while (entries.hasMoreElements()) { val n = entries.nextElement().name; if (n.startsWith("xl/worksheets/sheet") && n.endsWith(".xml")) names.add(n) }
                names.sorted().forEachIndexed { i, p -> zf.getEntry(p)?.let { e -> sheets.add(parseSheet("Sayfa ${i + 1}", zf.getInputStream(e).use { s -> s.readBytes() }, shared)) } }
            }
            return ExcelWorkbook(sheets)
        }
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val res = mutableListOf<String>()
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var inSi = false; val sb = StringBuilder(); var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) { if (p.name == "si") { inSi = true; sb.setLength(0) } else if (p.name == "t" && inSi) sb.append(p.nextText()) }
            else if (ev == XmlPullParser.END_TAG && p.name == "si" && inSi) { res.add(sb.toString()); inSi = false }
            ev = p.next()
        }
        return res
    }

    private fun parseRels(bytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.getAttributeValue(null, "Id"); val t = p.getAttributeValue(null, "Target")
                if (id != null && t != null) map[id] = t
            }
            ev = p.next()
        }
        return map
    }

    private fun parseWorkbook(bytes: ByteArray): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name.endsWith("sheet")) {
                val n = p.getAttributeValue(null, "name"); val r = p.getAttributeValue(null, "r:id")
                if (n != null && r != null) list.add(n to r)
            }
            ev = p.next()
        }
        return list
    }

    private fun parseSheet(name: String, bytes: ByteArray, shared: List<String>): ExcelSheet {
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        val rows = mutableListOf<MutableMap<Int, String>>()
        var cur: MutableMap<Int, String>? = null
        var colIdx = 0; var cType = ""; var inC = false; var maxCol = 0; var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> { if (rows.size >= 1500) break; cur = mutableMapOf(); rows.add(cur) }
                    "c" -> { inC = true; colIdx = colRefToIndex(p.getAttributeValue(null, "r").orEmpty()); if (colIdx + 1 > maxCol) maxCol = colIdx + 1; cType = p.getAttributeValue(null, "t").orEmpty() }
                    "v" -> if (inC) {
                        val raw = p.nextText()
                        cur?.put(colIdx, when (cType) { "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: raw; "b" -> if (raw == "1") "DOĞRU" else "YANLIŞ"; else -> raw })
                    }
                    "t" -> if (inC && cType == "inlineStr") cur?.put(colIdx, p.nextText())
                }
                XmlPullParser.END_TAG -> if (p.name == "c") inC = false
            }
            ev = p.next()
        }
        val cols = maxCol.coerceAtMost(50)
        return ExcelSheet(name, rows.map { r -> List(cols) { c -> r[c].orEmpty() } }, cols)
    }

    private fun colRefToIndex(ref: String): Int {
        var idx = 0
        for (ch in ref) { if (ch in 'A'..'Z') idx = idx * 26 + (ch - 'A' + 1) else if (ch in 'a'..'z') idx = idx * 26 + (ch - 'a' + 1) else break }
        return (idx - 1).coerceAtLeast(0)
    }

    fun columnIndexToName(index: Int): String {
        var n = index + 1; val sb = StringBuilder()
        while (n > 0) { val rem = (n - 1) % 26; sb.insert(0, ('A' + rem)); n = (n - 1) / 26 }
        return sb.toString()
    }
}

private object EnginePrefs { private const val PREFS = "engin_pdf_engines"; private const val K_PDF = "pdf_engine"; private const val K_PPTX = "pptx_engine"; private const val K_EXCEL = "excel_engine"; fun getPdf(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(K_PDF, 0); fun setPdf(c: Context, v: Int) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(K_PDF, v).apply(); fun getPptx(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(K_PPTX, 0); fun setPptx(c: Context, v: Int) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(K_PPTX, v).apply(); fun getExcel(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(K_EXCEL, 0); fun setExcel(c: Context, v: Int) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(K_EXCEL, v).apply() }
@Composable
private fun EngineSettingsDialog(pdfEngine: Int, pptxEngine: Int, excelEngine: Int, onPdf: (Int) -> Unit, onPptx: (Int) -> Unit, onExcel: (Int) -> Unit, onDismiss: () -> Unit) { val pdfOpts = listOf("PDFium Pro (Akıcı Kaydırma & Zoom)", "Engin Vektör HD (Mavi Damla & %800)", "Metin & Hızlı Okuma (Reflow)"); val pptxOpts = listOf("Engin Canvas Pro (Kırpma & Döndürme)", "Chromium HTML5 / SVG Motoru", "Hızlı Slayt & Metin Kartları"); val excelOpts = listOf("Chromium Excel Pro (Birebir Stil)", "Yerel Android Tablo Grid", "Mobil Kart Görünümü"); AlertDialog(onDismissRequest = onDismiss, title = { Text("Motor Ayarları (v14.0)", fontWeight = FontWeight.Bold) }, text = { Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("PDF Motoru", fontWeight = FontWeight.Bold, color = BrandTeal, fontSize = 13.sp); pdfOpts.forEachIndexed { idx, lbl -> Row(modifier = Modifier.fillMaxWidth().clickable { onPdf(idx) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = pdfEngine == idx, onClick = { onPdf(idx) }); Text(lbl, fontSize = 12.5.sp) } }; HorizontalDivider(); Text("PowerPoint Motoru", fontWeight = FontWeight.Bold, color = SlideAccent, fontSize = 13.sp); pptxOpts.forEachIndexed { idx, lbl -> Row(modifier = Modifier.fillMaxWidth().clickable { onPptx(idx) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = pptxEngine == idx, onClick = { onPptx(idx) }); Text(lbl, fontSize = 12.5.sp) } }; HorizontalDivider(); Text("Excel Motoru", fontWeight = FontWeight.Bold, color = ExcelAccent, fontSize = 13.sp); excelOpts.forEachIndexed { idx, lbl -> Row(modifier = Modifier.fillMaxWidth().clickable { onExcel(idx) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = excelEngine == idx, onClick = { onExcel(idx) }); Text(lbl, fontSize = 12.5.sp) } } } }, confirmButton = { TextButton(onClick = onDismiss) { Text("Tamam") } })
}
private fun detectDocType(name: String, mime: String?): DocType {
    val l = name.lowercase(Locale.ROOT); val m = mime?.lowercase(Locale.ROOT).orEmpty()
    return when {
        l.endsWith(".pdf") || m.contains("pdf") -> DocType.PDF
        l.endsWith(".docx") || l.endsWith(".doc") || m.contains("word") -> DocType.WORD
        l.endsWith(".xlsx") || l.endsWith(".xls") || l.endsWith(".csv") || m.contains("excel") || m.contains("sheet") || m.contains("csv") -> DocType.EXCEL
        l.endsWith(".pptx") || l.endsWith(".ppt") || m.contains("presentation") || m.contains("powerpoint") -> DocType.SLIDE
        l.endsWith(".txt") || l.endsWith(".md") || m.startsWith("text/") -> DocType.TEXT
        else -> DocType.UNKNOWN
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.2f MB", bytes / (1024.0 * 1024.0))
}

private fun formatDate(millis: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale("tr", "TR")).format(Date(millis))

private fun shareFile(context: Context, file: File, mimeType: String) {
    runCatching {
        val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Dosyayı Paylaş"))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImageViewerScreen(file: File, onBack: () -> Unit, onShare: () -> Unit) {
    val bitmap = remember(file.absolutePath) {
        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    IconButton(onClick = onShare) {
                        Icon(Icons.Default.Share, contentDescription = "Paylaş", tint = BrandTeal)
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF0F172A))
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f; offsetX = 0f; offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    })
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val newScale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                                val pan = event.calculatePan()
                                scale = newScale
                                if (newScale > 1.02f) {
                                    val maxX = size.width * (newScale - 1f) * 0.5f
                                    val maxY = size.height * (newScale - 1f) * 0.5f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                } else {
                                    offsetX = 0f; offsetY = 0f
                                }
                                event.changes.forEach { it.consume() }
                            } else if (pressedCount == 1 && scale > 1.05f) {
                                val pan = event.calculatePan()
                                val maxX = size.width * (scale - 1f) * 0.5f
                                val maxY = size.height * (scale - 1f) * 0.5f
                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            } else {
                Text("Görsel açılamadı.", color = Color.White)
            }
        }
    }
}
