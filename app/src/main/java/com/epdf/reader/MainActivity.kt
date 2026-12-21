package com.epdf.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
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
private val TextSlate = Color(0xFF475569)
private val CanvasBg = Color(0xFFF8FAFC)

private enum class DocType(val label: String, val shortLabel: String) {
    PDF("PDF Belgesi", "PDF"),
    WORD("Word Belgesi", "DOC"),
    EXCEL("Excel Tablosu", "XLS"),
    TEXT("Metin Belgesi", "TXT"),
    UNKNOWN("Belge", "FILE")
}

private enum class HomeFilter(val label: String) {
    ALL("Tümü"),
    PDF("PDF"),
    WORD("Word"),
    EXCEL("Excel"),
    FAVORITES("Favoriler")
}

private data class RecentDoc(
    val uriString: String,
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
    private val incomingUriState = mutableStateOf<Uri?>(null)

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
                    incomingUri = incomingUriState.value,
                    onIncomingConsumed = { incomingUriState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            incomingUriState.value = intent.data
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EPdfApp(incomingUri: Uri?, onIncomingConsumed: () -> Unit) {
    val context = LocalContext.current
    val store = remember { RecentDocsStore(context) }
    var recentDocs by remember { mutableStateOf(store.load()) }
    var activeDoc by remember { mutableStateOf<RecentDoc?>(null) }
    var filter by remember { mutableStateOf(HomeFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    fun openUri(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val meta = queryDocMetadata(context, uri)
        val existingFav = recentDocs.find { it.uriString == meta.uriString }?.isFavorite ?: false
        val updatedDoc = meta.copy(isFavorite = existingFav)
        val updatedList = listOf(updatedDoc) + recentDocs.filterNot { it.uriString == updatedDoc.uriString }
        recentDocs = updatedList
        store.save(updatedList)
        activeDoc = updatedDoc
    }

    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            openUri(incomingUri)
            onIncomingConsumed()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) openUri(uri) }

    fun shareDoc(doc: RecentDoc) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_STREAM, Uri.parse(doc.uriString))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Belgeyi Paylaş"))
    }

    val opened = activeDoc
    if (opened != null) {
        val uri = Uri.parse(opened.uriString)
        when (opened.type) {
            DocType.PDF -> PdfViewerScreen(uri, opened.name, { activeDoc = null }, { shareDoc(opened) })
            DocType.EXCEL -> ExcelViewerScreen(uri, opened.name, { activeDoc = null }, { shareDoc(opened) })
            else -> WordViewerScreen(uri, opened.name, { activeDoc = null }, { shareDoc(opened) })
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
                            Text(
                                "ePDF",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("e PDF", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Çevrimdışı PDF • Word • Excel",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSlate
                            )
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
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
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
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text(item.label) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            if (filteredDocs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(84.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(BrandTealSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Description,
                                contentDescription = null,
                                tint = BrandTeal,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (recentDocs.isEmpty()) "Henüz açılmış belge yok" else "Eşleşen belge bulunamadı",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Sağ alttaki 'Belge Aç' butonundan PDF, Word\nveya Excel dosyanızı çevrimdışı açabilirsiniz.",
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
                    items(filteredDocs, key = { it.uriString }) { doc ->
                        val badgeColor = when (doc.type) {
                            DocType.PDF -> PdfAccent
                            DocType.WORD -> WordAccent
                            DocType.EXCEL -> ExcelAccent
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
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(badgeColor.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        doc.type.shortLabel,
                                        color = badgeColor,
                                        fontWeight = FontWeight.ExtraBold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        doc.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val sizeStr = formatFileSize(doc.sizeBytes)
                                    val metaText = buildString {
                                        append(doc.type.label)
                                        if (sizeStr.isNotEmpty()) append(" • ").append(sizeStr)
                                        append(" • ").append(formatDate(doc.lastOpenedMillis))
                                    }
                                    Text(
                                        metaText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = {
                                    val next = recentDocs.map {
                                        if (it.uriString == doc.uriString) it.copy(isFavorite = !it.isFavorite) else it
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
                                    val next = recentDocs.filterNot { it.uriString == doc.uriString }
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
private fun PdfViewerScreen(uri: Uri, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var nightReading by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var showJumpDialog by remember { mutableStateOf(false) }
    val renderMutex = remember { Mutex() }

    val pageCache = remember(uri) {
        object : LruCache<Int, Bitmap>(24 * 1024) {
            override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    DisposableEffect(uri) {
        try {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            if (descriptor != null) {
                val pdfRenderer = PdfRenderer(descriptor)
                pfd = descriptor
                renderer = pdfRenderer
                pageCount = pdfRenderer.pageCount
            } else {
                errorMsg = "PDF dosyası açılamadı."
            }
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
                            Text("PDF • $pageCount sayfa", style = MaterialTheme.typography.labelSmall, color = BrandTeal)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(if (nightReading) Color(0xFF0F172A) else Color(0xFFE2E8F0))
        ) {
            when {
                errorMsg != null -> Text(errorMsg!!, modifier = Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                pageCount == 0 -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                else -> {
                    val screenWidthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = {
                                    if (scale > 1.1f) { scale = 1f; offsetX = 0f } else { scale = 2.0f }
                                })
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (scale * zoom).coerceIn(1f, 3.5f)
                                    scale = newScale
                                    offsetX = if (newScale > 1f) (offsetX + pan.x).coerceIn(-500f * newScale, 500f * newScale) else 0f
                                }
                            }
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX }
                    ) {
                        items(pageCount) { pageIndex ->
                            PdfPageCard(
                                renderer = renderer!!,
                                pageIndex = pageIndex,
                                targetWidthPx = (screenWidthPx * 1.35f).toInt().coerceIn(720, 1650),
                                renderMutex = renderMutex,
                                cache = pageCache,
                                colorFilter = if (nightReading) ColorFilter.colorMatrix(invertMatrix) else null
                            )
                        }
                    }
                    Surface(
                        onClick = { showJumpDialog = true },
                        shape = RoundedCornerShape(24.dp),
                        color = BrandTeal.copy(alpha = 0.92f),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)
                    ) {
                        Text(
                            "Sayfa $currentPage / $pageCount",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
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
            val rendered = withContext(Dispatchers.IO) {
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
            bitmap = rendered
        }
    }
    Card(
        shape = RoundedCornerShape(10.dp),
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
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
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
private fun WordViewerScreen(uri: Uri, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    val context = LocalContext.current
    var darkReading by remember { mutableStateOf(false) }
    var htmlContent by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(uri, darkReading) {
        htmlContent = null
        errorMsg = null
        try {
            htmlContent = withContext(Dispatchers.IO) {
                DocxParser.parseToHtml(context, uri, fileName, darkReading)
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
                            Text("Word Belgesi", style = MaterialTheme.typography.labelSmall, color = WordAccent)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                },
                actions = {
                    if (searchOpen) {
                        IconButton(onClick = { webViewRef?.findNext(true) }) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Sonraki")
                        }
                        IconButton(onClick = { searchOpen = false; searchQuery = ""; webViewRef?.clearMatches() }) {
                            Icon(Icons.Default.Close, contentDescription = "Kapat")
                        }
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
private fun ExcelViewerScreen(uri: Uri, fileName: String, onBack: () -> Unit, onShare: () -> Unit) {
    val context = LocalContext.current
    var workbook by remember { mutableStateOf<ExcelWorkbook?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedSheet by remember { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(uri) {
        try {
            workbook = withContext(Dispatchers.IO) { XlsxParser.parse(context, uri, fileName) }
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
                        IconButton(onClick = { searchOpen = false; query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Kapat")
                        }
                    } else {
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
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(hScroll).background(Color(0xFFECFDF5))) {
                            Box(Modifier.width(48.dp).height(34.dp).border(0.5.dp, Color(0xFFCBD5E1)), contentAlignment = Alignment.Center) {
                                Text("#", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                            for (c in 0 until sheet.columnCount) {
                                Box(Modifier.width(124.dp).height(34.dp).border(0.5.dp, Color(0xFFCBD5E1)), contentAlignment = Alignment.Center) {
                                    Text(XlsxParser.columnIndexToName(c), fontWeight = FontWeight.Bold, color = ExcelAccent, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(sheet.rows) { rowIdx, row ->
                                Row(modifier = Modifier.horizontalScroll(hScroll).background(if (rowIdx == 0) Color(0xFFF8FAFC) else Color.White)) {
                                    Box(
                                        Modifier.width(48.dp).heightIn(min = 38.dp).background(Color(0xFFF1F5F9)).border(0.5.dp, Color(0xFFE2E8F0)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("${rowIdx + 1}", style = MaterialTheme.typography.labelSmall, color = TextSlate)
                                    }
                                    row.forEach { cell ->
                                        val hit = qLower.isNotEmpty() && cell.lowercase().contains(qLower)
                                        Box(
                                            Modifier.width(124.dp).heightIn(min = 38.dp)
                                                .background(if (hit) Color(0xFFFEF08A) else Color.Transparent)
                                                .border(0.5.dp, Color(0xFFE2E8F0))
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                cell,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 3,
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
    private val prefs = context.getSharedPreferences("epdf_recents", Context.MODE_PRIVATE)
    fun load(): List<RecentDoc> {
        val raw = prefs.getString("docs_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val t = runCatching { DocType.valueOf(o.optString("type")) }.getOrDefault(DocType.UNKNOWN)
                    add(RecentDoc(o.getString("uri"), o.getString("name"), t, o.optLong("size", -1L), o.optLong("time", 0L), o.optBoolean("fav", false)))
                }
            }.sortedByDescending { it.lastOpenedMillis }
        }.getOrDefault(emptyList())
    }
    fun save(docs: List<RecentDoc>) {
        val arr = JSONArray()
        docs.take(40).forEach { d ->
            arr.put(JSONObject().apply {
                put("uri", d.uriString); put("name", d.name); put("type", d.type.name)
                put("size", d.sizeBytes); put("time", d.lastOpenedMillis); put("fav", d.isFavorite)
            })
        }
        prefs.edit().putString("docs_json", arr.toString()).apply()
    }
}

private object DocxParser {
    fun parseToHtml(context: Context, uri: Uri, fileName: String, darkMode: Boolean): String {
        val lower = fileName.lowercase()
        val body = when {
            lower.endsWith(".docx") -> parseDocxZip(context, uri)
            lower.endsWith(".doc") -> parseLegacyDoc(context, uri)
            else -> "<pre class='plain'>${escapeHtml(context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty())}</pre>"
        }
        val bg = if (darkMode) "#0F172A" else "#FFFFFF"
        val fg = if (darkMode) "#F1F5F9" else "#0F172A"
        val border = if (darkMode) "#334155" else "#E2E8F0"
        val headBg = if (darkMode) "#1E293B" else "#F8FAFC"
        return """<!DOCTYPE html><html lang="tr"><head><meta charset="utf-8"/>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=5.0"/>
            <style>body{margin:0;padding:18px 16px 48px;background:$bg;color:$fg;font-family:-apple-system,Roboto,sans-serif;font-size:15px;line-height:1.65;}
            h1{font-size:22px;margin:16px 0 8px;}h2{font-size:18px;margin:14px 0 6px;}h3{font-size:16px;margin:12px 0 6px;}
            p{margin:0 0 10px;}.table-wrap{overflow-x:auto;margin:12px 0;}table{border-collapse:collapse;width:100%;font-size:14px;}
            td{border:1px solid $border;padding:8px 10px;}tr:first-child td{background:$headBg;font-weight:600;}
            .banner{background:$headBg;border-left:4px solid #0F766E;padding:10px;margin-bottom:14px;font-size:13px;}
            .plain{white-space:pre-wrap;font-family:monospace;font-size:14px;}</style></head><body>$body</body></html>"""
    }

    private fun parseDocxZip(context: Context, uri: Uri): String {
        var docXml: ByteArray? = null
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name.equals("word/document.xml", true)) { docXml = zis.readBytes(); break }
                    entry = zis.nextEntry
                }
            }
        }
        return docXml?.let { convertXml(ByteArrayInputStream(it)) } ?: "<p>Word içeriği okunamadı.</p>"
    }

    private fun convertXml(stream: InputStream): String {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(stream, "UTF-8")
        val out = StringBuilder()
        val pBuf = StringBuilder()
        var inTbl = false; var inP = false; var inR = false; var inPPr = false; var inRPr = false
        var pStyle = ""; var b = false; var it = false; var u = false
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "tbl" -> { inTbl = true; out.append("<div class='table-wrap'><table>") }
                    "tr" -> if (inTbl) out.append("<tr>")
                    "tc" -> if (inTbl) out.append("<td>")
                    "p" -> { inP = true; pStyle = ""; pBuf.setLength(0) }
                    "pPr" -> if (inP) inPPr = true
                    "pStyle" -> if (inPPr) pStyle = parser.getAttributeValue(null, "val")
                        ?: parser.getAttributeValue("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "val") ?: ""
                    "r" -> { inR = true; b = false; it = false; u = false }
                    "rPr" -> if (inR) inRPr = true
                    "b" -> if (inRPr) b = true
                    "i" -> if (inRPr) it = true
                    "u" -> if (inRPr) u = true
                    "t" -> if (inR) {
                        val txt = escapeHtml(parser.nextText())
                        if (txt.isNotEmpty()) {
                            if (b) pBuf.append("<strong>"); if (it) pBuf.append("<em>"); if (u) pBuf.append("<u>")
                            pBuf.append(txt)
                            if (u) pBuf.append("</u>"); if (it) pBuf.append("</em>"); if (b) pBuf.append("</strong>")
                        }
                    }
                    "br" -> if (inP) pBuf.append("<br/>")
                    "tab" -> if (inP) pBuf.append("&nbsp;&nbsp;&nbsp;&nbsp;")
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "pPr" -> inPPr = false; "rPr" -> inRPr = false; "r" -> inR = false
                    "p" -> if (inP) {
                        val tag = when {
                            pStyle.contains("Heading1", true) || pStyle.equals("Title", true) -> "h1"
                            pStyle.contains("Heading2", true) -> "h2"
                            pStyle.contains("Heading3", true) -> "h3"
                            else -> "p"
                        }
                        if (pBuf.isNotBlank()) out.append("<$tag>$pBuf</$tag>")
                        inP = false
                    }
                    "tc" -> if (inTbl) out.append("</td>")
                    "tr" -> if (inTbl) out.append("</tr>")
                    "tbl" -> if (inTbl) { inTbl = false; out.append("</table></div>") }
                }
            }
            ev = parser.next()
        }
        return if (out.isBlank()) "<p>Belgede metin bulunamadı.</p>" else out.toString()
    }

    private fun parseLegacyDoc(context: Context, uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return "<p>Dosya okunamadı.</p>"
        val raw = String(bytes, Charset.forName("UTF-16LE"))
        val lines = Regex("[\\p{L}\\p{N}\\p{P} ]{12,}").findAll(raw).map { it.value.trim() }
            .filter { it.length >= 12 && !it.contains("Root Entry") }.distinct().take(400).toList()
        return buildString {
            append("<div class='banner'>Eski .doc formatı temel metin modunda açıldı. Tam görünüm için .docx önerilir.</div>")
            lines.forEach { append("<p>").append(escapeHtml(it)).append("</p>") }
        }
    }

    private fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

private object XlsxParser {
    fun parse(context: Context, uri: Uri, fileName: String): ExcelWorkbook {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".csv") -> parseCsv(context, uri)
            lower.endsWith(".xlsx") -> parseXlsx(context, uri)
            else -> ExcelWorkbook(emptyList(), "Eski .xls formatı yerine .xlsx veya .csv dosyası açın.")
        }
    }

    private fun parseCsv(context: Context, uri: Uri): ExcelWorkbook {
        val lines = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readLines() }.orEmpty()
        val rows = lines.take(2000).map { line ->
            val sep = if (line.count { it == ';' } > line.count { it == ',' }) ';' else ','
            line.split(sep).map { it.trim().trim('"') }
        }
        val cols = rows.maxOfOrNull { it.size } ?: 0
        return ExcelWorkbook(listOf(ExcelSheet("CSV", rows.map { if (it.size < cols) it + List(cols - it.size) { "" } else it }, cols)))
    }

    private fun parseXlsx(context: Context, uri: Uri): ExcelWorkbook {
        val entries = mutableMapOf<String, ByteArray>()
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory && (e.name == "xl/sharedStrings.xml" || e.name == "xl/workbook.xml" ||
                            e.name == "xl/_rels/workbook.xml.rels" || e.name.startsWith("xl/worksheets/sheet"))) {
                        entries[e.name] = zis.readBytes()
                    }
                    e = zis.nextEntry
                }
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
        l.endsWith(".txt") || m.startsWith("text/") -> DocType.TEXT
        else -> DocType.UNKNOWN
    }
}

private fun queryDocMetadata(context: Context, uri: Uri): RecentDoc {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Belge"
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
            if (c.moveToFirst()) {
                if (nIdx >= 0) c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
            }
        }
    }
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    return RecentDoc(uri.toString(), name, detectDocType(name, mime), size, System.currentTimeMillis())
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.2f MB", bytes / (1024.0 * 1024.0))
}

private fun formatDate(millis: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale("tr", "TR")).format(Date(millis))
