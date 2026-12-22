package com.epdf.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Xml
import androidx.compose.ui.graphics.Color
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class GradientSpec(
    val colors: List<Color>,
    val angleDeg: Float = 0f
)

data class CustomPathCmd(
    val type: Char,
    val x1: Float = 0f,
    val y1: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val x3: Float = 0f,
    val y3: Float = 0f
)

data class CustomPathSpec(
    val w: Float,
    val h: Float,
    val commands: List<CustomPathCmd>
)

data class ChartSeries(
    val name: String,
    val values: List<Double>,
    val color: Color? = null
)

data class ChartData(
    val chartType: String,
    val title: String,
    val categories: List<String>,
    val series: List<ChartSeries>
)

data class TableCellData(
    val text: String,
    val bgColor: Color? = null,
    val textColor: Color = Color(0xFF111827),
    val bold: Boolean = false,
    val align: String = "l",
    val colSpan: Int = 1,
    val fontSizePt: Float = 14f,
    val paragraphs: List<SlideParagraph> = emptyList()
)

data class TableData(
    val colWeights: List<Float>,
    val rows: List<List<TableCellData>>,
    val rowHeights: List<Float> = emptyList(),
    val firstRow: Boolean = true,
    val bandRow: Boolean = true,
    val accentColor: Color = Color(0xFFB5945B)
)

data class SlideRun(
    val text: String,
    val fontSizePt: Float = 18f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val color: Color = Color(0xFF111827),
    val underline: Boolean = false,
    val strike: Boolean = false,
    val allCaps: Boolean = false,
    val fontFamily: String = ""
)

data class SlideParagraph(
    val runs: List<SlideRun>,
    val align: String = "l",
    val bullet: String = ""
)

data class SlideElement(
    val xFrac: Float,
    val yFrac: Float,
    val wFrac: Float,
    val hFrac: Float,
    val bgColor: Color? = null,
    val bgGradient: GradientSpec? = null,
    val borderColor: Color? = null,
    val borderWidthPt: Float = 1f,
    val shapeKind: String = "rect",
    val paragraphs: List<SlideParagraph> = emptyList(),
    val bitmap: Bitmap? = null,
    val tableRows: List<List<String>> = emptyList(),
    val tableData: TableData? = null,
    val isConnector: Boolean = false,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val hasArrowStart: Boolean = false,
    val hasArrowEnd: Boolean = false,
    val isDashed: Boolean = false,
    val zOrder: Int = 0,
    val verticalCenter: Boolean = false,
    val verticalAnchor: String = "t",
    val rotDeg: Float = 0f,
    val prstGeom: String = "",
    val clipToShape: Boolean = false,
    val customPath: CustomPathSpec? = null,
    val chartData: ChartData? = null,
    val padLeftPt: Float = 4f,
    val padTopPt: Float = 2f,
    val padRightPt: Float = 4f,
    val padBottomPt: Float = 2f
)

data class PositionedSlide(
    val slideNumber: Int,
    val aspectRatio: Float,
    val slideWidthPt: Float,
    val backgroundColor: Color,
    val backgroundGradient: GradientSpec? = null,
    val backgroundBitmap: Bitmap?,
    val elements: List<SlideElement>,
    val skippedMediaCount: Int
)

private data class GroupFrame(
    val offX: Double,
    val offY: Double,
    val extX: Double,
    val extY: Double,
    val chOffX: Double,
    val chOffY: Double,
    val chExtX: Double,
    val chExtY: Double
)

private data class LevelStyle(
    val fontSizePt: Float? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val color: Color? = null,
    val align: String? = null,
    val allCaps: Boolean? = null,
    val fontFamily: String? = null
)

private data class PlaceholderRect(
    val x: Long,
    val y: Long,
    val cx: Long,
    val cy: Long,
    val defaultFontPt: Float? = null,
    val defaultColor: Color? = null,
    val defaultBold: Boolean? = null,
    val defaultAlign: String? = null,
    val verticalAnchor: String? = null,
    val allCaps: Boolean? = null,
    val fontFamily: String? = null
)

private data class MasterTxStyles(
    val title: LevelStyle = LevelStyle(),
    val body: LevelStyle = LevelStyle(),
    val other: LevelStyle = LevelStyle()
)

private data class AltContentFrame(
    var inChoice: Boolean = false,
    var choiceHadContent: Boolean = false,
    var elementsBeforeChoice: Int = 0,
    var inFallback: Boolean = false,
    var allowFallback: Boolean = false
)

private data class RawSmartArtShape(
    val x: Long,
    val y: Long,
    val cx: Long,
    val cy: Long,
    val bgColor: Color?,
    val bgGradient: GradientSpec?,
    val borderColor: Color?,
    val borderWidthPt: Float,
    val shapeKind: String,
    val paragraphs: List<SlideParagraph>,
    val bitmap: Bitmap?,
    val verticalAnchor: String,
    val rotDeg: Float,
    val zOrder: Int
)

private data class BgResult(
    val color: Color? = null,
    val gradient: GradientSpec? = null,
    val bitmap: Bitmap? = null
)

object PptxCanvasEngine {
    private val imageExts = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "jfif", "heic", "heif")
    private val mediaExts = setOf("mp4", "mov", "avi", "wmv", "m4v", "mp3", "wav", "m4a", "bin")
    private val diagramDataRegex = Regex("""diagrams/data(\d+)\.xml""", RegexOption.IGNORE_CASE)
    private val slideNumRegex = Regex("""slides/slide(\d+)\.xml""", RegexOption.IGNORE_CASE)

    fun readSlideSize(zipFile: ZipFile): Pair<Long, Long> {
        val entry = zipFile.getEntry("ppt/presentation.xml") ?: return 12192000L to 6858000L
        return runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && p.name == "sldSz") {
                        val cx = p.getAttributeValue(null, "cx")?.toLongOrNull() ?: 12192000L
                        val cy = p.getAttributeValue(null, "cy")?.toLongOrNull() ?: 6858000L
                        return cx to cy
                    }
                    ev = p.next()
                }
            }
            12192000L to 6858000L
        }.getOrDefault(12192000L to 6858000L)
    }

    /** Returns slide numbers in exact presentation.xml order, skipping hidden slides (show="0"). */
    fun readSlideOrder(zipFile: ZipFile): List<Int> {
        val presEntry = zipFile.getEntry("ppt/presentation.xml")
        val presRels = readRels(zipFile, "ppt/_rels/presentation.xml.rels")
        val ordered = mutableListOf<Int>()
        if (presEntry != null && presRels.isNotEmpty()) {
            runCatching {
                zipFile.getInputStream(presEntry).use { stream ->
                    val p = Xml.newPullParser().apply {
                        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        setInput(stream, "UTF-8")
                    }
                    val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                    var ev = p.eventType
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG && p.name == "sldId") {
                            val rId = p.getAttributeValue(relNs, "id")
                                ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "id" }?.let { p.getAttributeValue(it) }
                            val target = rId?.let { presRels[it] }
                            if (target != null) {
                                val m = slideNumRegex.find(target)
                                val num = m?.groupValues?.getOrNull(1)?.toIntOrNull()
                                if (num != null && !isSlideHidden(zipFile, num)) {
                                    ordered.add(num)
                                }
                            }
                        }
                        ev = p.next()
                    }
                }
            }
        }
        if (ordered.isNotEmpty()) return ordered.distinct()

        val fallback = mutableListOf<Int>()
        val entries = zipFile.entries()
        val rx = Regex("ppt/slides/slide(\\d+)\\.xml", RegexOption.IGNORE_CASE)
        while (entries.hasMoreElements()) {
            rx.matchEntire(entries.nextElement().name)?.let { m ->
                val num = m.groupValues[1].toInt()
                if (!isSlideHidden(zipFile, num)) fallback.add(num)
            }
        }
        return fallback.sorted()
    }

    private fun isSlideHidden(zipFile: ZipFile, slideNum: Int): Boolean {
        val entry = zipFile.getEntry("ppt/slides/slide$slideNum.xml") ?: return false
        return runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && p.name == "sld") {
                        return p.getAttributeValue(null, "show") == "0"
                    }
                    ev = p.next()
                }
            }
            false
        }.getOrDefault(false)
    }

    private fun readThemeColors(zipFile: ZipFile, themePath: String = "ppt/theme/theme1.xml"): MutableMap<String, Color> {
        val defaults = mutableMapOf(
            "dk1" to Color(0xFF111827), "tx1" to Color(0xFF111827),
            "lt1" to Color(0xFFFFFFFF), "bg1" to Color(0xFFFFFFFF),
            "dk2" to Color(0xFF334155), "tx2" to Color(0xFF334155),
            "lt2" to Color(0xFFF1F5F9), "bg2" to Color(0xFFF1F5F9),
            "accent1" to Color(0xFF2563EB), "accent2" to Color(0xFFEA580C),
            "accent3" to Color(0xFF64748B), "accent4" to Color(0xFFD97706),
            "accent5" to Color(0xFF0284C7), "accent6" to Color(0xFF16A34A),
            "hlink" to Color(0xFF2563EB), "folHlink" to Color(0xFF7C3AED)
        )
        val entry = zipFile.getEntry(themePath) ?: zipFile.getEntry("ppt/theme/theme1.xml") ?: return defaults
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                var curSlot: String? = null
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        when (p.name) {
                            "dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink" -> curSlot = p.name
                            "srgbClr" -> curSlot?.let { slot ->
                                parseHexColor(p.getAttributeValue(null, "val"))?.let { defaults[slot] = it }
                            }
                            "sysClr" -> curSlot?.let { slot ->
                                parseHexColor(p.getAttributeValue(null, "lastClr"))?.let { defaults[slot] = it }
                            }
                        }
                    } else if (ev == XmlPullParser.END_TAG && p.name == curSlot) {
                        curSlot = null
                    }
                    ev = p.next()
                }
            }
            defaults["tx1"] = defaults["dk1"]!!
            defaults["bg1"] = defaults["lt1"]!!
            defaults["tx2"] = defaults["dk2"]!!
            defaults["bg2"] = defaults["lt2"]!!
        }
        return defaults
    }

    private fun applyClrMapFromXml(zipFile: ZipFile, xmlPath: String, theme: MutableMap<String, Color>) {
        val entry = zipFile.getEntry(xmlPath) ?: return
        val baseSnapshot = theme.toMap()
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && (p.name == "clrMap" || p.name == "overrideClrMapping")) {
                        val keys = listOf("bg1", "tx1", "bg2", "tx2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink")
                        for (k in keys) {
                            val mapped = p.getAttributeValue(null, k)
                            if (!mapped.isNullOrBlank()) {
                                baseSnapshot[mapped]?.let { theme[k] = it }
                            }
                        }
                        return
                    }
                    ev = p.next()
                }
            }
        }
    }

    private fun readShowMasterSp(zipFile: ZipFile, xmlPath: String): Boolean {
        val entry = zipFile.getEntry(xmlPath) ?: return true
        return runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && (p.name == "sld" || p.name == "sldLayout")) {
                        return p.getAttributeValue(null, "showMasterSp") != "0"
                    }
                    ev = p.next()
                }
            }
            true
        }.getOrDefault(true)
    }

    private fun readThemeFonts(zipFile: ZipFile): Pair<String, String> {
        val entry = zipFile.getEntry("ppt/theme/theme1.xml") ?: return Pair("", "")
        var major = ""
        var minor = ""
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inMajor = false
                var inMinor = false
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "majorFont" -> inMajor = true
                            "minorFont" -> inMinor = true
                            "latin" -> {
                                val tf = p.getAttributeValue(null, "typeface") ?: ""
                                if (inMajor && major.isEmpty()) major = tf
                                else if (inMinor && minor.isEmpty()) minor = tf
                            }
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "majorFont" -> inMajor = false
                            "minorFont" -> inMinor = false
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return Pair(major, minor)
    }

    private fun resolveThemeFont(typeface: String, themeFonts: Pair<String, String>): String {
        return when (typeface) {
            "+mj-lt", "+mj-ea", "+mj-cs" -> themeFonts.first
            "+mn-lt", "+mn-ea", "+mn-cs" -> themeFonts.second
            else -> typeface
        }
    }

    private fun readMasterTxStyles(zipFile: ZipFile, masterPath: String, theme: Map<String, Color>, themeFonts: Pair<String, String> = Pair("", "")): MasterTxStyles {
        val entry = zipFile.getEntry(masterPath) ?: return MasterTxStyles()
        var titleStyle = LevelStyle()
        var bodyStyle = LevelStyle()
        var otherStyle = LevelStyle()
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var section = ""
                var inLvl1 = false
                var inDefRPr = false
                var inSolidFill = false
                var sz: Float? = null; var b: Boolean? = null; var itFlag: Boolean? = null; var col: Color? = null; var algn: String? = null; var caps: Boolean? = null; var fontFam: String? = null
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "titleStyle", "bodyStyle", "otherStyle" -> {
                                section = p.name; sz = null; b = null; itFlag = null; col = null; algn = null; caps = null; fontFam = null
                            }
                            "lvl1pPr" -> if (section.isNotEmpty()) {
                                inLvl1 = true
                                p.getAttributeValue(null, "algn")?.let { algn = it }
                            }
                            "defRPr" -> if (inLvl1) {
                                inDefRPr = true
                                p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)?.coerceIn(6f, 96f)?.let { sz = it }
                                p.getAttributeValue(null, "b")?.let { b = it == "1" }
                                p.getAttributeValue(null, "i")?.let { itFlag = it == "1" }
                                p.getAttributeValue(null, "cap")?.let { caps = if (it == "all" || it == "small") true else if (it == "none") false else caps }
                            }
                            "latin" -> if (inDefRPr) p.getAttributeValue(null, "typeface")?.let { fontFam = resolveThemeFont(it, themeFonts) }
                            "solidFill" -> if (inDefRPr) inSolidFill = true
                            "srgbClr" -> if (inDefRPr && inSolidFill) parseHexColor(p.getAttributeValue(null, "val"))?.let { col = it }
                            "schemeClr" -> if (inDefRPr && inSolidFill) theme[p.getAttributeValue(null, "val")]?.let { col = it }
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "solidFill" -> inSolidFill = false
                            "defRPr" -> inDefRPr = false
                            "lvl1pPr" -> inLvl1 = false
                            "titleStyle" -> { titleStyle = LevelStyle(sz, b, itFlag, col, algn, caps, fontFam); section = "" }
                            "bodyStyle" -> { bodyStyle = LevelStyle(sz, b, itFlag, col, algn, caps, fontFam); section = "" }
                            "otherStyle" -> { otherStyle = LevelStyle(sz, b, itFlag, col, algn, caps, fontFam); section = "" }
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return MasterTxStyles(titleStyle, bodyStyle, otherStyle)
    }

    private fun readRels(zipFile: ZipFile, relsPath: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val entry = zipFile.getEntry(relsPath) ?: return map
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && p.name == "Relationship") {
                        val id = p.getAttributeValue(null, "Id")
                        val target = p.getAttributeValue(null, "Target")
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) map[id] = target
                    }
                    ev = p.next()
                }
            }
        }
        return map
    }

    private fun resolveRelTarget(baseXmlPath: String, rawTarget: String): String {
        return when {
            rawTarget.startsWith("../") -> {
                val baseDir = baseXmlPath.substringBeforeLast('/', "ppt")
                val parentDir = baseDir.substringBeforeLast('/', "ppt")
                "$parentDir/${rawTarget.removePrefix("../")}"
            }
            rawTarget.startsWith("/") -> rawTarget.removePrefix("/")
            rawTarget.startsWith("ppt/") -> rawTarget
            else -> {
                val baseDir = baseXmlPath.substringBeforeLast('/', "ppt")
                "$baseDir/$rawTarget"
            }
        }
    }

    private fun readPlaceholders(zipFile: ZipFile, xmlPath: String, theme: Map<String, Color>, themeFonts: Pair<String, String> = Pair("", "")): Map<String, PlaceholderRect> {
        val result = mutableMapOf<String, PlaceholderRect>()
        val entry = zipFile.getEntry(xmlPath) ?: return result
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inSp = false
                var inSpPr = false
                var inTxBody = false
                var inDefRPr = false
                var inSolidFill = false
                var phType: String? = null
                var phIdx: String? = null
                var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
                var defSz: Float? = null; var defCol: Color? = null; var defBold: Boolean? = null; var defAlign: String? = null; var vAnchor: String? = null; var defCaps: Boolean? = null; var defFont: String? = null
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "sp", "pic" -> {
                                inSp = true; inSpPr = false; inTxBody = false; inDefRPr = false; inSolidFill = false
                                phType = null; phIdx = null; x = 0; y = 0; cx = 0; cy = 0
                                defSz = null; defCol = null; defBold = null; defAlign = null; vAnchor = null; defCaps = null; defFont = null
                            }
                            "spPr" -> if (inSp) inSpPr = true
                            "txBody" -> if (inSp) inTxBody = true
                            "bodyPr" -> if (inTxBody) {
                                p.getAttributeValue(null, "anchor")?.let { vAnchor = it }
                            }
                            "ph" -> if (inSp) {
                                phType = p.getAttributeValue(null, "type")
                                phIdx = p.getAttributeValue(null, "idx")
                            }
                            "off" -> if (inSp && inSpPr && cx == 0L) {
                                x = p.getAttributeValue(null, "x")?.toLongOrNull() ?: 0L
                                y = p.getAttributeValue(null, "y")?.toLongOrNull() ?: 0L
                            }
                            "ext" -> if (inSp && inSpPr && cx == 0L) {
                                cx = p.getAttributeValue(null, "cx")?.toLongOrNull() ?: 0L
                                cy = p.getAttributeValue(null, "cy")?.toLongOrNull() ?: 0L
                            }
                            "lvl1pPr", "pPr" -> if (inTxBody && defAlign == null) {
                                p.getAttributeValue(null, "algn")?.let { defAlign = it }
                            }
                            "defRPr" -> if (inTxBody && defSz == null) {
                                inDefRPr = true
                                defSz = p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)
                                p.getAttributeValue(null, "b")?.let { defBold = it == "1" }
                                p.getAttributeValue(null, "cap")?.let { defCaps = if (it == "all" || it == "small") true else if (it == "none") false else defCaps }
                            }
                            "latin" -> if (inDefRPr && defFont == null) p.getAttributeValue(null, "typeface")?.let { defFont = resolveThemeFont(it, themeFonts) }
                            "solidFill" -> if (inDefRPr) inSolidFill = true
                            "srgbClr" -> if (inDefRPr && inSolidFill && defCol == null) {
                                defCol = parseHexColor(p.getAttributeValue(null, "val"))
                            }
                            "schemeClr" -> if (inDefRPr && inSolidFill && defCol == null) {
                                defCol = theme[p.getAttributeValue(null, "val")]
                            }
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "spPr" -> inSpPr = false
                            "txBody" -> inTxBody = false
                            "defRPr" -> inDefRPr = false
                            "solidFill" -> inSolidFill = false
                            "sp", "pic" -> if (inSp) {
                                if (cx > 0L && cy > 0L && (phIdx != null || phType != null)) {
                                    val rect = PlaceholderRect(x, y, cx, cy, defSz, defCol, defBold, defAlign, vAnchor, defCaps, defFont)
                                    if (!phIdx.isNullOrBlank()) result["idx:$phIdx"] = rect
                                    if (!phType.isNullOrBlank()) result["type:$phType"] = rect
                                }
                                inSp = false
                            }
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return result
    }

    private fun readBackground(zipFile: ZipFile, xmlPath: String, relsPath: String, theme: Map<String, Color>): BgResult {
        val entry = zipFile.getEntry(xmlPath) ?: return BgResult()
        val rels = readRels(zipFile, relsPath)
        var solidCol: Color? = null
        val gradColors = mutableListOf<Color>()
        var gradAngle = 0f
        var bgBmp: Bitmap? = null
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inBg = false
                var inGrad = false
                var pendingTag: String? = null
                var pendingBase: Color? = null
                var pTint: Float? = null; var pShade: Float? = null; var pLumMod: Float? = null; var pLumOff: Float? = null; var pAlpha: Float? = null
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "bg" -> inBg = true
                            "gradFill" -> if (inBg) inGrad = true
                            "lin" -> if (inBg && inGrad) {
                                p.getAttributeValue(null, "ang")?.toFloatOrNull()?.let { gradAngle = it / 60000f }
                            }
                            "srgbClr", "schemeClr" -> if (inBg) {
                                pendingTag = p.name
                                val v = p.getAttributeValue(null, "val")
                                pendingBase = if (p.name == "srgbClr") parseHexColor(v) else theme[v]
                                pTint = null; pShade = null; pLumMod = null; pLumOff = null; pAlpha = null
                            }
                            "tint" -> if (pendingTag != null) pTint = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "shade" -> if (pendingTag != null) pShade = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "lumMod" -> if (pendingTag != null) pLumMod = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "lumOff" -> if (pendingTag != null) pLumOff = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "alpha" -> if (pendingTag != null) pAlpha = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "blip" -> if (inBg && bgBmp == null) {
                                val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                val embedId = p.getAttributeValue(relNs, "embed")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "embed" }?.let { p.getAttributeValue(it) }
                                    ?: p.getAttributeValue(relNs, "link")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "link" }?.let { p.getAttributeValue(it) }
                                if (embedId != null) {
                                    rels[embedId]?.let { raw ->
                                        val resolved = resolveRelTarget(xmlPath, raw)
                                        findZipEntryCaseInsensitive(zipFile, resolved)?.let { imgEntry ->
                                            bgBmp = decodeScaledBitmap(zipFile, imgEntry, 1280)
                                        }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "srgbClr", "schemeClr" -> if (inBg && p.name == pendingTag) {
                                pendingBase?.let { base ->
                                    val c = applyColorMod(base, pTint, pShade, pLumMod, pLumOff, pAlpha)
                                    if (inGrad) gradColors.add(c) else if (solidCol == null) solidCol = c
                                }
                                pendingTag = null; pendingBase = null
                            }
                            "gradFill" -> inGrad = false
                            "bg" -> { inBg = false; return BgResult(solidCol, if (gradColors.size >= 2) GradientSpec(gradColors, gradAngle) else null, bgBmp) }
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return BgResult(solidCol, if (gradColors.size >= 2) GradientSpec(gradColors, gradAngle) else null, bgBmp)
    }

    private fun applyColorMod(
        base: Color,
        tint: Float?,
        shade: Float?,
        lumMod: Float?,
        lumOff: Float?,
        alpha: Float? = null
    ): Color {
        var r = base.red
        var g = base.green
        var b = base.blue
        if (tint != null) {
            r += (1f - r) * (1f - tint)
            g += (1f - g) * (1f - tint)
            b += (1f - b) * (1f - tint)
        }
        if (shade != null) {
            r *= shade
            g *= shade
            b *= shade
        }
        if (lumMod != null) {
            r *= lumMod
            g *= lumMod
            b *= lumMod
        }
        if (lumOff != null) {
            r += lumOff
            g += lumOff
            b += lumOff
        }
        val a = (alpha ?: base.alpha).coerceIn(0f, 1f)
        return Color(
            red = r.coerceIn(0f, 1f),
            green = g.coerceIn(0f, 1f),
            blue = b.coerceIn(0f, 1f),
            alpha = a
        )
    }

    private fun mapGroupRect(
        x: Double, y: Double, cx: Double, cy: Double,
        frames: List<GroupFrame>
    ): DoubleArray {
        var rx = x; var ry = y; var rw = cx; var rh = cy
        for (i in frames.size - 1 downTo 0) {
            val f = frames[i]
            val sx = if (f.chExtX > 0.0) f.extX / f.chExtX else 1.0
            val sy = if (f.chExtY > 0.0) f.extY / f.chExtY else 1.0
            rx = f.offX + (rx - f.chOffX) * sx
            ry = f.offY + (ry - f.chOffY) * sy
            rw *= sx
            rh *= sy
        }
        return doubleArrayOf(rx, ry, rw, rh)
    }

    private fun scaleParagraphs(paragraphs: List<SlideParagraph>, fontScale: Float): List<SlideParagraph> {
        if (fontScale >= 0.999f) return paragraphs
        return paragraphs.map { para ->
            para.copy(
                runs = para.runs.map { run ->
                    run.copy(fontSizePt = (run.fontSizePt * fontScale).coerceIn(6f, 84f))
                }
            )
        }
    }

    private fun mapPrstGeom(prst: String): String {
        val low = prst.lowercase()
        return when {
            low.contains("round") -> "roundRect"
            low.contains("diamond") || low.contains("flowchartdecision") -> "diamond"
            low.contains("ellipse") || low.contains("oval") -> "oval"
            low == "rttriangle" -> "rtTriangle"
            low.contains("triangle") -> "triangle"
            low.contains("parallelogram") -> "parallelogram"
            low.contains("trapezoid") -> "trapezoid"
            low.contains("chevron") -> "chevron"
            low == "homeplate" || low.contains("pentagon") -> "pentagon"
            low.contains("hexagon") -> "hexagon"
            low.contains("star") -> "star"
            low == "downarrow" -> "downArrow"
            low == "uparrow" -> "upArrow"
            low == "leftarrow" -> "leftArrow"
            low.contains("octagon") -> "octagon"
            low == "plus" || low == "mathplus" -> "plus"
            low == "leftrightarrow" -> "leftRightArrow"
            low == "rightarrow" -> "rightArrow"
            low.contains("arrow") -> "rightArrow"
            else -> "rect"
        }
    }

    fun loadSlide(zipFile: ZipFile, slideNum: Int, slideW: Long, slideH: Long): PositionedSlide {
        val ratio = (slideW.toFloat() / maxOf(1L, slideH).toFloat()).coerceIn(1.0f, 2.4f)
        val slideWidthPt = (slideW / 12700f).coerceIn(400f, 1600f)
        val slidePath = "ppt/slides/slide$slideNum.xml"
        val slideRelsPath = "ppt/slides/_rels/slide$slideNum.xml.rels"
        if (zipFile.getEntry(slidePath) == null) {
            return PositionedSlide(slideNum, ratio, slideWidthPt, Color.White, null, null, emptyList(), 0)
        }

        val theme = readThemeColors(zipFile)
        val themeFonts = readThemeFonts(zipFile)
        val slideRels = readRels(zipFile, slideRelsPath)

        val placeholders = mutableMapOf<String, PlaceholderRect>()
        var masterTxStyles = MasterTxStyles()
        val layoutRaw = slideRels.values.firstOrNull { it.contains("slideLayout", ignoreCase = true) }
        val layoutTarget = layoutRaw?.let { resolveRelTarget(slidePath, it) }
        var layoutRelsPath: String? = null
        var masterTarget: String? = null
        var masterRelsPath: String? = null

        if (layoutTarget != null) {
            val layoutName = layoutTarget.substringAfterLast('/')
            layoutRelsPath = "ppt/slideLayouts/_rels/$layoutName.rels"
            val layoutRels = readRels(zipFile, layoutRelsPath)
            val masterRaw = layoutRels.values.firstOrNull { it.contains("slideMaster", ignoreCase = true) }
            masterTarget = masterRaw?.let { resolveRelTarget(layoutTarget, it) }
            if (masterTarget != null) {
                val masterName = masterTarget.substringAfterLast('/')
                masterRelsPath = "ppt/slideMasters/_rels/$masterName.rels"
                val masterRels = readRels(zipFile, masterRelsPath)
                val masterThemeRaw = masterRels.values.firstOrNull { it.contains("theme/", ignoreCase = true) }
                if (masterThemeRaw != null) {
                    val masterThemePath = resolveRelTarget(masterTarget, masterThemeRaw)
                    theme.clear()
                    theme.putAll(readThemeColors(zipFile, masterThemePath))
                }
                applyClrMapFromXml(zipFile, masterTarget, theme)
                masterTxStyles = readMasterTxStyles(zipFile, masterTarget, theme, themeFonts)
                placeholders.putAll(readPlaceholders(zipFile, masterTarget, theme, themeFonts))
            }
            applyClrMapFromXml(zipFile, layoutTarget, theme)
            placeholders.putAll(readPlaceholders(zipFile, layoutTarget, theme, themeFonts))
        }
        applyClrMapFromXml(zipFile, slidePath, theme)

        // Resolve background: slide -> layout -> master
        val slideBg = readBackground(zipFile, slidePath, slideRelsPath, theme)
        val layoutBg = if (layoutTarget != null && layoutRelsPath != null) readBackground(zipFile, layoutTarget, layoutRelsPath, theme) else BgResult()
        val masterBg = if (masterTarget != null && masterRelsPath != null) readBackground(zipFile, masterTarget, masterRelsPath, theme) else BgResult()

        val bgColor = slideBg.color ?: layoutBg.color ?: masterBg.color ?: theme["bg1"] ?: Color.White
        val bgGradient = slideBg.gradient ?: layoutBg.gradient ?: masterBg.gradient
        val bgBitmap = slideBg.bitmap ?: layoutBg.bitmap ?: masterBg.bitmap

        val elements = mutableListOf<SlideElement>()
        var zCounter = 0
        var skippedMedia = 0

        // 1. Render non-placeholder decorative shapes from slideMaster and slideLayout (respecting showMasterSp)
        val slideShowMaster = readShowMasterSp(zipFile, slidePath)
        val layoutShowMaster = layoutTarget?.let { readShowMasterSp(zipFile, it) } ?: true
        if (slideShowMaster) {
            if (layoutShowMaster && masterTarget != null && masterRelsPath != null) {
                val (mElems, nextZ, _) = parseShapeTreeXml(
                    zipFile = zipFile,
                    xmlPath = masterTarget,
                    relsPath = masterRelsPath,
                    slideW = slideW,
                    slideH = slideH,
                    theme = theme,
                    placeholders = emptyMap(),
                    masterTxStyles = masterTxStyles,
                    themeFonts = themeFonts,
                    skipPlaceholders = true,
                    startZ = zCounter
                )
                elements.addAll(mElems)
                zCounter = nextZ
            }
            if (layoutTarget != null && layoutRelsPath != null) {
                val (lElems, nextZ, _) = parseShapeTreeXml(
                    zipFile = zipFile,
                    xmlPath = layoutTarget,
                    relsPath = layoutRelsPath,
                    slideW = slideW,
                    slideH = slideH,
                    theme = theme,
                    placeholders = emptyMap(),
                    masterTxStyles = masterTxStyles,
                    themeFonts = themeFonts,
                    skipPlaceholders = true,
                    startZ = zCounter
                )
                elements.addAll(lElems)
                zCounter = nextZ
            }
        }

        // 2. Render actual slide elements
        val (sElems, _, mediaSkip) = parseShapeTreeXml(
            zipFile = zipFile,
            xmlPath = slidePath,
            relsPath = slideRelsPath,
            slideW = slideW,
            slideH = slideH,
            theme = theme,
            placeholders = placeholders,
            masterTxStyles = masterTxStyles,
                    themeFonts = themeFonts,
            skipPlaceholders = false,
            startZ = zCounter
        )
        elements.addAll(sElems)
        skippedMedia += mediaSkip

        return PositionedSlide(
            slideNumber = slideNum,
            aspectRatio = ratio,
            slideWidthPt = slideWidthPt,
            backgroundColor = bgColor,
            backgroundGradient = bgGradient,
            backgroundBitmap = bgBitmap,
            elements = elements.sortedBy { it.zOrder },
            skippedMediaCount = skippedMedia
        )
    }

    private fun parseShapeTreeXml(
        zipFile: ZipFile,
        xmlPath: String,
        relsPath: String,
        slideW: Long,
        slideH: Long,
        theme: Map<String, Color>,
        placeholders: Map<String, PlaceholderRect>,
        masterTxStyles: MasterTxStyles,
        skipPlaceholders: Boolean,
        startZ: Int,
        themeFonts: Pair<String, String> = Pair("", "")
    ): Triple<List<SlideElement>, Int, Int> {
        val entry = zipFile.getEntry(xmlPath) ?: return Triple(emptyList(), startZ, 0)
        val rels = readRels(zipFile, relsPath)
        val elements = mutableListOf<SlideElement>()
        var zCounter = startZ
        var skippedMedia = 0

        val drawingTargets = rels.values
            .filter { it.contains("diagrams/drawing", ignoreCase = true) }
            .map { resolveRelTarget(xmlPath, it) }
            .distinct()
            .toMutableList()
        for (target in rels.values) {
            val m = diagramDataRegex.find(target)
            if (m != null) {
                val inferred = "ppt/diagrams/drawing${m.groupValues[1]}.xml"
                if (inferred !in drawingTargets && zipFile.getEntry(inferred) != null) {
                    drawingTargets.add(inferred)
                }
            }
        }
        val processedDrawings = mutableSetOf<String>()

        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }

                val groupStack = ArrayList<GroupFrame>()
                val altStack = ArrayList<AltContentFrame>()
                var inSpTree = false
                var inGrpSpPr = false
                var gOffX = 0.0; var gOffY = 0.0; var gExtX = 0.0; var gExtY = 0.0
                var gChOffX = 0.0; var gChOffY = 0.0; var gChExtX = 0.0; var gChExtY = 0.0

                var inSp = false
                var inPic = false
                var inCxnSp = false
                var inGraphicFrame = false
                var isHidden = false
                var hasPhTag = false
                var isTextBox = false
                var hasDiagramRel = false

                var inSpPr = false
                var inXfrm = false
                var hasExplicitFill = false
                var hasExplicitLn = false
                var lnNoFill = false
                var inLn = false
                var inSolidFill = false
                var inGradFill = false
                var inStyle = false
                var inFillRef = false
                var inLnRef = false
                var styleFillRefIdx = "0"
                var styleLnRefIdx = "0"
                var inTxBody = false
                var inBodyPr = false
                var inLstStyle = false
                var inP = false
                var inPPr = false
                var inR = false
                var inFld = false
                var inRPr = false
                var inTextTag = false

                // Table state
                var inTable = false
                var inRow = false
                var inCell = false
                var inTcPr = false
                val colWidths = mutableListOf<Long>()
                val tblRowHeights = mutableListOf<Float>()
                var tblFirstRow = true
                var tblBandRow = true
                val curTableRows = mutableListOf<List<TableCellData>>()
                val curRowCells = mutableListOf<TableCellData>()
                var curCellBg: Color? = null
                var curCellColSpan = 1
                var curCellHMerge = false
                var curCellBold = false
                var curCellAlign = "l"
                var curCellColor: Color? = null
                var curCellFontSizePt = 14f
                val curCellText = StringBuilder()
                val curCellParagraphs = mutableListOf<SlideParagraph>()
                val curCellRuns = mutableListOf<SlideRun>()

                // Shape geometry & style
                var phType: String? = null
                var phIdx: String? = null
                var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
                var flipH = false; var flipV = false
                var hasArrowStart = false; var hasArrowEnd = false
                var isDashed = false
                var fillColor: Color? = null
                val gradColors = mutableListOf<Color>()
                var gradAngle = 0f
                var borderColor: Color? = null
                var borderWidthPt = 1f
                var shapeKind = "rect"
                var picRId: String? = null
                var curVerticalAnchor = "t"
                var shapeRotDeg = 0f
                var shapePrstGeom = ""
                var srcL = 0; var srcT = 0; var srcR = 0; var srcB = 0
                var curFontScale = 1f
                var curRunFont = ""

                var shapeDefSize: Float? = null
                var shapeDefBold: Boolean? = null
                var shapeDefItalic: Boolean? = null
                var shapeDefColor: Color? = null
                var shapeDefAllCaps: Boolean? = null
                var shapeDefFont: String? = null
                var pDefSize: Float? = null
                var pDefBold: Boolean? = null
                var pDefItalic: Boolean? = null
                var pDefColor: Color? = null
                var pDefAllCaps: Boolean? = null
                var pDefFont: String? = null
                var inDefRPr = false
                var defRPrTarget = ""

                var pendingColorTag: String? = null
                var pendingBaseColor: Color? = null
                var pendingTint: Float? = null
                var pendingShade: Float? = null
                var pendingLumMod: Float? = null
                var pendingLumOff: Float? = null
                var pendingAlpha: Float? = null

                val paragraphs = mutableListOf<SlideParagraph>()
                val curRuns = mutableListOf<SlideRun>()
                var curAlign = "l"
                var curBullet = ""
        var curBuFont = ""
        var padL = 4f; var padT = 2f; var padR = 4f; var padB = 2f
        var inCustGeom = false; var inPath = false
        var custPathW = 0f; var custPathH = 0f
        var custSubCmd = ""
        val custCmds = mutableListOf<CustomPathCmd>()
        var custPts = mutableListOf<Pair<Float, Float>>()
        var chartRId: String? = null
                val autoNumCounters = IntArray(10) { 0 }
                var curPLvl = 0
                var curSize = 18f
                var curBold = false
                var curItalic = false
                var curUnderline = false
                var curStrike = false
                var curAllCaps = false
                var curFont = ""
                var curColor = theme["tx1"] ?: Color(0xFF111827)
                val curRunText = StringBuilder()

                fun isSkippingAlt(): Boolean {
                    for (f in altStack) {
                        if (f.inFallback && !f.allowFallback) return true
                    }
                    return false
                }

                fun clearPendingColor() {
                    pendingColorTag = null; pendingBaseColor = null
                    pendingTint = null; pendingShade = null; pendingLumMod = null; pendingLumOff = null; pendingAlpha = null
                }

                fun commitPendingColor() {
                    val base = pendingBaseColor
                    if (base != null) {
                        val c = applyColorMod(base, pendingTint, pendingShade, pendingLumMod, pendingLumOff, pendingAlpha)
                        when {
                            inCell && inTcPr && inSolidFill -> curCellBg = c
                            inCell && inRPr && inSolidFill -> curCellColor = c
                            inDefRPr && inSolidFill -> {
                                if (defRPrTarget == "lst") { if (shapeDefColor == null) shapeDefColor = c }
                                else if (defRPrTarget == "p") { pDefColor = c }
                            }
                            inRPr && inSolidFill -> curColor = c
                            inLn && inSolidFill && !lnNoFill -> { borderColor = c; hasExplicitLn = true }
                            inSpPr && inGradFill && !inLn -> { gradColors.add(c); hasExplicitFill = true }
                            inSpPr && inSolidFill && !inLn -> { fillColor = c; hasExplicitFill = true }
                            inStyle && inFillRef && styleFillRefIdx != "0" && !hasExplicitFill && !isTextBox && fillColor == null && gradColors.isEmpty() -> {
                                fillColor = c
                            }
                            inStyle && inLnRef && styleLnRefIdx != "0" && !hasExplicitLn && !lnNoFill && !isTextBox && borderColor == null -> {
                                borderColor = c
                            }
                        }
                    }
                    clearPendingColor()
                }

                fun resetShapeState() {
                    isHidden = false; hasPhTag = false; isTextBox = false; hasDiagramRel = false
            padL = 4f; padT = 2f; padR = 4f; padB = 2f
            inCustGeom = false; inPath = false; custPathW = 0f; custPathH = 0f; custSubCmd = ""; custCmds.clear(); custPts.clear()
            chartRId = null
                    phType = null; phIdx = null
                    x = 0L; y = 0L; cx = 0L; cy = 0L
                    flipH = false; flipV = false; hasArrowStart = false; hasArrowEnd = false; isDashed = false
                    fillColor = null; gradColors.clear(); gradAngle = 0f
                    borderColor = null; borderWidthPt = 1f
                    shapeKind = "rect"; picRId = null; curVerticalAnchor = "t"
                    curFontScale = 1f; shapeRotDeg = 0f; shapePrstGeom = ""
                    srcL = 0; srcT = 0; srcR = 0; srcB = 0
                    shapeDefSize = null; shapeDefBold = null; shapeDefItalic = null; shapeDefColor = null; shapeDefAllCaps = null; shapeDefFont = null
                    pDefSize = null; pDefBold = null; pDefItalic = null; pDefColor = null; pDefAllCaps = null; pDefFont = null
                    inDefRPr = false; defRPrTarget = ""
                    clearPendingColor()
                    paragraphs.clear(); curRuns.clear()
                    autoNumCounters.fill(0)
                    inSpPr = false; inXfrm = false; hasExplicitFill = false; hasExplicitLn = false; lnNoFill = false
                    inLn = false; inSolidFill = false; inGradFill = false
                    inStyle = false; inFillRef = false; inLnRef = false
                    styleFillRefIdx = "0"; styleLnRefIdx = "0"
                    inTxBody = false; inBodyPr = false; inLstStyle = false; inP = false; inPPr = false
                    inR = false; inFld = false; inRPr = false; inTextTag = false
                    inTable = false; inRow = false; inCell = false; inTcPr = false
                    colWidths.clear(); curTableRows.clear(); curRowCells.clear()
                }

                fun resolveColor(tag: String, value: String?): Color? {
                    if (value.isNullOrBlank()) return null
                    return if (tag == "srgbClr") parseHexColor(value) else theme[value]
                }

                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    // Handle nested mc:AlternateContent properly with a stack
                    if (ev == XmlPullParser.START_TAG && p.name == "AlternateContent") {
                        altStack.add(AltContentFrame())
                        ev = p.next(); continue
                    }
                    if (ev == XmlPullParser.END_TAG && p.name == "AlternateContent") {
                        if (altStack.isNotEmpty()) altStack.removeAt(altStack.lastIndex)
                        ev = p.next(); continue
                    }
                    if (ev == XmlPullParser.START_TAG && p.name == "Choice" && altStack.isNotEmpty()) {
                        val top = altStack.last()
                        top.inChoice = true
                        top.choiceHadContent = false
                        top.elementsBeforeChoice = elements.size
                        ev = p.next(); continue
                    }
                    if (ev == XmlPullParser.END_TAG && p.name == "Choice" && altStack.isNotEmpty()) {
                        val top = altStack.last()
                        top.inChoice = false
                        if (elements.size > top.elementsBeforeChoice) top.choiceHadContent = true
                        ev = p.next(); continue
                    }
                    if (ev == XmlPullParser.START_TAG && p.name == "Fallback" && altStack.isNotEmpty()) {
                        val top = altStack.last()
                        top.inFallback = true
                        top.allowFallback = !top.choiceHadContent
                        ev = p.next(); continue
                    }
                    if (ev == XmlPullParser.END_TAG && p.name == "Fallback" && altStack.isNotEmpty()) {
                        val top = altStack.last()
                        top.inFallback = false
                        top.allowFallback = false
                        ev = p.next(); continue
                    }
                    if (isSkippingAlt()) {
                        ev = p.next(); continue
                    }

                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "spTree" -> inSpTree = true
                            "grpSp" -> if (inSpTree) {
                                groupStack.add(GroupFrame(0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 1.0))
                            }
                            "grpSpPr" -> if (inSpTree) {
                                inGrpSpPr = true
                                gOffX = 0.0; gOffY = 0.0; gExtX = 1.0; gExtY = 1.0
                                gChOffX = 0.0; gChOffY = 0.0; gChExtX = 1.0; gChExtY = 1.0
                            }
                            "sp" -> if (inSpTree) { inSp = true; resetShapeState() }
                            "pic" -> if (inSpTree) { inPic = true; resetShapeState() }
                            "cxnSp" -> if (inSpTree) { inCxnSp = true; resetShapeState() }
                            "graphicFrame" -> if (inSpTree) { inGraphicFrame = true; resetShapeState() }
                            "cNvPr" -> if (inSp || inPic || inCxnSp || inGraphicFrame) {
                                if (p.getAttributeValue(null, "hidden") == "1") isHidden = true
                            }
                            "cNvSpPr" -> if (inSp) {
                                if (p.getAttributeValue(null, "txBox") == "1") isTextBox = true
                            }
                            "ph" -> if (inSp || inPic || inGraphicFrame) {
                                hasPhTag = true
                                phType = p.getAttributeValue(null, "type")
                                phIdx = p.getAttributeValue(null, "idx")
                            }
                            "relIds" -> if (inGraphicFrame) {
                                hasDiagramRel = true
                            }
                            "spPr" -> if (inSp || inPic || inCxnSp) inSpPr = true
                            "xfrm", "txXfrm" -> {
                                inXfrm = true
                                if (inSpPr) {
                                    if (p.getAttributeValue(null, "flipH") == "1") flipH = true
                                    if (p.getAttributeValue(null, "flipV") == "1") flipV = true
                                    p.getAttributeValue(null, "rot")?.toLongOrNull()?.let { shapeRotDeg = (it / 60000.0).toFloat() }
                                }
                            }
                            "off" -> {
                                val vx = p.getAttributeValue(null, "x")?.toLongOrNull()
                                val vy = p.getAttributeValue(null, "y")?.toLongOrNull()
                                if (vx != null && vy != null) {
                                    if (inGrpSpPr) { gOffX = vx.toDouble(); gOffY = vy.toDouble() }
                                    else if (inXfrm && (inSpPr || inGraphicFrame) && cx == 0L) { x = vx; y = vy }
                                }
                            }
                            "ext" -> {
                                val vcx = p.getAttributeValue(null, "cx")?.toLongOrNull()
                                val vcy = p.getAttributeValue(null, "cy")?.toLongOrNull()
                                if (vcx != null && vcy != null) {
                                    if (inGrpSpPr) { gExtX = vcx.toDouble(); gExtY = vcy.toDouble() }
                                    else if (inXfrm && (inSpPr || inGraphicFrame) && cx == 0L) { cx = vcx; cy = vcy }
                                }
                            }
                            "chOff" -> if (inGrpSpPr) {
                                gChOffX = p.getAttributeValue(null, "x")?.toDoubleOrNull() ?: 0.0
                                gChOffY = p.getAttributeValue(null, "y")?.toDoubleOrNull() ?: 0.0
                            }
                            "chExt" -> if (inGrpSpPr) {
                                gChExtX = p.getAttributeValue(null, "cx")?.toDoubleOrNull() ?: 1.0
                                gChExtY = p.getAttributeValue(null, "cy")?.toDoubleOrNull() ?: 1.0
                            }
                        "custGeom" -> if (inSpPr) { inCustGeom = true; custCmds.clear(); custPathW = 0f; custPathH = 0f }
                        "path" -> if (inCustGeom) {
                            inPath = true
                            val pw = p.getAttributeValue(null, "w")?.toFloatOrNull() ?: 0f
                            val ph = p.getAttributeValue(null, "h")?.toFloatOrNull() ?: 0f
                            if (pw > 0f) custPathW = pw
                            if (ph > 0f) custPathH = ph
                        }
                        "moveTo" -> if (inPath) { custSubCmd = "M"; custPts.clear() }
                        "lnTo" -> if (inPath) { custSubCmd = "L"; custPts.clear() }
                        "quadBezTo" -> if (inPath) { custSubCmd = "Q"; custPts.clear() }
                        "cubicBezTo" -> if (inPath) { custSubCmd = "C"; custPts.clear() }
                        "close" -> if (inPath) { custCmds.add(CustomPathCmd('Z')) }
                        "pt" -> if (inPath && custSubCmd.isNotEmpty()) {
                            val px = p.getAttributeValue(null, "x")?.toFloatOrNull() ?: 0f
                            val py = p.getAttributeValue(null, "y")?.toFloatOrNull() ?: 0f
                            custPts.add(px to py)
                        }
                        "chart" -> if (inGraphicFrame) {
                            chartRId = p.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                                ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "id" }?.let { p.getAttributeValue(it) }
                        }
                            "prstGeom" -> if (inSpPr) {
                                val prst = p.getAttributeValue(null, "prst") ?: "rect"
                                shapePrstGeom = prst
                                shapeKind = mapPrstGeom(prst)
                            }
                            "ln" -> if (inSpPr) {
                                inLn = true
                                p.getAttributeValue(null, "w")?.toFloatOrNull()?.let {
                                    borderWidthPt = (it / 12700f).coerceIn(0.6f, 6f)
                                }
                            }
                            "prstDash" -> if (inLn) {
                                val v = p.getAttributeValue(null, "val")
                                if (v != null && v != "solid") isDashed = true
                            }
                            "headEnd" -> if (inLn) {
                                val type = p.getAttributeValue(null, "type")
                                if (type != null && type != "none") hasArrowStart = true
                            }
                            "tailEnd" -> if (inLn) {
                                val type = p.getAttributeValue(null, "type")
                                if (type != null && type != "none") hasArrowEnd = true
                            }
                            "solidFill" -> { inSolidFill = true }
                            "gradFill" -> if (inSpPr && !inLn) { inGradFill = true; gradColors.clear(); gradAngle = 0f }
                            "lin" -> if (inGradFill) {
                                p.getAttributeValue(null, "ang")?.toFloatOrNull()?.let { gradAngle = it / 60000f }
                            }
                            "noFill" -> {
                                if (inLn) {
                                    borderColor = null; lnNoFill = true; hasExplicitLn = true
                                } else if (inSpPr && !inRPr && !inTcPr) {
                                    fillColor = null; gradColors.clear(); hasExplicitFill = true
                                }
                            }
                            "srgbClr", "schemeClr" -> {
                                pendingColorTag = p.name
                                pendingBaseColor = resolveColor(p.name, p.getAttributeValue(null, "val"))
                                pendingTint = null; pendingShade = null; pendingLumMod = null; pendingLumOff = null; pendingAlpha = null
                            }
                            "tint" -> if (pendingColorTag != null) pendingTint = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "shade" -> if (pendingColorTag != null) pendingShade = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "lumMod" -> if (pendingColorTag != null) pendingLumMod = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "lumOff" -> if (pendingColorTag != null) pendingLumOff = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "alpha" -> if (pendingColorTag != null) pendingAlpha = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "blip" -> {
                                val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                val embedId = p.getAttributeValue(relNs, "embed")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "embed" }?.let { p.getAttributeValue(it) }
                                    ?: p.getAttributeValue(relNs, "link")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "link" }?.let { p.getAttributeValue(it) }
                                if ((inPic || inSp) && embedId != null) {
                                    picRId = embedId
                                }
                            }
                            "srcRect" -> if (inPic || inSp) {
                                srcL = p.getAttributeValue(null, "l")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcL
                                srcT = p.getAttributeValue(null, "t")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcT
                                srcR = p.getAttributeValue(null, "r")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcR
                                srcB = p.getAttributeValue(null, "b")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcB
                            }
                            "style" -> if (inSp || inCxnSp) inStyle = true
                            "fillRef" -> if (inStyle) { inFillRef = true; styleFillRefIdx = p.getAttributeValue(null, "idx") ?: "0" }
                            "lnRef" -> if (inStyle) { inLnRef = true; styleLnRefIdx = p.getAttributeValue(null, "idx") ?: "0" }
                            "txBody" -> if (inSp) inTxBody = true
                            "bodyPr" -> if (inTxBody) {
                                inBodyPr = true
                                p.getAttributeValue(null, "anchor")?.let { curVerticalAnchor = it }
                            p.getAttributeValue(null, "lIns")?.toFloatOrNull()?.let { padL = (it / 12700f).coerceIn(0f, 36f) }
                            p.getAttributeValue(null, "tIns")?.toFloatOrNull()?.let { padT = (it / 12700f).coerceIn(0f, 36f) }
                            p.getAttributeValue(null, "rIns")?.toFloatOrNull()?.let { padR = (it / 12700f).coerceIn(0f, 36f) }
                            p.getAttributeValue(null, "bIns")?.toFloatOrNull()?.let { padB = (it / 12700f).coerceIn(0f, 36f) }
                            }
                            "normAutofit" -> if (inBodyPr) {
                                p.getAttributeValue(null, "fontScale")?.toFloatOrNull()?.let {
                                    curFontScale = (it / 100000f).coerceIn(0.45f, 1.0f)
                                }
                            }
                            "lstStyle" -> if (inTxBody) inLstStyle = true
                            "p" -> if (inTxBody || inCell) {; curBuFont = ""
                                inP = true; curRuns.clear(); curBullet = ""
                                curPLvl = 0
                                val phRect = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] }
                                curAlign = phRect?.defaultAlign ?: if (phType == "ctrTitle") "ctr" else "l"
                                pDefSize = null; pDefBold = null; pDefItalic = null; pDefColor = null; pDefAllCaps = null; pDefFont = null; curCellRuns.clear()
                            }
                            "pPr" -> if (inP) {
                                inPPr = true
                                p.getAttributeValue(null, "algn")?.let {
                                    curAlign = it
                                    if (inCell) curCellAlign = it
                                }
                                p.getAttributeValue(null, "lvl")?.toIntOrNull()?.coerceIn(0, 9)?.let { curPLvl = it }
                            }
                            "defRPr" -> if (inTxBody && (inLstStyle || inPPr)) {
                                inDefRPr = true
                                defRPrTarget = if (inPPr) "p" else "lst"
                                val sz = p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)?.coerceIn(6f, 84f)
                                val b = p.getAttributeValue(null, "b")?.let { it == "1" }
                                val itAttr = p.getAttributeValue(null, "i")?.let { it == "1" }
                                val capAttr = p.getAttributeValue(null, "cap")?.let { if (it == "all" || it == "small") true else if (it == "none") false else null }
                                if (inLstStyle) {
                                    if (sz != null && shapeDefSize == null) shapeDefSize = sz
                                    if (b != null && shapeDefBold == null) shapeDefBold = b
                                    if (itAttr != null && shapeDefItalic == null) shapeDefItalic = itAttr
                                    if (capAttr != null && shapeDefAllCaps == null) shapeDefAllCaps = capAttr
                                }
                                if (inPPr) {
                                    if (sz != null) pDefSize = sz
                                    if (b != null) pDefBold = b
                                    if (itAttr != null) pDefItalic = itAttr
                                    if (capAttr != null) pDefAllCaps = capAttr
                                }
                            }
                            "buFont" -> if (inP && !inCell) { curBuFont = p.getAttributeValue(null, "typeface") ?: "" }
                        "buChar" -> if (inP && !inCell) {
                                val ch = p.getAttributeValue(null, "char") ?: "•"
                                val mapped = mapSymbolFont(curBuFont, ch); curBullet = "$mapped "
                            }
                            "buAutoNum" -> if (inP && !inCell) {
                                autoNumCounters[curPLvl]++
                                for (k in curPLvl + 1 until autoNumCounters.size) autoNumCounters[k] = 0
                                curBullet = "${autoNumCounters[curPLvl]}. "
                            }
                            "buNone" -> if (inP && !inCell) { curBullet = "" }
                            "r", "fld" -> if (inP) {
                                if (p.name == "r") inR = true else inFld = true
                                curRunText.setLength(0); curRunFont = ""
                                curUnderline = false; curStrike = false
                                val phRect = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] }
                                val mStyle = when (phType) {
                                    "title", "ctrTitle" -> masterTxStyles.title
                                    "body", "subTitle", "obj" -> masterTxStyles.body
                                    else -> masterTxStyles.other
                                }
                                curSize = pDefSize ?: shapeDefSize ?: phRect?.defaultFontPt ?: mStyle.fontSizePt ?: if (phType == "title" || phType == "ctrTitle") 32f else 18f
                                curBold = pDefBold ?: shapeDefBold ?: phRect?.defaultBold ?: mStyle.bold ?: false
                                curItalic = pDefItalic ?: shapeDefItalic ?: mStyle.italic ?: false
                                curAllCaps = pDefAllCaps ?: shapeDefAllCaps ?: phRect?.allCaps ?: mStyle.allCaps ?: false
                                curFont = pDefFont ?: shapeDefFont ?: phRect?.fontFamily ?: mStyle.fontFamily ?: if (phType == "title" || phType == "ctrTitle") themeFonts.first else themeFonts.second
                                curColor = pDefColor ?: shapeDefColor ?: phRect?.defaultColor ?: mStyle.color ?: theme["tx1"] ?: Color(0xFF111827)
                            }
                            "rPr" -> if (inR || inFld) {
                                inRPr = true
                                p.getAttributeValue(null, "sz")?.toFloatOrNull()?.let { val s = (it / 100f).coerceIn(6f, 84f); curSize = s; if (inCell) curCellFontSizePt = s }
                                p.getAttributeValue(null, "b")?.let {
                                    curBold = it == "1"
                                    if (inCell && it == "1") curCellBold = true
                                }
                                p.getAttributeValue(null, "i")?.let { curItalic = it == "1" }
                                p.getAttributeValue(null, "u")?.let { if (it != "none") curUnderline = true }
                                p.getAttributeValue(null, "strike")?.let { if (it != "noStrike") curStrike = true }
                                p.getAttributeValue(null, "cap")?.let { curAllCaps = if (it == "all" || it == "small") true else if (it == "none") false else curAllCaps }
                            }
                            "t" -> if (inR || inFld || inCell) inTextTag = true
                            "br" -> if (inP && inTxBody) {
                                curRuns.add(SlideRun("\n", curSize, curBold, curItalic, curColor))
                            } else if (inCell) {
                                curCellText.append("\n")
                            }
                            "tbl" -> if (inGraphicFrame) { inTable = true; colWidths.clear(); tblRowHeights.clear(); tblFirstRow = true; tblBandRow = true; curTableRows.clear() }
                            "tblPr" -> if (inTable) {
                                p.getAttributeValue(null, "firstRow")?.let { tblFirstRow = it != "0" && it != "false" }
                                p.getAttributeValue(null, "bandRow")?.let { tblBandRow = it != "0" && it != "false" }
                            }
                            "gridCol" -> if (inTable) {
                                colWidths.add(p.getAttributeValue(null, "w")?.toLongOrNull()?.coerceAtLeast(1L) ?: 100000L)
                            }
                            "tr" -> if (inTable) {
                                inRow = true; curRowCells.clear()
                                tblRowHeights.add(p.getAttributeValue(null, "h")?.toFloatOrNull() ?: 370840f)
                            }
                            "tc" -> if (inRow) {
                                inCell = true; curCellText.setLength(0); curCellParagraphs.clear(); curCellRuns.clear()
                                curCellBg = null; curCellBold = false; curCellAlign = "l"; curCellColor = null; curCellFontSizePt = 14f
                                curCellColSpan = p.getAttributeValue(null, "gridSpan")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                curCellHMerge = p.getAttributeValue(null, "hMerge") == "1"
                            }
                            "tcPr" -> if (inCell) inTcPr = true
                            "latin", "sym" -> {
                                val tf = p.getAttributeValue(null, "typeface")
                                if (tf != null) {
                                    val resolved = resolveThemeFont(tf, themeFonts)
                                    if (inRPr) { curRunFont = tf; curFont = resolved }
                                    else if (inDefRPr) {
                                        if (defRPrTarget == "lst" && shapeDefFont == null) shapeDefFont = resolved
                                        else if (defRPrTarget == "p") pDefFont = resolved
                                    }
                                }
                            }
                        }

                        XmlPullParser.TEXT -> {
                            val txt = p.text
                            if (!txt.isNullOrEmpty() && inTextTag) {
                                if ((inR || inFld) && inTxBody) curRunText.append(cleanPua(txt))
                                else if (inCell) { val cleaned = cleanPua(txt); curCellText.append(cleaned); if (inR || inFld) curRunText.append(cleaned) }
                            }
                        }

                        XmlPullParser.END_TAG -> when (p.name) {
                            "spTree" -> inSpTree = false
                            "grpSpPr" -> {
                                if (inGrpSpPr && groupStack.isNotEmpty()) {
                                    groupStack[groupStack.lastIndex] = GroupFrame(
                                        gOffX, gOffY,
                                        if (gExtX > 0.0) gExtX else 1.0,
                                        if (gExtY > 0.0) gExtY else 1.0,
                                        gChOffX, gChOffY,
                                        if (gChExtX > 0.0) gChExtX else 0.0,
                                        if (gChExtY > 0.0) gChExtY else 0.0
                                    )
                                }
                                inGrpSpPr = false
                            }
                            "grpSp" -> if (groupStack.isNotEmpty()) groupStack.removeAt(groupStack.lastIndex)
                            "xfrm", "txXfrm" -> inXfrm = false
                            "spPr" -> inSpPr = false
                        "moveTo" -> if (inPath && custPts.isNotEmpty()) { custCmds.add(CustomPathCmd('M', custPts[0].first, custPts[0].second)); custSubCmd = ""; custPts.clear() }
                        "lnTo" -> if (inPath && custPts.isNotEmpty()) { custCmds.add(CustomPathCmd('L', custPts[0].first, custPts[0].second)); custSubCmd = ""; custPts.clear() }
                        "quadBezTo" -> if (inPath && custPts.size >= 2) { custCmds.add(CustomPathCmd('Q', custPts[0].first, custPts[0].second, custPts[1].first, custPts[1].second)); custSubCmd = ""; custPts.clear() }
                        "cubicBezTo" -> if (inPath && custPts.size >= 3) { custCmds.add(CustomPathCmd('C', custPts[0].first, custPts[0].second, custPts[1].first, custPts[1].second, custPts[2].first, custPts[2].second)); custSubCmd = ""; custPts.clear() }
                        "path" -> inPath = false
                        "custGeom" -> inCustGeom = false
                            "ln" -> inLn = false
                            "srgbClr", "schemeClr" -> if (p.name == pendingColorTag) commitPendingColor()
                            "solidFill" -> inSolidFill = false
                            "gradFill" -> inGradFill = false
                            "fillRef" -> inFillRef = false
                            "lnRef" -> inLnRef = false
                            "style" -> { inStyle = false; inFillRef = false; inLnRef = false }
                            "bodyPr" -> inBodyPr = false
                            "lstStyle" -> inLstStyle = false
                            "defRPr" -> { inDefRPr = false; defRPrTarget = "" }
                            "pPr" -> inPPr = false
                            "rPr" -> inRPr = false
                            "t" -> inTextTag = false
                            "r", "fld" -> {
                                if ((inR || inFld) && inTxBody && curRunText.isNotEmpty()) {
                                    val rt = mapSymbolFont(curRunFont, curRunText.toString())
                                    curRuns.add(SlideRun(rt, curSize, curBold, curItalic, curColor, curUnderline, curStrike, curAllCaps, curFont))
                                } else if ((inR || inFld) && inCell && curRunText.isNotEmpty()) {
                                    val rt = mapSymbolFont(curRunFont, curRunText.toString())
                                    curCellRuns.add(SlideRun(rt, curCellFontSizePt, curBold, curItalic, curCellColor ?: theme["tx1"] ?: Color(0xFF111827), curUnderline, curStrike, curAllCaps, curFont))
                                }
                                if (p.name == "r") inR = false else inFld = false
                            }
                            "p" -> {
                                if (inP && inTxBody && curRuns.isNotEmpty()) {
                                    val combined = curRuns.joinToString("") { it.text }.trim()
                                    if (combined.isNotEmpty()) {
                                        paragraphs.add(SlideParagraph(curRuns.toList(), curAlign, curBullet))
                                    }
                                } else if (inP && inCell) {
                                    if (curCellRuns.isNotEmpty()) {
                                        val combined = curCellRuns.joinToString("") { it.text }.trim()
                                        if (combined.isNotEmpty()) curCellParagraphs.add(SlideParagraph(curCellRuns.toList(), curCellAlign, ""))
                                        curCellRuns.clear()
                                    }
                                    if (curCellText.isNotEmpty() && !curCellText.endsWith("\n")) curCellText.append("\n")
                                }
                                inP = false
                            }
                            "txBody" -> inTxBody = false
                            "tcPr" -> inTcPr = false
                            "tc" -> {
                                if (!curCellHMerge) {
                                    curRowCells.add(
                                        TableCellData(
                                            text = curCellText.toString().trim(),
                                            bgColor = curCellBg,
                                            textColor = curCellColor ?: theme["tx1"] ?: Color(0xFF111827),
                                            bold = curCellBold,
                                            align = curCellAlign,
                                            colSpan = curCellColSpan,
                                            fontSizePt = curCellFontSizePt,
                                            paragraphs = curCellParagraphs.toList()
                                        )
                                    )
                                }
                                inCell = false
                            }
                            "tr" -> {
                                if (curRowCells.isNotEmpty()) curTableRows.add(curRowCells.toList())
                                inRow = false
                            }
                            "tbl" -> inTable = false
                            "sp" -> {
                                if (inSp && !isHidden && !(skipPlaceholders && hasPhTag)) {
                                    val ph = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] }
                                    if (cx == 0L || cy == 0L) {
                                        if (ph != null) { x = ph.x; y = ph.y; cx = ph.cx; cy = ph.cy }
                                        if ((cx == 0L || cy == 0L) && paragraphs.isNotEmpty() && !skipPlaceholders) {
                                            if (phType == "title" || phType == "ctrTitle") {
                                                x = (slideW * 0.06).toLong(); y = (slideH * 0.05).toLong(); cx = (slideW * 0.88).toLong(); cy = (slideH * 0.14).toLong()
                                            } else {
                                                x = (slideW * 0.06).toLong(); y = (slideH * 0.22).toLong(); cx = (slideW * 0.88).toLong(); cy = (slideH * 0.65).toLong()
                                            }
                                        }
                                    }
                                    var spBitmap: Bitmap? = null
                                    if (picRId != null) {
                                        val target = rels[picRId]?.let { resolveRelTarget(xmlPath, it) }
                                        if (target != null && target.substringAfterLast('.', "").lowercase() in imageExts) {
                                            val imgEntry = findZipEntryCaseInsensitive(zipFile, target)
                                            if (imgEntry != null && imgEntry.size <= 50 * 1024 * 1024) {
                                                spBitmap = decodeScaledBitmap(zipFile, imgEntry, 1440)?.let { applySrcRectCrop(it, srcL, srcT, srcR, srcB) }
                                            }
                                        }
                                    }
                                    val gradSpec = if (gradColors.size >= 2) GradientSpec(gradColors.toList(), gradAngle) else null
                                    if (cx > 0L && cy > 0L && (paragraphs.isNotEmpty() || fillColor != null || gradSpec != null || borderColor != null || spBitmap != null)) {
                                        val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                        val anchor = if (curVerticalAnchor != "t") curVerticalAnchor else ph?.verticalAnchor ?: if (shapeKind == "diamond") "ctr" else "t"
                                        elements.add(
                                            SlideElement(
                                                xFrac = (m[0] / slideW).toFloat().coerceIn(-0.05f, 0.99f),
                                                yFrac = (m[1] / slideH).toFloat().coerceIn(-0.05f, 0.99f),
                                                wFrac = (m[2] / slideW).toFloat().coerceIn(0.01f, 1.05f),
                                                hFrac = (m[3] / slideH).toFloat().coerceIn(0.01f, 1.05f),
                                                bgColor = fillColor,
                                                bgGradient = gradSpec,
                                                borderColor = borderColor,
                                                borderWidthPt = borderWidthPt,
                                                shapeKind = shapeKind,
                                                paragraphs = scaleParagraphs(paragraphs.toList(), curFontScale),
                                                bitmap = spBitmap,
                                                zOrder = zCounter++,
                                                verticalCenter = anchor == "ctr",
                                                verticalAnchor = anchor,
                                                rotDeg = shapeRotDeg,
                                                prstGeom = shapePrstGeom,
                                                clipToShape = spBitmap != null && shapeKind != "rect",
                                    customPath = if (custCmds.isNotEmpty() && custPathW > 0f && custPathH > 0f) CustomPathSpec(custPathW, custPathH, custCmds.toList()) else null,
                                    padLeftPt = padL,
                                    padTopPt = padT,
                                    padRightPt = padR,
                                    padBottomPt = padB
                                            )
                                        )
                                    }
                                }
                                inSp = false
                            }
                            "cxnSp" -> {
                                if (inCxnSp && !isHidden && (cx > 0L || cy > 0L)) {
                                    val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                    elements.add(
                                        SlideElement(
                                            xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.99f),
                                            yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.99f),
                                            wFrac = (m[2] / slideW).toFloat().coerceIn(0.004f, 1f),
                                            hFrac = (m[3] / slideH).toFloat().coerceIn(0.004f, 1f),
                                            borderColor = borderColor ?: theme["tx1"] ?: Color(0xFF1E293B),
                                            borderWidthPt = borderWidthPt.coerceAtLeast(1.0f),
                                            isConnector = true,
                                            flipH = flipH,
                                            flipV = flipV,
                                            hasArrowStart = hasArrowStart,
                                            hasArrowEnd = hasArrowEnd,
                                            isDashed = isDashed,
                                            rotDeg = shapeRotDeg,
                                            zOrder = zCounter++
                                        )
                                    )
                                }
                                inCxnSp = false
                            }
                            "pic" -> {
                                if (inPic && !isHidden && !(skipPlaceholders && hasPhTag)) {
                                    var inheritedPh = false
                                    if (picRId != null && (cx <= 0L || cy <= 0L)) {
                                        val ph = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] } ?: placeholders["type:pic"] ?: placeholders["type:obj"] ?: placeholders["type:body"]
                                        if (ph != null) { x = ph.x; y = ph.y; cx = ph.cx; cy = ph.cy; inheritedPh = true }
                                    }
                                    if (picRId != null && cx > 0L && cy > 0L) {
                                        val target = rels[picRId]?.let { resolveRelTarget(xmlPath, it) }
                                        if (target != null) {
                                            val ext = target.substringAfterLast('.', "").lowercase()
                                            if (ext in imageExts) {
                                                val imgEntry = findZipEntryCaseInsensitive(zipFile, target)
                                                if (imgEntry != null && imgEntry.size <= 50 * 1024 * 1024) {
                                                    decodeScaledBitmap(zipFile, imgEntry, 1800)?.let { applySrcRectCrop(it, srcL, srcT, srcR, srcB) }?.let { bmp ->
                                                        val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                                        if (inheritedPh && bmp.width > 0 && bmp.height > 0 && m[2] > 0.0 && m[3] > 0.0) {
                                                            val imgA = bmp.width.toDouble() / bmp.height.toDouble()
                                                            val boxA = m[2] / m[3]
                                                            if (imgA > boxA) { val nh = m[2] / imgA; m[1] += (m[3] - nh) / 2.0; m[3] = nh }
                                                            else { val nw = m[3] * imgA; m[0] += (m[2] - nw) / 2.0; m[2] = nw }
                                                        }
                                                        elements.add(
                                                            SlideElement(
                                                                xFrac = (m[0] / slideW).toFloat().coerceIn(-0.05f, 0.99f),
                                                                yFrac = (m[1] / slideH).toFloat().coerceIn(-0.05f, 0.99f),
                                                                wFrac = (m[2] / slideW).toFloat().coerceIn(0.01f, 1.05f),
                                                                hFrac = (m[3] / slideH).toFloat().coerceIn(0.01f, 1.05f),
                                                                bitmap = bmp,
                                                                borderColor = borderColor,
                                                                borderWidthPt = borderWidthPt,
                                                                shapeKind = shapeKind,
                                                                rotDeg = shapeRotDeg,
                                                                prstGeom = shapePrstGeom,
                                                                clipToShape = shapeKind != "rect",
                                                                zOrder = zCounter++
                                                            )
                                                        )
                                                    }
                                                }
                                            } else if (ext in mediaExts) {
                                                skippedMedia++
                                            }
                                        }
                                    }
                                }
                                inPic = false
                            }
                            "graphicFrame" -> {
                                if (inGraphicFrame && !isHidden && !(skipPlaceholders && hasPhTag)) {
                                    if (curTableRows.isNotEmpty() && cx > 0L && cy > 0L) {
                                        val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                        val totalColW = colWidths.sum().coerceAtLeast(1L).toFloat()
                                        val weights = if (colWidths.isNotEmpty()) colWidths.map { (it / totalColW).coerceAtLeast(0.04f) }
                                            else List(curTableRows.maxOfOrNull { it.size } ?: 1) { 1f }
                                        elements.add(
                                            SlideElement(
                                                xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.98f),
                                                yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.98f),
                                                wFrac = (m[2] / slideW).toFloat().coerceIn(0.08f, 1f),
                                                hFrac = (m[3] / slideH).toFloat().coerceIn(0.06f, 1f),
                                                tableRows = curTableRows.map { r -> r.map { it.text } },
                                                tableData = TableData(weights, curTableRows.toList(), rowHeights = tblRowHeights.toList(), firstRow = tblFirstRow, bandRow = tblBandRow, accentColor = theme["accent1"] ?: Color(0xFFB5945B)),
                                                zOrder = zCounter++
                                            )
                                        )
                                    } else if (hasDiagramRel) {
                                        val nextDrawing = drawingTargets.firstOrNull { it !in processedDrawings }
                                        if (nextDrawing != null) {
                                            processedDrawings.add(nextDrawing)
                                            val m = if (cx > 0L && cy > 0L) {
                                                mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                            } else {
                                                doubleArrayOf(0.0, 0.0, slideW.toDouble(), slideH.toDouble())
                                            }
                                            val smartElems = parseSmartArtDrawing(
                                                zipFile, nextDrawing, m[0].toLong(), m[1].toLong(),
                                                if (cx > 0L) m[2].toLong() else slideW,
                                                if (cy > 0L) m[3].toLong() else slideH,
                                                slideW, slideH, theme, zCounter
                                            )
                                            elements.addAll(smartElems)
                                            zCounter += smartElems.size
                                        }
                                    } else if (chartRId != null && cx > 0L && cy > 0L) {
                            val target = rels[chartRId]
                            if (target != null) {
                                val chart = parseChartXml(zipFile, target, theme)
                                if (chart != null) {
                                    val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                    elements.add(
                                        SlideElement(
                                            xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.98f),
                                            yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.98f),
                                            wFrac = (m[2] / slideW).toFloat().coerceIn(0.05f, 1f),
                                            hFrac = (m[3] / slideH).toFloat().coerceIn(0.05f, 1f),
                                            chartData = chart,
                                            zOrder = zCounter++
                                        )
                                    )
                                }
                            }
                                    }
                                }
                                inGraphicFrame = false
                            }
                        }
                    }
                    ev = p.next()
                }
            }
        }

        return Triple(elements, zCounter, skippedMedia)
    }

    private fun parseChartXml(zipFile: ZipFile, chartPath: String, theme: Map<String, Color>): ChartData? {
        val norm = when {
            chartPath.startsWith("ppt/") -> chartPath
            chartPath.startsWith("/ppt/") -> chartPath.removePrefix("/")
            chartPath.startsWith("../") -> "ppt/" + chartPath.removePrefix("../")
            else -> "ppt/charts/" + chartPath.substringAfterLast('/')
        }
        val entry = zipFile.getEntry(norm) ?: return null
        return runCatching {
            val xml = zipFile.getInputStream(entry).bufferedReader().use { it.readText() }
            val p = Xml.newPullParser().apply { setInput(java.io.StringReader(xml)) }
            var chartType = "bar"
            var title = ""
            val categories = mutableListOf<String>()
            val series = mutableListOf<ChartSeries>()
            var inTitle = false
            var inSer = false
            var inTx = false
            var inCat = false
            var inVal = false
            var inPt = false
            var curSerName = ""
            var curSerColor: Color? = null
            val curVals = mutableListOf<Double>()
            val curCats = mutableListOf<String>()
            val textBuf = StringBuilder()
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                when (ev) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "barChart" -> chartType = "bar"
                        "barDir" -> if (p.getAttributeValue(null, "val") == "bar") chartType = "hbar"
                        "lineChart" -> chartType = "line"
                        "pieChart" -> chartType = "pie"
                        "doughnutChart" -> chartType = "doughnut"
                        "areaChart" -> chartType = "area"
                        "title" -> if (!inSer) { inTitle = true; textBuf.clear() }
                        "ser" -> { inSer = true; curSerName = ""; curSerColor = null; curVals.clear(); curCats.clear() }
                        "tx" -> if (inSer) { inTx = true; textBuf.clear() }
                        "cat" -> if (inSer) { inCat = true; curCats.clear() }
                        "val" -> if (inSer) { inVal = true }
                        "pt" -> if (inCat || inVal) { inPt = true; textBuf.clear() }
                        "srgbClr" -> if (inSer && curSerColor == null) {
                            val hex = p.getAttributeValue(null, "val")
                            if (hex != null && hex.length == 6) {
                                curSerColor = runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
                            }
                        }
                        "schemeClr" -> if (inSer && curSerColor == null) {
                            val key = p.getAttributeValue(null, "val")
                            if (key != null) curSerColor = theme[key]
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inTitle || inTx || inPt) textBuf.append(p.text ?: "")
                    }
                    XmlPullParser.END_TAG -> when (p.name) {
                        "title" -> if (inTitle) {
                            val t = textBuf.toString().trim()
                            if (t.isNotEmpty()) title = t
                            inTitle = false
                        }
                        "tx" -> if (inTx) {
                            curSerName = textBuf.toString().trim()
                            inTx = false
                        }
                        "pt" -> if (inPt) {
                            val t = textBuf.toString().trim()
                            if (inCat) curCats.add(t)
                            else if (inVal) t.toDoubleOrNull()?.let { curVals.add(it) }
                            inPt = false
                        }
                        "cat" -> if (inCat) {
                            if (categories.isEmpty() && curCats.isNotEmpty()) categories.addAll(curCats)
                            inCat = false
                        }
                        "val" -> inVal = false
                        "ser" -> if (inSer) {
                            if (curVals.isNotEmpty()) series.add(ChartSeries(curSerName, curVals.toList(), curSerColor))
                            inSer = false
                        }
                    }
                }
                ev = p.next()
            }
            if (series.isEmpty()) null else ChartData(chartType, title, categories, series)
        }.getOrNull()
    }

    private fun parseSmartArtDrawing(
        zipFile: ZipFile,
        drawingTarget: String,
        frameX: Long,
        frameY: Long,
        frameCx: Long,
        frameCy: Long,
        slideW: Long,
        slideH: Long,
        theme: Map<String, Color>,
        startZOrder: Int
    ): List<SlideElement> {
        val rawShapes = mutableListOf<RawSmartArtShape>()
        val entry = zipFile.getEntry(drawingTarget) ?: return emptyList()
        val drawingFileName = drawingTarget.substringAfterLast('/')
        val drawingRels = readRels(zipFile, "ppt/diagrams/_rels/$drawingFileName.rels")
        var zCounter = startZOrder

        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }

                val groupStack = ArrayList<GroupFrame>()
                var inGrpSpPr = false
                var gOffX = 0.0; var gOffY = 0.0; var gExtX = 1.0; var gExtY = 1.0
                var gChOffX = 0.0; var gChOffY = 0.0; var gChExtX = 1.0; var gChExtY = 1.0

                var inSp = false; var inSpPr = false; var inXfrm = false
                var hasExplicitFill = false; var hasExplicitLn = false; var lnNoFill = false
                var inLn = false; var inSolidFill = false; var inGradFill = false
                var inStyle = false; var inFillRef = false; var inLnRef = false
                var styleFillRefIdx = "0"; var styleLnRefIdx = "0"
                var inTxBody = false; var inBodyPr = false; var inLstStyle = false
                var inP = false; var inPPr = false; var inR = false; var inRPr = false; var inTextTag = false

                var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
                var fillColor: Color? = null
                val gradColors = mutableListOf<Color>()
                var gradAngle = 0f
                var borderColor: Color? = null
                var borderWidthPt = 1f
                var shapeKind = "rect"
                var picRId: String? = null
                var curVerticalAnchor = "ctr"
                var shapeRotDeg = 0f
                var curFontScale = 1f
                var curRunFont = ""

                var shapeDefSize: Float? = null; var shapeDefBold: Boolean? = null; var shapeDefItalic: Boolean? = null
                var pDefSize: Float? = null; var pDefBold: Boolean? = null; var pDefItalic: Boolean? = null

                var pendingColorTag: String? = null; var pendingBaseColor: Color? = null
                var pendingTint: Float? = null; var pendingShade: Float? = null
                var pendingLumMod: Float? = null; var pendingLumOff: Float? = null; var pendingAlpha: Float? = null

                val paragraphs = mutableListOf<SlideParagraph>()
                val curRuns = mutableListOf<SlideRun>()
                var curAlign = "ctr"; var curBullet = ""
                var curSize = 14f; var curBold = false; var curItalic = false
                var curColor = theme["tx1"] ?: Color(0xFF111827)
                val curRunText = StringBuilder()

                fun clearPendingColor() {
                    pendingColorTag = null; pendingBaseColor = null
                    pendingTint = null; pendingShade = null; pendingLumMod = null; pendingLumOff = null; pendingAlpha = null
                }

                fun commitPendingColor() {
                    val base = pendingBaseColor
                    if (base != null) {
                        val c = applyColorMod(base, pendingTint, pendingShade, pendingLumMod, pendingLumOff, pendingAlpha)
                        when {
                            inRPr && inSolidFill -> curColor = c
                            inLn && inSolidFill && !lnNoFill -> { borderColor = c; hasExplicitLn = true }
                            inSpPr && inGradFill && !inLn -> { gradColors.add(c); hasExplicitFill = true }
                            inSpPr && inSolidFill && !inLn -> { fillColor = c; hasExplicitFill = true }
                            inStyle && inFillRef && styleFillRefIdx != "0" && !hasExplicitFill && fillColor == null && gradColors.isEmpty() -> fillColor = c
                            inStyle && inLnRef && styleLnRefIdx != "0" && !hasExplicitLn && !lnNoFill && borderColor == null -> borderColor = c
                        }
                    }
                    clearPendingColor()
                }

                fun resetSp() {
                    x = 0L; y = 0L; cx = 0L; cy = 0L
                    fillColor = null; gradColors.clear(); gradAngle = 0f
                    borderColor = null; borderWidthPt = 1f
                    shapeKind = "rect"; picRId = null; curVerticalAnchor = "ctr"; shapeRotDeg = 0f; curFontScale = 1f
                    shapeDefSize = null; shapeDefBold = null; shapeDefItalic = null
                    pDefSize = null; pDefBold = null; pDefItalic = null
                    clearPendingColor(); paragraphs.clear(); curRuns.clear()
                    inSpPr = false; inXfrm = false; hasExplicitFill = false; hasExplicitLn = false; lnNoFill = false
                    inLn = false; inSolidFill = false; inGradFill = false
                    inStyle = false; inFillRef = false; inLnRef = false; styleFillRefIdx = "0"; styleLnRefIdx = "0"
                    inTxBody = false; inBodyPr = false; inLstStyle = false; inP = false; inPPr = false; inR = false; inRPr = false; inTextTag = false
                }

                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "grpSp" -> groupStack.add(GroupFrame(0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 1.0))
                            "grpSpPr" -> { inGrpSpPr = true; gOffX = 0.0; gOffY = 0.0; gExtX = 1.0; gExtY = 1.0; gChOffX = 0.0; gChOffY = 0.0; gChExtX = 1.0; gChExtY = 1.0 }
                            "sp" -> { inSp = true; resetSp() }
                            "spPr" -> if (inSp) inSpPr = true
                            "xfrm", "txXfrm" -> {
                                inXfrm = true
                                if (inSpPr) p.getAttributeValue(null, "rot")?.toLongOrNull()?.let { shapeRotDeg = (it / 60000.0).toFloat() }
                            }
                            "off" -> {
                                val vx = p.getAttributeValue(null, "x")?.toLongOrNull()
                                val vy = p.getAttributeValue(null, "y")?.toLongOrNull()
                                if (vx != null && vy != null) {
                                    if (inGrpSpPr) { gOffX = vx.toDouble(); gOffY = vy.toDouble() }
                                    else if (inXfrm && inSpPr && cx == 0L) { x = vx; y = vy }
                                }
                            }
                            "ext" -> {
                                val vcx = p.getAttributeValue(null, "cx")?.toLongOrNull()
                                val vcy = p.getAttributeValue(null, "cy")?.toLongOrNull()
                                if (vcx != null && vcy != null) {
                                    if (inGrpSpPr) { gExtX = vcx.toDouble(); gExtY = vcy.toDouble() }
                                    else if (inXfrm && inSpPr && cx == 0L) { cx = vcx; cy = vcy }
                                }
                            }
                            "chOff" -> if (inGrpSpPr) { gChOffX = p.getAttributeValue(null, "x")?.toDoubleOrNull() ?: 0.0; gChOffY = p.getAttributeValue(null, "y")?.toDoubleOrNull() ?: 0.0 }
                            "chExt" -> if (inGrpSpPr) { gChExtX = p.getAttributeValue(null, "cx")?.toDoubleOrNull() ?: 1.0; gChExtY = p.getAttributeValue(null, "cy")?.toDoubleOrNull() ?: 1.0 }
                            "prstGeom" -> if (inSpPr) { shapeKind = mapPrstGeom(p.getAttributeValue(null, "prst") ?: "rect") }
                            "ln" -> if (inSpPr) { inLn = true; p.getAttributeValue(null, "w")?.toFloatOrNull()?.let { borderWidthPt = (it / 12700f).coerceIn(0.6f, 6f) } }
                            "solidFill" -> inSolidFill = true
                            "gradFill" -> if (inSpPr && !inLn) { inGradFill = true; gradColors.clear(); gradAngle = 0f }
                            "lin" -> if (inGradFill) p.getAttributeValue(null, "ang")?.toFloatOrNull()?.let { gradAngle = it / 60000f }
                            "noFill" -> {
                                if (inLn) { borderColor = null; lnNoFill = true; hasExplicitLn = true }
                                else if (inSpPr && !inRPr) { fillColor = null; gradColors.clear(); hasExplicitFill = true }
                            }
                            "style" -> if (inSp) inStyle = true
                            "fillRef" -> if (inStyle) { inFillRef = true; styleFillRefIdx = p.getAttributeValue(null, "idx") ?: "0" }
                            "lnRef" -> if (inStyle) { inLnRef = true; styleLnRefIdx = p.getAttributeValue(null, "idx") ?: "0" }
                            "srgbClr", "schemeClr" -> {
                                pendingColorTag = p.name
                                val v = p.getAttributeValue(null, "val")
                                pendingBaseColor = if (p.name == "srgbClr") parseHexColor(v) else theme[v]
                                pendingTint = null; pendingShade = null; pendingLumMod = null; pendingLumOff = null; pendingAlpha = null
                            }
                            "tint" -> if (pendingColorTag != null) pendingTint = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "shade" -> if (pendingColorTag != null) pendingShade = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "lumMod" -> if (pendingColorTag != null) pendingLumMod = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "lumOff" -> if (pendingColorTag != null) pendingLumOff = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "alpha" -> if (pendingColorTag != null) pendingAlpha = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            "blip" -> if (inSp) {
                                val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                val embedId = p.getAttributeValue(relNs, "embed")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "embed" }?.let { p.getAttributeValue(it) }
                                if (embedId != null) picRId = embedId
                            }
                            "txBody" -> if (inSp) inTxBody = true
                            "bodyPr" -> if (inTxBody) { inBodyPr = true; p.getAttributeValue(null, "anchor")?.let { curVerticalAnchor = it } }
                            "normAutofit" -> if (inBodyPr) p.getAttributeValue(null, "fontScale")?.toFloatOrNull()?.let { curFontScale = (it / 100000f).coerceIn(0.45f, 1.0f) }
                            "lstStyle" -> if (inTxBody) inLstStyle = true
                            "p" -> if (inTxBody) { inP = true; curRuns.clear(); curAlign = "ctr"; curBullet = ""; pDefSize = null; pDefBold = null; pDefItalic = null }
                            "pPr" -> if (inP) { inPPr = true; p.getAttributeValue(null, "algn")?.let { curAlign = it } }
                            "defRPr" -> if (inTxBody && (inLstStyle || inPPr)) {
                                val sz = p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)?.coerceIn(6f, 72f)
                                val b = p.getAttributeValue(null, "b")?.let { it == "1" }
                                val itAttr = p.getAttributeValue(null, "i")?.let { it == "1" }
                                if (inLstStyle) { if (sz != null && shapeDefSize == null) shapeDefSize = sz; if (b != null && shapeDefBold == null) shapeDefBold = b; if (itAttr != null && shapeDefItalic == null) shapeDefItalic = itAttr }
                                if (inPPr) { if (sz != null) pDefSize = sz; if (b != null) pDefBold = b; if (itAttr != null) pDefItalic = itAttr }
                            }
                            "buChar" -> if (inP) { val ch = p.getAttributeValue(null, "char") ?: "•"; curBullet = if (ch.isNotEmpty() && ch[0].code in 0xF000..0xF8FF) "• " else "$ch " }
                            "buAutoNum" -> if (inP) curBullet = "• "
                            "buNone" -> if (inP) curBullet = ""
                            "r" -> if (inP) {
                                inR = true; curRunText.setLength(0); curRunFont = ""
                                curSize = pDefSize ?: shapeDefSize ?: 14f
                                curBold = pDefBold ?: shapeDefBold ?: false
                                curItalic = pDefItalic ?: shapeDefItalic ?: false
                                curColor = theme["tx1"] ?: Color(0xFF111827)
                            }
                            "rPr" -> if (inR) {
                                inRPr = true
                                p.getAttributeValue(null, "sz")?.toFloatOrNull()?.let { curSize = (it / 100f).coerceIn(6f, 72f) }
                                p.getAttributeValue(null, "b")?.let { curBold = it == "1" }
                                p.getAttributeValue(null, "i")?.let { curItalic = it == "1" }
                            }
                            "t" -> if (inR) inTextTag = true
                            "br" -> if (inP) curRuns.add(SlideRun("\n", curSize, curBold, curItalic, curColor))
                        }
                        XmlPullParser.TEXT -> {
                            val txt = p.text
                            if (!txt.isNullOrEmpty() && inTextTag && inR && inTxBody) curRunText.append(cleanPua(txt))
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "grpSpPr" -> {
                                if (inGrpSpPr && groupStack.isNotEmpty()) {
                                    groupStack[groupStack.lastIndex] = GroupFrame(
                                        gOffX, gOffY, if (gExtX > 0.0) gExtX else 1.0, if (gExtY > 0.0) gExtY else 1.0,
                                        gChOffX, gChOffY, if (gChExtX > 0.0) gChExtX else 0.0, if (gChExtY > 0.0) gChExtY else 0.0
                                    )
                                }
                                inGrpSpPr = false
                            }
                            "grpSp" -> if (groupStack.isNotEmpty()) groupStack.removeAt(groupStack.lastIndex)
                            "xfrm", "txXfrm" -> inXfrm = false
                            "spPr" -> inSpPr = false
                            "ln" -> inLn = false
                            "srgbClr", "schemeClr" -> if (p.name == pendingColorTag) commitPendingColor()
                            "solidFill" -> inSolidFill = false
                            "gradFill" -> inGradFill = false
                            "fillRef" -> inFillRef = false
                            "lnRef" -> inLnRef = false
                            "style" -> { inStyle = false; inFillRef = false; inLnRef = false }
                            "bodyPr" -> inBodyPr = false
                            "lstStyle" -> inLstStyle = false
                            "pPr" -> inPPr = false
                            "rPr" -> inRPr = false
                            "t" -> inTextTag = false
                            "r" -> {
                                if (inR && curRunText.isNotEmpty()) {
                                    val rt = mapSymbolFont(curRunFont, curRunText.toString())
                                    curRuns.add(SlideRun(rt, curSize, curBold, curItalic, curColor))
                                }
                                inR = false
                            }
                            "p" -> {
                                if (inP && inTxBody && curRuns.isNotEmpty()) {
                                    if (curRuns.joinToString("") { it.text }.trim().isNotEmpty()) {
                                        paragraphs.add(SlideParagraph(curRuns.toList(), curAlign, curBullet))
                                    }
                                }
                                inP = false
                            }
                            "txBody" -> inTxBody = false
                            "sp" -> {
                                if (inSp && cx > 0L && cy > 0L) {
                                    var bmp: Bitmap? = null
                                    if (picRId != null) {
                                        drawingRels[picRId]?.let { relTarget ->
                                            val resolvedTarget = resolveRelTarget(drawingTarget, relTarget)
                                            if (resolvedTarget.substringAfterLast('.', "").lowercase() in imageExts) {
                                                val imgEntry = findZipEntryCaseInsensitive(zipFile, resolvedTarget)
                                                if (imgEntry != null && imgEntry.size <= 50 * 1024 * 1024) {
                                                    bmp = decodeScaledBitmap(zipFile, imgEntry, 1440)
                                                }
                                            }
                                        }
                                    }
                                    val gradSpec = if (gradColors.size >= 2) GradientSpec(gradColors.toList(), gradAngle) else null
                                    if (bmp != null || paragraphs.isNotEmpty() || fillColor != null || gradSpec != null || borderColor != null) {
                                        val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                        rawShapes.add(
                                            RawSmartArtShape(
                                                x = m[0].toLong(), y = m[1].toLong(), cx = m[2].toLong(), cy = m[3].toLong(),
                                                bgColor = fillColor, bgGradient = gradSpec,
                                                borderColor = borderColor, borderWidthPt = borderWidthPt,
                                                shapeKind = shapeKind,
                                                paragraphs = scaleParagraphs(paragraphs.toList(), curFontScale),
                                                bitmap = bmp,
                                                verticalAnchor = curVerticalAnchor,
                                                rotDeg = shapeRotDeg,
                                                zOrder = zCounter++
                                            )
                                        )
                                    }
                                }
                                inSp = false
                            }
                        }
                    }
                    ev = p.next()
                }
            }
        }

        if (rawShapes.isEmpty()) return emptyList()

        val minX = rawShapes.minOf { it.x }
        val maxX = rawShapes.maxOf { it.x + it.cx }
        val minY = rawShapes.minOf { it.y }
        val maxY = rawShapes.maxOf { it.y + it.cy }
        val spanW = (maxX - minX).coerceAtLeast(1L)
        val spanH = (maxY - minY).coerceAtLeast(1L)

        val outOfFrame = minX < frameX || minY < frameY || maxX > frameX + frameCx || maxY > frameY + frameCy
        val isZeroBased = (minX >= 0L && minY >= 0L && maxX <= frameCx * 1.15 && maxY <= frameCy * 1.15 && (frameX > 0L || frameY > 0L))
        val shouldNormalize = frameCx > 0L && frameCy > 0L && (outOfFrame || isZeroBased)

        val scaleX = if (shouldNormalize) frameCx.toDouble() / spanW.toDouble() else 1.0
        val scaleY = if (shouldNormalize) frameCy.toDouble() / spanH.toDouble() else 1.0

        return rawShapes.map { s ->
            val nx = if (shouldNormalize) frameX + (s.x - minX) * scaleX else s.x.toDouble()
            val ny = if (shouldNormalize) frameY + (s.y - minY) * scaleY else s.y.toDouble()
            val ncx = if (shouldNormalize) s.cx * scaleX else s.cx.toDouble()
            val ncy = if (shouldNormalize) s.cy * scaleY else s.cy.toDouble()
            SlideElement(
                xFrac = (nx / slideW).toFloat().coerceIn(0f, 0.99f),
                yFrac = (ny / slideH).toFloat().coerceIn(0f, 0.99f),
                wFrac = (ncx / slideW).toFloat().coerceIn(0.015f, 1f),
                hFrac = (ncy / slideH).toFloat().coerceIn(0.015f, 1f),
                bgColor = s.bgColor,
                bgGradient = s.bgGradient,
                borderColor = s.borderColor,
                borderWidthPt = s.borderWidthPt,
                shapeKind = s.shapeKind,
                paragraphs = s.paragraphs,
                bitmap = s.bitmap,
                zOrder = s.zOrder,
                verticalCenter = s.verticalAnchor == "ctr",
                verticalAnchor = s.verticalAnchor,
                rotDeg = s.rotDeg
            )
        }
    }

    private fun mapSymbolFont(fontName: String, raw: String): String {
        val f = fontName.lowercase()
        val isWing = f.contains("wingding") || f.contains("webding")
        val isSym = f == "symbol" || f.contains("symbol")
        if (!isWing && !isSym) return raw
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val c = if (ch.code in 0xF000..0xF0FF) (ch.code - 0xF000).toChar() else ch
            val mapped = if (isWing) {
                when (c) {
                    '\u00FC' -> "✓"
                    'þ', '\u00FE' -> "☑"
                    'û', '\u00FB' -> "✗"
                    'ý', '\u00FD' -> "☒"
                    '§', '\u00A7' -> "▪"
                    'n' -> "■"
                    'o' -> "❏"
                    'p' -> "❑"
                    'q' -> "❑"
                    'r' -> "❒"
                    'l' -> "●"
                    'm' -> "○"
                    'v' -> "❖"
                    'w' -> "◆"
                    'u' -> "◆"
                    'Ø', '\u00D8' -> "➢"
                    'à', '\u00E0' -> "➔"
                    'ß', '\u00DF' -> "⬅"
                    'á', '\u00E1' -> "⬆"
                    'â', '\u00E2' -> "⬇"
                    'è', '\u00E8' -> "➔"
                    'ê', '\u00EA' -> "➔"
                    'ð', '\u00F0' -> "➔"
                    'J' -> "☺"
                    'K' -> "😐"
                    'L' -> "☹"
                    '*' -> "✉"
                    '(' -> "☎"
                    '«', '\u00AB' -> "★"
                    '¨', '\u00A8' -> "□"
                    '-' -> "–"
                    else -> "•"
                }
            } else {
                when (c) {
                    '·', '\u00B7' -> "•"
                    '-' -> "–"
                    '®', '\u00AE' -> "→"
                    '¬', '\u00AC' -> "←"
                    '­', '\u00AD' -> "↑"
                    '¯', '\u00AF' -> "↓"
                    'Þ', '\u00DE' -> "⇒"
                    '£', '\u00A3' -> "≤"
                    '³', '\u00B3' -> "≥"
                    '¹', '\u00B9' -> "≠"
                    '»', '\u00BB' -> "≈"
                    '±', '\u00B1' -> "±"
                    '´', '\u00B4' -> "×"
                    '¸', '\u00B8' -> "÷"
                    '¥', '\u00A5' -> "∞"
                    'a' -> "α"
                    'b' -> "β"
                    'g' -> "γ"
                    'd' -> "δ"
                    'm' -> "μ"
                    'p' -> "π"
                    's' -> "σ"
                    'W' -> "Ω"
                    'D' -> "Δ"
                    'S' -> "Σ"
                    else -> c.toString()
                }
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun cleanPua(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
          when (ch.code) {
                0xF0FC -> sb.append("✓")
                0xF0FE -> sb.append("☑")
                0xF0FB -> sb.append("✗")
                0xF0A7 -> sb.append("▪")
                0xF06E -> sb.append("■")
                0xF06C -> sb.append("●")
                0xF06F -> sb.append("❏")
                0xF071 -> sb.append("❑")
                0xF076 -> sb.append("❖")
                0xF0D8 -> sb.append("➢")
                0xF0E0 -> sb.append("➔")
                0xF0B7 -> sb.append("•")
                0xF02D -> sb.append("–")
                0xF0A8 -> sb.append("□")
                0xF04A -> sb.append("☺")
                in 0xF000..0xF8FF -> sb.append("•")
                else -> if (ch.code >= 32 || ch == '\t') sb.append(ch)
          }
        }
        return sb.toString()
    }

    private fun parseHexColor(hex: String?): Color? {
        if (hex == null || hex.length != 6) return null
        return runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
    }

    private fun findZipEntryCaseInsensitive(zipFile: ZipFile, target: String): ZipEntry? {
        zipFile.getEntry(target)?.let { return it }
        val norm = target.trimStart('/')
        zipFile.getEntry(norm)?.let { return it }
        val entries = zipFile.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.name.equals(norm, ignoreCase = true)) return e
        }
        return null
    }

    private fun applySrcRectCrop(bmp: Bitmap, srcL: Int, srcT: Int, srcR: Int, srcB: Int): Bitmap {
        val l = srcL / 100000f; val t = srcT / 100000f; val r = srcR / 100000f; val b = srcB / 100000f
        if (l < 0f || t < 0f || r < 0f || b < 0f || (l + r) >= 0.92f || (t + b) >= 0.92f) return bmp
        if (srcL <= 0 && srcT <= 0 && srcR <= 0 && srcB <= 0) return bmp
        val cropX = (bmp.width * (srcL / 100000.0)).toInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
        val cropY = (bmp.height * (srcT / 100000.0)).toInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
        val cropW = (bmp.width - cropX - (bmp.width * (srcR / 100000.0)).toInt()).coerceIn(1, (bmp.width - cropX).coerceAtLeast(1))
        val cropH = (bmp.height - cropY - (bmp.height * (srcB / 100000.0)).toInt()).coerceIn(1, (bmp.height - cropY).coerceAtLeast(1))
        return if (cropX == 0 && cropY == 0 && cropW == bmp.width && cropH == bmp.height) bmp
        else runCatching { Bitmap.createBitmap(bmp, cropX, cropY, cropW, cropH) }.getOrDefault(bmp)
    }

    fun renderDeckToHtml(file: File, maxSlides: Int = 100): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>*{box-sizing:border-box}body{margin:0;background:#111827;font-family:sans-serif;padding:16px}.slide{position:relative;width:100%;max-width:1280px;margin:0 auto 24px;overflow:hidden;background:#fff;box-shadow:0 8px 24px rgba(0,0,0,.35)}.el{position:absolute;overflow:hidden;user-select:text;-webkit-user-select:text}.el img{width:100%;height:100%;object-fit:fill;display:block}.el p{margin:0 0 4px;line-height:1.25}</style></head><body>")
        fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun cssColor(c: Color): String {
            val a = (c.alpha * 255).toInt().coerceIn(0, 255)
            val r = (c.red * 255).toInt().coerceIn(0, 255)
            val g = (c.green * 255).toInt().coerceIn(0, 255)
            val b = (c.blue * 255).toInt().coerceIn(0, 255)
            return "rgba($r,$g,$b,${a / 255f})"
        }
        ZipFile(file).use { zip ->
            val size = readSlideSize(zip)
            val slideRatioCss = String.format(java.util.Locale.US, "%.4f", size.first.toDouble().coerceAtLeast(1.0) / size.second.toDouble().coerceAtLeast(1.0))
            val nums = readSlideOrder(zip)
            for (n in nums.take(maxSlides.coerceAtLeast(1))) {
                val slide = loadSlide(zip, n, size.first, size.second)
                sb.append("<section class=\"slide\" data-slide=\"${slide.slideNumber}\" style=\"aspect-ratio:$slideRatioCss;background:${cssColor(slide.backgroundColor)};\">")
                slide.backgroundBitmap?.let { bmp ->
                    val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 90, os)
                    val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP)
                    sb.append("<img src=\"data:image/png;base64,$b64\" style=\"position:absolute;inset:0;width:100%;height:100%;object-fit:cover;\" alt=\"\"/>")
                }
                for (el in slide.elements.sortedBy { it.zOrder }) {
                    val rot = if (el.rotDeg != 0f) "transform:rotate(${el.rotDeg}deg);transform-origin:center center;" else ""
                    val bg = el.bgColor?.let { "background:${cssColor(it)};" } ?: ""
                    val brd = el.borderColor?.let { "border:${el.borderWidthPt}px solid ${cssColor(it)};" } ?: ""
                    val rad = if (el.shapeKind == "oval") "border-radius:50%;" else if (el.shapeKind == "roundRect") "border-radius:10px;" else ""
                    sb.append("<div class=\"el\" style=\"left:${el.xFrac * 100f}%;top:${el.yFrac * 100f}%;width:${el.wFrac * 100f}%;height:${el.hFrac * 100f}%;$bg$brd$rad$rot\">")
                    el.bitmap?.let { bmp ->
                        val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 90, os)
                        val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP)
                        sb.append("<img src=\"data:image/png;base64,$b64\" alt=\"\"/>")
                    }
                    for (para in el.paragraphs) {
                        val al = when (para.align) { "ctr" -> "center"; "r" -> "right"; "just" -> "justify"; else -> "left" }
                        sb.append("<p style=\"text-align:$al;\">")
                        if (para.bullet.isNotEmpty()) sb.append(esc(para.bullet))
                        for (run in para.runs) {
                            sb.append("<span style=\"font-size:${run.fontSizePt}pt;font-weight:${if (run.bold) "700" else "400"};font-style:${if (run.italic) "italic" else "normal"};color:${cssColor(run.color)};\">${esc(run.text)}</span>")
                        }
                        sb.append("</p>")
                    }
                    if (el.tableRows.isNotEmpty()) {
                        sb.append("<table style=\"width:100%;height:100%;border-collapse:collapse;font-size:11px;background:#fff;\">")
                        el.tableRows.forEachIndexed { rIdx, row ->
                            sb.append("<tr style=\"${if (rIdx == 0) "background:#1e3a8a;color:#fff;font-weight:700;" else if (rIdx % 2 == 0) "background:#f3f4f6;color:#111827;" else "background:#fff;color:#111827;"}\">")
                            for (cell in row) {
                                val tag = if (rIdx == 0) "th" else "td"
                                sb.append("<$tag style=\"border:1px solid #cbd5e1;padding:4px 6px;text-align:left;vertical-align:top;\">${esc(cell)}</$tag>")
                            }
                            sb.append("</tr>")
                        }
                        sb.append("</table>")
                    }
                    sb.append("</div>")
                }
                sb.append("</section>")
            }
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    fun decodeScaledBitmap(zipFile: ZipFile, entry: ZipEntry, maxDim: Int): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            zipFile.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, opts) }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            zipFile.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull()
    }
}
