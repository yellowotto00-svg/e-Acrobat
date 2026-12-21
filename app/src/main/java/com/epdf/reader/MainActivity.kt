package com.epdf.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

private val BrandTeal = Color(0xFF0F766E)
private val BrandTealSoft = Color(0xFFCCFBF1)
private val PdfAccent = Color(0xFF0F766E)
private val WordAccent = Color(0xFF1D4ED8)
private val ExcelAccent = Color(0xFF15803D)
private val SlideAccent = Color(0xFFD97706)
private val TextSlate = Color(0xFF475569)
private val CanvasBg = Color(0xFFF8FAFC)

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

private data class RecentDoc(
    val localPath: String,
    val name: String,
    val type: DocType,
    val sizeBytes: Long,
    val lastOpenedMillis: Long,
    val isFavorite: Boolean = false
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
    private val incomingDocState = mutableStateOf<RecentDoc?>(null)
    private val incomingErrorState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = BrandTeal,
                    onPrimary = Color.White,
                    primaryContainer = BrandTealSoft,
                    onPrimaryContainer = Color(0xFF134E4A),
                    background = CanvasBg,
                    surface = Color.White,
                    onSurface = Color(0xFF0F172A),
                    surfaceVariant = Color(0xFFF1F5F9)
                )
            ) {
                EPdfApp(
                    incomingDoc = incomingDocState.value,
                    incomingError = incomingErrorState.value,
                    onIncomingConsumed = {
                        incomingDocState.value = null
                        incomingErrorState.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val extraUri = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                extraUri ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            }
            else -> null
        }
        if (uri != null) {
            // Geçici FileProvider izni kaybolmadan dosyayı hemen uygulamanın kendi alanına kopyala
            val imported = importUriToLocalDoc(this, uri, intent.type)
            if (imported != null) {
                incomingDocState.value = imported
            } else {
                incomingErrorState.value = "Dosya sisteme kopyalanamadı. Lütfen 'Belge Aç' butonuyla seçmeyi deneyin."
            }
        }
    }
}

private fun importUriToLocalDoc(context: Context, uri: Uri, fallbackMime: String? = null): RecentDoc? {
    var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Belge"
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && nIdx >= 0) {
                c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
            }
        }
    }
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: fallbackMime
    val docType = detectDocType(displayName, mime)
    val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\-ğüşöçıİĞÜŞÖÇ ]"), "_").take(80)
    val docsDir = File(context.filesDir, "docs").apply { mkdirs() }
    val destFile = File(docsDir, "${System.currentTimeMillis()}_$safeName")

    val copied = runCatching {
        val input = context.contentResolver.openInputStream(uri)
        if (input != null) {
            input.use { ins -> FileOutputStream(destFile).use { outs -> ins.copyTo(outs, 16384) } }
            true
        } else {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { ins ->
                    FileOutputStream(destFile).use { outs -> ins.copyTo(outs, 16384) }
                }
                true
            } ?: false
        }
    }.getOrDefault(false)

    if (!copied || !destFile.exists() || destFile.length() == 0L) {
        runCatching { destFile.delete() }
        return null
    }

    return RecentDoc(
        localPath = destFile.absolutePath,
        name = displayName,
        type = docType,
        sizeBytes = destFile.length(),
        lastOpenedMillis = System.currentTimeMillis()
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EPdfApp(
    incomingDoc: RecentDoc?,
    incomingError: String?,
    onIncomingConsumed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { RecentDocsStore(context) }
    var recentDocs by remember { mutableStateOf(store.load().filter { File(it.localPath).exists() }) }
    var activeDoc by remember { mutableStateOf<RecentDoc?>(null) }
    var filter by remember { mutableStateOf(HomeFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var bannerMessage by remember { mutableStateOf<String?>(null) }

    fun registerAndOpen(doc: RecentDoc) {
        val existingFav = recentDocs.find { it.name == doc.name && it.sizeBytes == doc.sizeBytes }?.isFavorite ?: false
        val updatedDoc = doc.copy(isFavorite = existingFav)
        val filtered = recentDocs.filterNot { it.localPath == updatedDoc.localPath || (it.name == updatedDoc.name && it.sizeBytes == updatedDoc.sizeBytes) }
        val updatedList = listOf(updatedDoc) + filtered
        recentDocs = updatedList
        store.save(updatedList)
        activeDoc = updatedDoc
    }

    LaunchedEffect(incomingDoc, incomingError) {
        if (incomingDoc != null) {
            registerAndOpen(incomingDoc)
            onIncomingConsumed()
        } else if (incomingError != null) {
            bannerMessage = incomingError
            onIncomingConsumed()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) { importUriToLocalDoc(context, uri) }
                if (imported != null) {
                    registerAndOpen(imported)
                } else {
                    bannerMessage = "Seçilen dosya okunamadı."
                }
            }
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

    val opened = activeDoc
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
            val matchesSearch = searchQuery.isBlank() ||
                doc.name.contains(searchQuery.trim(), ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    Scaffold(
        containerColor = CanvasBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(BrandTeal),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("ePDF", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("e PDF", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Text("Çevrimdışı PDF • Word • Excel • Sunum", style = MaterialTheme.typography.labelSmall, color = TextSlate)
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    pickerLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "application/msword",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                            "application/vnd.ms-powerpoint",
                            "text/csv",
                            "text/plain",
                            "*/*"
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
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (bannerMessage != null) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(bannerMessage!!, color = Color(0xFFB91C1C), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { bannerMessage = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Kapat", tint = Color(0xFFB91C1C))
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Son belgelerde ara...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSlate) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Temizle")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                    unfocusedBorderColor = Color(0xFFE2E8F0)
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HomeFilter.entries) { item ->
                    FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item.label) })
                }
            }

            Spacer(Modifier.height(14.dp))
            if (filteredDocs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(84.dp).clip(RoundedCornerShape(22.dp)).background(BrandTealSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = BrandTeal, modifier = Modifier.size(44.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (recentDocs.isEmpty()) "Henüz açılmış belge yok" else "Eşleşen belge bulunamadı",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "PDF, Word, Excel veya Sunum dosyanızı\ndoğrudan İndirilenler'den veya 'Belge Aç' ile açabilirsiniz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSlate
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 92.dp)
                ) {
                    items(filteredDocs, key = { it.localPath }) { doc ->
                        val badgeColor = when (doc.type) {
                            DocType.PDF -> PdfAccent
                            DocType.WORD -> WordAccent
                            DocType.EXCEL -> ExcelAccent
                            DocType.SLIDE -> SlideAccent
                            else -> TextSlate
                        }
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(16.dp))
                                .clickable { activeDoc = doc }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(badgeColor.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(doc.type.shortLabel, color = badgeColor, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    val sizeStr = formatFileSize(doc.sizeBytes)
                                    val metaText = buildString {
                                        append(doc.type.label)
                                        if (sizeStr.isNotEmpty()) append(" • ").append(sizeStr)
                                        append(" • ").append(formatDate(doc.lastOpenedMillis))
                                    }
                                    Text(metaText, style = MaterialTheme.typography.bodySmall, color = TextSlate, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = {
                                    val next = recentDocs.map {
                                        if (it.localPath == doc.localPath) it.copy(isFavorite = !it.isFavorite) else it
                                    }
                                    recentDocs = next
                                    store.save(next)
                                }) {
                                    Icon(
                                        if (doc.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = "Favori",
                                        tint = if (doc.isFavorite) Color(0xFFF59E0B) else Color(0xFF94A3B8)
                                    )
                                }
                                IconButton(onClick = {
                                    runCatching { File(doc.localPath).delete() }
                                    val next = recentDocs.filterNot { it.localPath == doc.localPath }
                                    recentDocs = next
                                    store.save(next)
                                }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Kaldır", tint = Color(0xFF94A3B8))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var nightReading by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var showJumpDialog by remember { mutableStateOf(false) }
    val renderMutex = remember { Mutex() }

    val pageCache = remember(file.absolutePath) {
        object : LruCache<Int, Bitmap>(32 * 1024) {
            override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    DisposableEffect(file.absolutePath) {
        try {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val pdfRenderer = PdfRenderer(descriptor)
            pfd = descriptor
            renderer = pdfRenderer
            pageCount = pdfRenderer.pageCount
        } catch (e: Exception) {
            errorMsg = "PDF okunurken hata oluştu: ${e.localizedMessage ?: "Bilinmeyen hata"}"
        }
        onDispose {
            pageCache.evictAll()
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, maxOf(1, pageCount)) }
    }
    val invertMatrix = remember {
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    Column {
                        Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        if (pageCount > 0) {
                            Text("PDF • $pageCount sayfa • ${(scale * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = BrandTeal)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                },
                actions = {
                    IconButton(onClick = { nightReading = !nightReading }) {
                        Icon(if (nightReading) Icons.Default.LightMode else Icons.Default.DarkMode, contentDescription = "Gece Modu")
                    }
                    IconButton(onClick = onShare) {
                        Icon(Icons.Default.Share, contentDescription = "Paylaş")
                    }
                }
            )
        }
    ) { padding ->
        val screenWidthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(if (nightReading) Color(0xFF0F172A) else Color(0xFFE2E8F0))
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f; offsetX = 0f; offsetY = 0f
                        } else {
                            scale = 2.2f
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
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val newScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                                scale = newScale
                                if (newScale > 1.02f) {
                                    val maxX = screenWidthPx * (newScale - 1f) * 0.65f
                                    offsetX = (offsetX + panChange.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + panChange.y).coerceIn(-400f * newScale, 400f * newScale)
                                } else {
                                    offsetX = 0f; offsetY = 0f
                                }
                                event.changes.forEach { it.consume() }
                            } else if (pressedCount == 1 && scale > 1.05f) {
                                val panChange = event.calculatePan()
                                val maxX = screenWidthPx * (scale - 1f) * 0.65f
                                offsetX = (offsetX + panChange.x).coerceIn(-maxX, maxX)
                                if (kotlin.math.abs(panChange.x) > kotlin.math.abs(panChange.y) * 0.8f) {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                pageCount == 0 -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 76.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offsetX
                                translationY = offsetY
                            }
                    ) {
                        items(pageCount) { pageIndex ->
                            PdfPageCard(
                                renderer = renderer!!,
                                pageIndex = pageIndex,
                                targetWidthPx = (screenWidthPx * 1.9f).toInt().coerceIn(1080, 2100),
                                renderMutex = renderMutex,
                                cache = pageCache,
                                colorFilter = if (nightReading) ColorFilter.colorMatrix(invertMatrix) else null
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color(0xE6FFFFFF),
                            shadowElevation = 4.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        scale = (scale - 0.35f).coerceAtLeast(1f)
                                        if (scale <= 1.02f) { offsetX = 0f; offsetY = 0f }
                                    },
                                    modifier = Modifier.size(38.dp)
                                ) { Icon(Icons.Default.Remove, contentDescription = "Küçült", tint = BrandTeal) }
                                Text(
                                    "${(scale * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { scale = 1f; offsetX = 0f; offsetY = 0f }.padding(horizontal = 4.dp)
                                )
                                IconButton(
                                    onClick = { scale = (scale + 0.35f).coerceAtMost(4.5f) },
                                    modifier = Modifier.size(38.dp)
                                ) { Icon(Icons.Default.Add, contentDescription = "Büyüt", tint = BrandTeal) }
                            }
                        }

                        Surface(
                            onClick = { showJumpDialog = true },
                            shape = RoundedCornerShape(24.dp),
                            color = BrandTeal.copy(alpha = 0.94f),
                            shadowElevation = 4.dp
                        ) {
                            Text(
                                "Sayfa $currentPage / $pageCount",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                            )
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
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Sayfa numarası (1 - $pageCount)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    input.toIntOrNull()?.coerceIn(1, pageCount)?.let { target ->
                        scope.launch { listState.scrollToItem(target - 1) }
                    }
                    showJumpDialog = false
                }) { Text("Git") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("İptal") } }
        )
    }
}

@Composable
private fun PdfPageCard(
    renderer: PdfRenderer,
    pageIndex: Int,
    targetWidthPx: Int,
    renderMutex: Mutex,
    cache: LruCache<Int, Bitmap>,
    colorFilter: ColorFilter?
) {
    var bitmap by remember(pageIndex) { mutableStateOf(cache.get(pageIndex)) }
    LaunchedEffect(pageIndex) {
        if (bitmap == null) {
            bitmap = withContext(Dispatchers.IO) {
                cache.get(pageIndex) ?: renderMutex.withLock {
                    cache.get(pageIndex) ?: runCatching {
                        renderer.openPage(pageIndex).use { page ->
                            val ratio = page.height.toFloat() / maxOf(1, page.width)
                            val h = (targetWidthPx * ratio).toInt().coerceAtLeast(100)
                            val bmp = Bitmap.createBitmap(targetWidthPx, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            cache.put(pageIndex, bmp)
                            bmp
                        }
                    }.getOrNull()
                }
            }
        }
    }
    Card(
        shape = RoundedCornerShape(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Sayfa ${pageIndex + 1}",
                contentScale = ContentScale.FillWidth,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Box(modifier = Modifier.fillMaxWidth().height(420.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.5.dp)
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

    LaunchedEffect(file.absolutePath, darkReading) {
        htmlContent = null
        errorMsg = null
        try {
            htmlContent = withContext(Dispatchers.IO) {
                DocxA4Parser.parseToA4Html(file, fileName, darkReading)
            }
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
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { q -> searchQuery = q; webViewRef?.findAllAsync(q) },
                            placeholder = { Text("Belgede ara...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text("Word • A4 Sayfa Düzeni", style = MaterialTheme.typography.labelSmall, color = WordAccent)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                },
                actions = {
                    if (searchOpen) {
                        IconButton(onClick = { webViewRef?.findNext(true) }) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Sonraki") }
                        IconButton(onClick = { searchOpen = false; searchQuery = ""; webViewRef?.clearMatches() }) { Icon(Icons.Default.Close, contentDescription = "Kapat") }
                    } else {
                        IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, contentDescription = "Ara") }
                        IconButton(onClick = { darkReading = !darkReading }) {
                            Icon(if (darkReading) Icons.Default.LightMode else Icons.Default.DarkMode, contentDescription = "Tema")
                        }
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
                else -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.javaScriptEnabled = false
                            settings.allowFileAccess = false
                            webViewRef = this
                        }
                    },
                    update = { wv -> wv.loadDataWithBaseURL(null, htmlContent!!, "text/html", "UTF-8", null) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlideViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    var htmlContent by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        try {
            htmlContent = withContext(Dispatchers.IO) { PptxParser.parseToHtml(file, fileName) }
        } catch (e: Exception) {
            errorMsg = "Sunum açılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    Column {
                        Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text("Sunum Görüntüleyici", style = MaterialTheme.typography.labelSmall, color = SlideAccent)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                },
                actions = {
                    IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Paylaş") }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                htmlContent == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                else -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.javaScriptEnabled = false
                            settings.allowFileAccess = false
                        }
                    },
                    update = { wv -> wv.loadDataWithBaseURL(null, htmlContent!!, "text/html", "UTF-8", null) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExcelViewerScreen(file: File, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    var workbook by remember { mutableStateOf<ExcelWorkbook?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedSheet by remember { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var zoomFactor by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(file.absolutePath) {
        try {
            workbook = withContext(Dispatchers.IO) { XlsxParser.parse(file, fileName) }
        } catch (e: Exception) {
            errorMsg = "Excel dosyası okunamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Tabloda ara...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text("Excel Tablosu", style = MaterialTheme.typography.labelSmall, color = ExcelAccent)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                },
                actions = {
                    if (searchOpen) {
                        IconButton(onClick = { searchOpen = false; query = "" }) { Icon(Icons.Default.Close, contentDescription = "Kapat") }
                    } else {
                        IconButton(onClick = { zoomFactor = if (zoomFactor >= 1.35f) 0.85f else zoomFactor + 0.25f }) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Yakınlaştır")
                        }
                        IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, contentDescription = "Ara") }
                        IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Paylaş") }
                    }
                }
            )
        },
        bottomBar = {
            val sheets = workbook?.sheets.orEmpty()
            if (sheets.size > 1) {
                ScrollableTabRow(selectedTabIndex = selectedSheet.coerceIn(0, sheets.lastIndex), edgePadding = 12.dp) {
                    sheets.forEachIndexed { idx, sheet ->
                        Tab(selected = selectedSheet == idx, onClick = { selectedSheet = idx }, text = { Text(sheet.name, maxLines = 1) })
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                workbook == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                workbook!!.note != null -> Text(workbook!!.note!!, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                workbook!!.sheets.isEmpty() -> Text("Bu Excel dosyasında sayfa bulunamadı.", modifier = Modifier.align(Alignment.Center).padding(24.dp))
                else -> {
                    val sheet = workbook!!.sheets[selectedSheet.coerceIn(0, workbook!!.sheets.lastIndex)]
                    val hScroll = rememberScrollState()
                    val qLower = query.trim().lowercase()
                    val colW = (124 * zoomFactor).dp
                    val fontSp = (12.5f * zoomFactor).sp
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(hScroll).background(Color(0xFFECFDF5))) {
                            Box(Modifier.width(46.dp).height(34.dp).border(0.5.dp, Color(0xFFCBD5E1)), contentAlignment = Alignment.Center) {
                                Text("#", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                            for (c in 0 until sheet.columnCount) {
                                Box(Modifier.width(colW).height(34.dp).border(0.5.dp, Color(0xFFCBD5E1)), contentAlignment = Alignment.Center) {
                                    Text(XlsxParser.columnIndexToName(c), fontWeight = FontWeight.Bold, color = ExcelAccent, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(sheet.rows) { rowIdx, row ->
                                Row(modifier = Modifier.horizontalScroll(hScroll).background(if (rowIdx == 0) Color(0xFFF8FAFC) else Color.White)) {
                                    Box(
                                        Modifier.width(46.dp).heightIn(min = 38.dp).background(Color(0xFFF1F5F9)).border(0.5.dp, Color(0xFFE2E8F0)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("${rowIdx + 1}", style = MaterialTheme.typography.labelSmall, color = TextSlate)
                                    }
                                    row.forEach { cell ->
                                        val hit = qLower.isNotEmpty() && cell.lowercase().contains(qLower)
                                        Box(
                                            Modifier.width(colW).heightIn(min = 38.dp)
                                                .background(if (hit) Color(0xFFFEF08A) else Color.Transparent)
                                                .border(0.5.dp, Color(0xFFE2E8F0))
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                cell,
                                                fontSize = fontSp,
                                                fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 4,
                                                overflow = TextOverflow.Ellipsis
                                            )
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

private class RecentDocsStore(context: Context) {
    private val prefs = context.getSharedPreferences("epdf_recents_v2", Context.MODE_PRIVATE)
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
            arr.put(JSONObject().apply {
                put("path", d.localPath); put("name", d.name); put("type", d.type.name)
                put("size", d.sizeBytes); put("time", d.lastOpenedMillis); put("fav", d.isFavorite)
            })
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
              .a4-page {
                width: 794px; min-height: 1123px; margin: 0 auto 20px; padding: $pad;
                background: $paperBg; color: $fg;
                box-shadow: 0 4px 20px rgba(15,23,42,0.16); border-radius: 3px;
                font-size: 14.5px; line-height: 1.45; word-wrap: break-word;
              }
              h1 { font-size: 24px; margin: 12px 0 8px; font-weight: 700; }
              h2 { font-size: 19px; margin: 10px 0 6px; font-weight: 700; }
              h3 { font-size: 16px; margin: 8px 0 5px; font-weight: 600; }
              p { margin: 0 0 8px; }
              .list-item { display: list-item; list-style-type: disc; margin-left: 26px; }
              table { border-collapse: collapse; width: 100%; margin: 10px 0; table-layout: auto; }
              td { border: 1px solid $border; padding: 6px 8px; vertical-align: top; }
              img { max-width: 100%; height: auto; display: inline-block; margin: 6px 0; }
              .banner { background: #F0FDFA; color: #134E4A; border-left: 4px solid #0F766E; padding: 10px 12px; margin-bottom: 14px; font-family: sans-serif; font-size: 13px; }
              .plain { white-space: pre-wrap; font-family: monospace; font-size: 13.5px; }
            </style></head><body>$pagesHtml</body></html>"""
    }

    private fun parseDocxZip(file: File): Pair<String, List<Int>> {
        var docXml: ByteArray? = null
        var relsXml: ByteArray? = null
        val media = mutableMapOf<String, ByteArray>()
        ZipInputStream(FileInputStream(file)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory) {
                    when {
                        e.name.equals("word/document.xml", true) -> docXml = zis.readBytes()
                        e.name.equals("word/_rels/document.xml.rels", true) -> relsXml = zis.readBytes()
                        e.name.startsWith("word/media/", true) -> media[e.name.lowercase()] = zis.readBytes()
                    }
                }
                e = zis.nextEntry
            }
        }
        val rels = relsXml?.let { parseRels(it) }.orEmpty()
        return docXml?.let { convertXml(ByteArrayInputStream(it), rels, media) }
            ?: ("<div class='a4-page'><p>Word içeriği okunamadı.</p></div>" to listOf(72, 72, 72, 72))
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

    private fun convertXml(stream: InputStream, rels: Map<String, String>, media: Map<String, ByteArray>): Pair<String, List<Int>> {
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(stream, "UTF-8") }
        val out = StringBuilder("<div class='a4-page'>")
        val pBuf = StringBuilder()
        var margins = listOf(72, 72, 72, 72)

        var inTbl = false; var inTcPr = false; var inP = false; var inPPr = false; var inR = false; var inRPr = false
        var tcSpan = 1; var tcFill = ""; var tcOpened = false
        var pStyle = ""; var pAlign = ""; var pIndLeft = 0; var pIsList = false
        var b = false; var it = false; var u = false; var strike = false; var rColor = ""; var rSizePt = 0f; var rBg = ""

        fun attr(name: String): String? =
            p.getAttributeValue(null, name)
                ?: p.getAttributeValue("http://schemas.openxmlformats.org/wordprocessingml/2006/main", name)
                ?: p.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", name)

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "pgMar" -> {
                        val top = ((attr("top")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120)
                        val right = ((attr("right")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120)
                        val bottom = ((attr("bottom")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120)
                        val left = ((attr("left")?.toIntOrNull() ?: 1440) / 20f * 1.33f).toInt().coerceIn(28, 120)
                        margins = listOf(top, right, bottom, left)
                    }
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
                            out.append("<td$spanAttr$styleAttr>")
                            tcOpened = true
                        }
                        inP = true; pStyle = ""; pAlign = ""; pIndLeft = 0; pIsList = false; pBuf.setLength(0)
                    }
                    "pPr" -> if (inP) inPPr = true
                    "pStyle" -> if (inPPr) pStyle = attr("val").orEmpty()
                    "jc" -> if (inPPr) pAlign = when (attr("val")) {
                        "center" -> "center"; "right" -> "right"; "both" -> "justify"; else -> "left"
                    }
                    "ind" -> if (inPPr) pIndLeft = ((attr("left")?.toIntOrNull() ?: 0) / 20f * 1.2f).toInt().coerceIn(0, 180)
                    "numPr" -> if (inPPr) pIsList = true
                    "r" -> { inR = true; b = false; it = false; u = false; strike = false; rColor = ""; rSizePt = 0f; rBg = "" }
                    "rPr" -> if (inR) inRPr = true
                    "b" -> if (inRPr && attr("val") != "0" && attr("val") != "false") b = true
                    "i" -> if (inRPr && attr("val") != "0" && attr("val") != "false") it = true
                    "u" -> if (inRPr && attr("val") != "none") u = true
                    "strike" -> if (inRPr) strike = true
                    "color" -> if (inRPr) {
                        val c = attr("val").orEmpty()
                        if (c.length == 6 && !c.equals("auto", true)) rColor = "#$c"
                    }
                    "sz" -> if (inRPr) rSizePt = (attr("val")?.toFloatOrNull() ?: 0f) / 2f
                    "blip" -> if (inP) {
                        val rId = attr("embed")
                        val target = rId?.let { rels[it] }
                        val key = target?.let { if (it.startsWith("word/", true)) it.lowercase() else "word/${it.removePrefix("/")}".lowercase() }
                        val imgBytes = key?.let { media[it] }
                        if (imgBytes != null) {
                            val ext = key.substringAfterLast('.', "png")
                            val mime = if (ext == "jpg" || ext == "jpeg") "image/jpeg" else "image/$ext"
                            val b64 = Base64.encodeToString(imgBytes, Base64.NO_WRAP)
                            pBuf.append("<img src='data:$mime;base64,$b64'/>")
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
                        if (attr("type") == "page" && !inTbl) {
                            out.append("<p>$pBuf</p></div><div class='a4-page'>")
                            pBuf.setLength(0)
                        } else pBuf.append("<br/>")
                    }
                    "tab" -> if (inP) pBuf.append("&nbsp;&nbsp;&nbsp;&nbsp;")
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "tcPr" -> inTcPr = false
                    "pPr" -> inPPr = false; "rPr" -> inRPr = false; "r" -> inR = false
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
                    "tc" -> if (inTbl) {
                        if (!tcOpened) out.append("<td>")
                        out.append("</td>")
                        tcOpened = false
                    }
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
        val raw = String(file.readBytes(), Charset.forName("UTF-16LE"))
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

private object PptxParser {
    fun parseToHtml(file: File, fileName: String): String {
        if (!fileName.lowercase().endsWith(".pptx")) {
            return "<!DOCTYPE html><html><body style='font-family:sans-serif;padding:24px;'>Eski .ppt formatı doğrudan desteklenmiyor. Lütfen .pptx olarak kaydedin.</body></html>"
        }
        val slides = mutableMapOf<Int, ByteArray>()
        val slideRels = mutableMapOf<Int, ByteArray>()
        val media = mutableMapOf<String, ByteArray>()

        ZipInputStream(FileInputStream(file)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory) {
                    val mSlide = Regex("ppt/slides/slide(\\d+)\\.xml", RegexOption.IGNORE_CASE).matchEntire(e.name)
                    val mRel = Regex("ppt/slides/_rels/slide(\\d+)\\.xml\\.rels", RegexOption.IGNORE_CASE).matchEntire(e.name)
                    when {
                        mSlide != null -> slides[mSlide.groupValues[1].toInt()] = zis.readBytes()
                        mRel != null -> slideRels[mRel.groupValues[1].toInt()] = zis.readBytes()
                        e.name.startsWith("ppt/media/", true) -> media[e.name.lowercase()] = zis.readBytes()
                    }
                }
                e = zis.nextEntry
            }
        }

        val sortedNums = slides.keys.sorted()
        val body = StringBuilder()
        sortedNums.forEachIndexed { idx, num ->
            val rels = slideRels[num]?.let { parseRels(it) }.orEmpty()
            val slideHtml = renderSlideXml(slides[num]!!, rels, media)
            body.append("<div class='slide'><div class='slide-num'>Slayt ${idx + 1} / ${sortedNums.size}</div>$slideHtml</div>")
        }

        return """<!DOCTYPE html><html lang="tr"><head><meta charset="utf-8"/>
            <meta name="viewport" content="width=980, initial-scale=0.38, minimum-scale=0.25, maximum-scale=4.0, user-scalable=yes"/>
            <style>
              body { margin: 0; padding: 18px 14px 48px; background: #E2E8F0; font-family: -apple-system, Roboto, sans-serif; }
              .slide { position: relative; width: 920px; min-height: 518px; margin: 0 auto 22px; padding: 42px 48px 36px;
                background: #FFFFFF; color: #0F172A; border-radius: 10px; box-shadow: 0 4px 18px rgba(15,23,42,0.14); box-sizing: border-box; }
              .slide-num { position: absolute; top: 12px; right: 16px; background: #FEF3C7; color: #92400E; padding: 3px 10px; border-radius: 12px; font-size: 12px; font-weight: 700; }
              p { margin: 0 0 12px; font-size: 20px; line-height: 1.45; }
              p:first-of-type { font-size: 28px; font-weight: 700; color: #0F766E; margin-bottom: 18px; }
              img { max-width: 100%; max-height: 360px; object-fit: contain; display: block; margin: 12px auto; border-radius: 6px; }
              table { border-collapse: collapse; width: 100%; margin: 12px 0; font-size: 16px; }
              td { border: 1px solid #CBD5E1; padding: 8px 10px; }
            </style></head><body>$body</body></html>"""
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

    private fun renderSlideXml(bytes: ByteArray, rels: Map<String, String>, media: Map<String, ByteArray>): String {
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        val out = StringBuilder()
        val pBuf = StringBuilder()
        var inP = false; var inTbl = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "tbl" -> { inTbl = true; out.append("<table>") }
                    "tr" -> if (inTbl) out.append("<tr>")
                    "tc" -> if (inTbl) out.append("<td>")
                    "p" -> { inP = true; pBuf.setLength(0) }
                    "t" -> if (inP) pBuf.append(p.nextText().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
                    "blip" -> {
                        val rId = p.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "embed")
                            ?: p.getAttributeValue(null, "embed")
                        val target = rId?.let { rels[it] }
                        val key = target?.replace("../", "ppt/")?.lowercase()
                        val imgBytes = key?.let { media[it] }
                        if (imgBytes != null) {
                            val ext = key.substringAfterLast('.', "png")
                            val mime = if (ext == "jpg" || ext == "jpeg") "image/jpeg" else "image/$ext"
                            out.append("<img src='data:$mime;base64,${Base64.encodeToString(imgBytes, Base64.NO_WRAP)}'/>")
                        }
                    }
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "p" -> if (inP) {
                        if (pBuf.isNotBlank()) out.append("<p>$pBuf</p>")
                        inP = false
                    }
                    "tc" -> if (inTbl) out.append("</td>")
                    "tr" -> if (inTbl) out.append("</tr>")
                    "tbl" -> if (inTbl) { inTbl = false; out.append("</table>") }
                }
            }
            ev = p.next()
        }
        return out.toString()
    }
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
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(FileInputStream(file)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory && (e.name == "xl/sharedStrings.xml" || e.name == "xl/workbook.xml" ||
                        e.name == "xl/_rels/workbook.xml.rels" || e.name.startsWith("xl/worksheets/sheet"))) {
                    entries[e.name] = zis.readBytes()
                }
                e = zis.nextEntry
            }
        }
        val shared = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) }.orEmpty()
        val rels = entries["xl/_rels/workbook.xml.rels"]?.let { parseRels(it) }.orEmpty()
        val defs = entries["xl/workbook.xml"]?.let { parseWorkbook(it) }.orEmpty()
        val sheets = mutableListOf<ExcelSheet>()
        defs.forEach { (name, rId) ->
            val target = rels[rId] ?: return@forEach
            val path = when {
                target.startsWith("/xl/") -> target.removePrefix("/")
                target.startsWith("xl/") -> target
                else -> "xl/$target"
            }
            entries[path]?.let { sheets.add(parseSheet(name, it, shared)) }
        }
        if (sheets.isEmpty()) {
            entries.keys.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }.sorted()
                .forEachIndexed { i, p -> sheets.add(parseSheet("Sayfa ${i + 1}", entries[p]!!, shared)) }
        }
        return ExcelWorkbook(sheets)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val res = mutableListOf<String>()
        val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var inSi = false; val sb = StringBuilder()
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                if (p.name == "si") { inSi = true; sb.setLength(0) } else if (p.name == "t" && inSi) sb.append(p.nextText())
            } else if (ev == XmlPullParser.END_TAG && p.name == "si" && inSi) {
                res.add(sb.toString()); inSi = false
            }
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
        var colIdx = 0; var cType = ""; var inC = false; var maxCol = 0
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> { if (rows.size >= 1500) break; cur = mutableMapOf(); rows.add(cur) }
                    "c" -> {
                        inC = true
                        colIdx = colRefToIndex(p.getAttributeValue(null, "r").orEmpty())
                        if (colIdx + 1 > maxCol) maxCol = colIdx + 1
                        cType = p.getAttributeValue(null, "t").orEmpty()
                    }
                    "v" -> if (inC) {
                        val raw = p.nextText()
                        cur?.put(colIdx, when (cType) {
                            "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: raw
                            "b" -> if (raw == "1") "DOĞRU" else "YANLIŞ"
                            else -> raw
                        })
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
        for (ch in ref) {
            if (ch in 'A'..'Z') idx = idx * 26 + (ch - 'A' + 1)
            else if (ch in 'a'..'z') idx = idx * 26 + (ch - 'a' + 1)
            else break
        }
        return (idx - 1).coerceAtLeast(0)
    }

    fun columnIndexToName(index: Int): String {
        var n = index + 1; val sb = StringBuilder()
        while (n > 0) { val rem = (n - 1) % 26; sb.insert(0, ('A' + rem)); n = (n - 1) / 26 }
        return sb.toString()
    }
}

private fun detectDocType(name: String, mime: String?): DocType {
    val l = name.lowercase(Locale.ROOT)
    val m = mime?.lowercase(Locale.ROOT).orEmpty()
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
