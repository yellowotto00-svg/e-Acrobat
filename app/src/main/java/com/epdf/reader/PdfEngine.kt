package com.epdf.reader

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.Locale

class PdfEngine(val file: File, private val appContext: android.content.Context? = null) : Closeable {
    private val pfd: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(pfd)
    private val renderMutex = Mutex()
    private val textMutex = Mutex()

    val pageCount: Int = renderer.pageCount

    // Default aspect ratio sampled from page 0 so placeholders match exact height immediately
    val defaultAspectRatio: Float = runCatching {
        if (pageCount > 0) {
            renderer.openPage(0).use { p ->
                (p.width.toFloat() / maxOf(1, p.height).toFloat()).coerceIn(0.45f, 2.2f)
            }
        } else 0.707f
    }.getOrDefault(0.707f)

    // 24 MB RAM cache holding fast low-res instant previews (560px wide)
    private val previewCache = object : LruCache<Int, Bitmap>(24 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    // 96 MB RAM cache holding crisp ARGB_8888 pages simultaneously
    private val fastCache = object : LruCache<Int, Bitmap>(96 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    // Separate small cache for crisp high-DPI zoomed page (holds 2 zoomed pages)
    private val hdCache = object : LruCache<Int, Bitmap>(72 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    // Lazy single persistent PDDocument opened ONLY when user long-presses, searches, or copies text
    private var pdfBoxDoc: PDDocument? = null
    private var pdfBoxFailed = false
    private val wordCache = LruCache<Int, List<PdfWordBox>>(24)
    private val ratioCache = java.util.concurrent.ConcurrentHashMap<Int, Float>()
    fun getCachedPreviewPage(pageIndex: Int): Bitmap? = previewCache.get(pageIndex)
    fun getCachedFastPage(pageIndex: Int): Bitmap? = fastCache.get(pageIndex)
    fun getCachedHdPage(pageIndex: Int): Bitmap? = hdCache.get(pageIndex)
    fun getCachedAspectRatio(pageIndex: Int): Float = ratioCache[pageIndex] ?: 0.707f
        suspend fun loadAllPageAspectRatios(): FloatArray = withContext(Dispatchers.IO) { val ratios = FloatArray(pageCount) { defaultAspectRatio }; for (i in 0 until pageCount) { kotlinx.coroutines.currentCoroutineContext().ensureActive(); val c = ratioCache[i]; if (c != null) { ratios[i] = c } else { val r = renderMutex.withLock { runCatching { renderer.openPage(i).use { p -> (p.width.toFloat() / maxOf(1, p.height).toFloat()).coerceIn(0.45f, 2.2f) } }.getOrNull() }; if (r != null) { ratioCache[i] = r; ratios[i] = r }; kotlinx.coroutines.yield() } }; ratios }
            suspend fun renderViewportOverlay(pageIndices: List<Int>, pageTopsPx: FloatArray, pageHeightsPx: FloatArray, pageWidthPx: Float, scrollX: Float, scrollY: Float, viewW: Int, viewH: Int): Bitmap? { if (viewW <= 0 || viewH <= 0 || pageIndices.isEmpty()) return null; return withContext(Dispatchers.IO) { kotlinx.coroutines.currentCoroutineContext().ensureActive(); renderMutex.withLock { kotlinx.coroutines.currentCoroutineContext().ensureActive(); runCatching { val bmp = Bitmap.createBitmap(viewW, viewH, Bitmap.Config.ARGB_8888); bmp.eraseColor(AndroidColor.TRANSPARENT); for (i in pageIndices) { if (i !in 0 until pageCount) continue; val top = pageTopsPx[i] - scrollY; val h = pageHeightsPx[i]; if (top + h < 0f || top > viewH.toFloat()) continue; renderer.openPage(i).use { page -> val matrix = android.graphics.Matrix().apply { postScale(pageWidthPx / maxOf(1, page.width), h / maxOf(1, page.height)); postTranslate(-scrollX, top) }; page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } }; bmp }.getOrNull() } } } 
            
    suspend fun renderPreview(pageIndex: Int): Bitmap? {
        if (pageIndex !in 0 until pageCount) return null
        previewCache.get(pageIndex)?.let { return it }
        fastCache.get(pageIndex)?.let { return it }

        return withContext(Dispatchers.IO) {
            previewCache.get(pageIndex)?.let { return@withContext it }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            renderMutex.withLock {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                previewCache.get(pageIndex)?.let { return@withLock it }
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        ratioCache[pageIndex] = page.width.toFloat() / maxOf(1, page.height)
                        val ratio = page.height.toFloat() / maxOf(1, page.width)
                        val w = 560
                        val h = (w * ratio).toInt().coerceAtLeast(100)
                        val argb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        argb.eraseColor(AndroidColor.WHITE)
                        page.render(argb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        previewCache.put(pageIndex, argb)
                        argb
                    }
                }.getOrNull()
            }
        }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int, highRes: Boolean = false): Bitmap? {
        if (pageIndex !in 0 until pageCount) return null
        val cache = if (highRes) hdCache else fastCache
        cache.get(pageIndex)?.let { return it }

        return withContext(Dispatchers.IO) {
            cache.get(pageIndex)?.let { return@withContext it }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            renderMutex.withLock {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                cache.get(pageIndex)?.let { return@withLock it }
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        ratioCache[pageIndex] = page.width.toFloat() / maxOf(1, page.height)
                        val ratio = page.height.toFloat() / maxOf(1, page.width)
                        val w = if (highRes) targetWidthPx.coerceIn(1200, 3400) else targetWidthPx.coerceIn(960, 1600)
                        val h = (w * ratio).toInt().coerceAtLeast(100)
                        val argb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        argb.eraseColor(AndroidColor.WHITE)
                        page.render(argb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        cache.put(pageIndex, argb)
                        argb
                    }
                }.getOrNull()
            }
        }
    }

    suspend fun renderZoomTile(
        pageIndex: Int,
        tileWidthPx: Int,
        tileHeightPx: Int,
        cropLeftFrac: Float,
        cropTopFrac: Float,
        cropWidthFrac: Float,
        cropHeightFrac: Float
    ): Bitmap? {
        if (pageIndex !in 0 until pageCount) return null
        return withContext(Dispatchers.IO) {
            renderMutex.withLock {
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val tw = tileWidthPx.coerceIn(256, 1600)
                        val th = tileHeightPx.coerceIn(256, 2000)
                        val tile = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                        tile.eraseColor(AndroidColor.WHITE)
                        val scaleX = tw.toFloat() / (cropWidthFrac.coerceAtLeast(0.01f) * page.width.coerceAtLeast(1))
                        val scaleY = th.toFloat() / (cropHeightFrac.coerceAtLeast(0.01f) * page.height.coerceAtLeast(1))
                        val matrix = android.graphics.Matrix().apply {
                            postScale(scaleX, scaleY)
                            postTranslate(-cropLeftFrac * page.width * scaleX, -cropTopFrac * page.height * scaleY)
                        }
                        page.render(tile, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        tile
                    }
                }.getOrNull()
            }
        }
    }

    private fun ensurePdfBoxDoc(): PDDocument? {
        if (pdfBoxFailed) return null
        if (pdfBoxDoc == null) {
            if (appContext != null && !com.tom_roush.pdfbox.android.PDFBoxResourceLoader.isReady()) {
                runCatching {
                    com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(appContext)
                }
            }
            val loaded = runCatching {
                // OOM-safe fallback: mixed(32MB) then tempFileOnly
                    PDDocument.load(file, MemoryUsageSetting.setupMixed(32L * 1024L * 1024L))
                }.getOrElse { runCatching {
                    PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                }.getOrNull()
            }
            if (loaded != null) {
                pdfBoxDoc = loaded
            } else {
                pdfBoxFailed = true
            }
        }
        return pdfBoxDoc
    }
    suspend fun warmUpPdfBox() { withContext(Dispatchers.IO) { textMutex.withLock { ensurePdfBoxDoc() } } }
    
    suspend fun getPageWords(pageIndex: Int): List<PdfWordBox> {
        if (pageIndex !in 0 until pageCount) return emptyList()
        wordCache.get(pageIndex)?.let { return it }

        return withContext(Dispatchers.IO) {
            wordCache.get(pageIndex)?.let { return@withContext it }
            textMutex.withLock {
                wordCache.get(pageIndex)?.let { return@withLock it }
                val doc = ensurePdfBoxDoc() ?: return@withLock emptyList()
                val res = runCatching { extractWordsFromDoc(doc, pageIndex + 1) }
                if (res.isSuccess) {
                    val words = res.getOrDefault(emptyList())
                    wordCache.put(pageIndex, words)
                    words
                } else {
                    emptyList()
                }
            }
        }
    }

    suspend fun getPageFullText(pageIndex: Int): String {
        val words = getPageWords(pageIndex)
        if (words.isEmpty()) return ""
        return words.groupBy { it.lineIndex }
            .toSortedMap()
            .values
            .joinToString("\n") { line -> line.joinToString(" ") { it.text } }
    }

    suspend fun getPagePlainText(pageIndex: Int): String {
        if (pageIndex !in 0 until pageCount) return ""
        return withContext(Dispatchers.IO) {
            textMutex.withLock {
                val doc = ensurePdfBoxDoc() ?: return@withLock ""
                runCatching {
                    val stripper = PDFTextStripper().apply {
                        sortByPosition = true
                        startPage = pageIndex + 1
                        endPage = pageIndex + 1
                    }
                    stripper.getText(doc).trim()
                }.getOrDefault("")
            }
        }
    }

    data class SearchHit(val pageIndex: Int, val boxes: List<PdfWordBox>)

    suspend fun searchPages(
        query: String,
        startPageIndex: Int = 0,
        onProgress: ((scanned: Int, total: Int) -> Unit)? = null,
        onHitFound: ((SearchHit) -> Unit)? = null
    ): List<SearchHit> {
        val trLocale = Locale("tr")
        fun normTr(s: String): String {
            val lowered = s.lowercase(trLocale)
            val sb = StringBuilder(lowered.length)
            var prevSpace = false
            for (ch in lowered) {
                val mapped = when (ch) {
                    'ı', 'i', 'İ', 'I' -> 'i'
                    'ç', 'Ç' -> 'c'
                    'ğ', 'Ğ' -> 'g'
                    'ö', 'Ö' -> 'o'
                    'ş', 'Ş' -> 's'
                    'ü', 'Ü' -> 'u'
                    else -> ch
                }
                if (mapped.isLetterOrDigit()) {
                    sb.append(mapped)
                    prevSpace = false
                } else if (!prevSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    prevSpace = true
                }
            }
            return sb.toString().trim()
        }

        val normalizedQuery = normTr(query)
        if (normalizedQuery.isEmpty()) return emptyList()
        val tokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

        return withContext(Dispatchers.IO) {
            val hits = mutableListOf<SearchHit>()
            val start = startPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            val order = (start until pageCount).toList() + (0 until start).toList()
            val fastStripper = PDFTextStripper().apply {
                sortByPosition = false
            }
            var scanned = 0

            for (p in order) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                scanned++

                val cachedWords = wordCache.get(p)
                val rawNorm: String = if (cachedWords != null) {
                    normTr(cachedWords.joinToString(" ") { it.text })
                } else {
                    val rawText = textMutex.withLock {
                        val doc = ensurePdfBoxDoc() ?: return@withLock ""
                        runCatching {
                            fastStripper.startPage = p + 1
                            fastStripper.endPage = p + 1
                            fastStripper.getText(doc)
                        }.getOrDefault("")
                    }
                    normTr(rawText)
                }

                val hasMatch = rawNorm.isNotEmpty() && (
                    rawNorm.contains(normalizedQuery) ||
                        rawNorm.replace(" ", "").contains(normalizedQuery.replace(" ", ""))
                )
                if (hasMatch) {
                    val words = cachedWords ?: getPageWords(p)
                    val matched = mutableListOf<PdfWordBox>()
                    if (words.isNotEmpty()) {
                        if (tokens.size == 1) {
                            val needle = tokens[0]
                            for (w in words) {
                                if (normTr(w.text).contains(needle)) matched.add(w)
                            }
                        } else {
                            val normWords = words.map { normTr(it.text) }
                            var i = 0
                            while (i <= normWords.size - tokens.size) {
                                var ok = true
                                for (j in tokens.indices) {
                                    if (!normWords[i + j].contains(tokens[j])) {
                                        ok = false
                                        break
                                    }
                                }
                                if (ok) {
                                    for (j in tokens.indices) matched.add(words[i + j])
                                    i += tokens.size
                                } else {
                                    i++
                                }
                            }
                            if (matched.isEmpty()) {
                                for (w in words) {
                                    val nw = normTr(w.text)
                                    if (tokens.any { nw.contains(it) }) matched.add(w)
                                }
                            }
                        }
                    }
                    val hit = SearchHit(p, matched)
                    hits.add(hit)
                    onHitFound?.invoke(hit)
                }

                if (scanned % 10 == 0 || scanned == pageCount) {
                    onProgress?.invoke(scanned, pageCount)
                }
                kotlinx.coroutines.yield()
            }
            hits
        }
    }

    private fun extractWordsFromDoc(doc: PDDocument, pageOneBased: Int): List<PdfWordBox> {
        val result = mutableListOf<PdfWordBox>()
        val targetPage = pageOneBased.coerceIn(1, maxOf(1, doc.numberOfPages))
        val pdPage = doc.getPage(targetPage - 1)
        val box = pdPage.cropBox ?: pdPage.mediaBox
        val pageW = box.width.coerceAtLeast(1f)
        val pageH = box.height.coerceAtLeast(1f)
        var currentLine = 0

        fun isSpace(u: String): Boolean =
            u.isEmpty() || u.all { ch -> ch.isWhitespace() || ch == '\u00A0' || ch == '\u200B' }

        val stripper = object : PDFTextStripper() {
            override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                if (textPositions.isEmpty()) return
                var i = 0
                while (i < textPositions.size) {
                    while (i < textPositions.size && isSpace(textPositions[i].unicode)) i++
                    if (i >= textPositions.size) break
                    val sb = StringBuilder()
                    var minX = Float.MAX_VALUE; var maxX = Float.MIN_VALUE
                    var minY = Float.MAX_VALUE; var maxY = Float.MIN_VALUE
                    while (i < textPositions.size && !isSpace(textPositions[i].unicode)) {
                        val tp = textPositions[i]
                        sb.append(tp.unicode)
                        val tx = tp.xDirAdj
                        val tyBottom = tp.yDirAdj
                        val th = tp.heightDir.coerceAtLeast(tp.fontSizeInPt.coerceAtLeast(6f))
                        val tyTop = tyBottom - th
                        val tw = tp.widthDirAdj.coerceAtLeast(2f)
                        if (tx < minX) minX = tx
                        if (tx + tw > maxX) maxX = tx + tw
                        if (tyTop < minY) minY = tyTop
                        if (tyBottom > maxY) maxY = tyBottom
                        i++
                    }
                    val word = sb.toString().trim()
                    if (word.isNotEmpty() && maxX > minX) {
                        result.add(
                            PdfWordBox(
                                text = word,
                                xFrac = (minX / pageW).coerceIn(0f, 0.99f),
                                yFrac = (minY / pageH).coerceIn(0f, 0.99f),
                                wFrac = ((maxX - minX) / pageW).coerceIn(0.008f, 1f),
                                hFrac = ((maxY - minY) / pageH).coerceIn(0.008f, 0.25f),
                                lineIndex = currentLine
                            )
                        )
                    }
                }
                currentLine++
            }
        }
        stripper.sortByPosition = true
        stripper.startPage = targetPage
        stripper.endPage = targetPage
        stripper.getText(doc)

        if (result.size >= 12) {
            val left = result.filter { it.xFrac + it.wFrac <= 0.515f }
            val right = result.filter { it.xFrac >= 0.485f }
            val crossing = result.count { it.xFrac + it.wFrac > 0.515f && it.xFrac < 0.485f }
            if (left.size >= 5 && right.size >= 5 && (crossing.toFloat() / result.size) < 0.18f) {
                val middle = result.filter { it.xFrac + it.wFrac > 0.515f && it.xFrac < 0.485f }
                fun sortColumn(words: List<PdfWordBox>): List<PdfWordBox> =
                    words.sortedWith(compareBy<PdfWordBox> { it.yFrac }.thenBy { it.xFrac })

                val ordered = sortColumn(left) + sortColumn(right) + sortColumn(middle)
                val reindexed = mutableListOf<PdfWordBox>()
                var lineIdx = 0
                var prevY = Float.NaN
                for (w in ordered) {
                    if (!prevY.isNaN() && kotlin.math.abs(w.yFrac - prevY) > 0.012f) {
                        lineIdx++
                    }
                    reindexed.add(w.copy(lineIndex = lineIdx))
                    prevY = w.yFrac
                }
                return reindexed
            }
        }

        return result
    }

    override fun close() {
        previewCache.evictAll()
        fastCache.evictAll()
        hdCache.evictAll()
        wordCache.evictAll()
        runCatching { pdfBoxDoc?.close() }
        pdfBoxDoc = null
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}
