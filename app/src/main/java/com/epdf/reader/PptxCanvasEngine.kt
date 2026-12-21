package com.epdf.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.compose.ui.graphics.Color
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipEntry
import java.util.zip.ZipFile; import android.util.Base64; import java.io.ByteArrayOutputStream; import java.io.File

data class SlideRun(
    val text: String,
    val fontSizePt: Float = 18f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val color: Color = Color(0xFF111827)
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
    val borderColor: Color? = null,
    val borderWidthPt: Float = 1f,
    val shapeKind: String = "rect",
    val paragraphs: List<SlideParagraph> = emptyList(),
    val bitmap: Bitmap? = null,
    val tableRows: List<List<String>> = emptyList(),
    val isConnector: Boolean = false,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val hasArrowEnd: Boolean = false,
    val zOrder: Int = 0,
    val verticalCenter: Boolean = false, val rotDeg: Float = 0f, val prstGeom: String = ""
)

data class PositionedSlide(
    val slideNumber: Int,
    val aspectRatio: Float,
    val slideWidthPt: Float,
    val backgroundColor: Color,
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

private data class PlaceholderRect(
    val x: Long,
    val y: Long,
    val cx: Long,
    val cy: Long,
    val defaultFontPt: Float? = null
)

private data class RawSmartArtShape(
    val x: Long,
    val y: Long,
    val cx: Long,
    val cy: Long,
    val bgColor: Color?,
    val borderColor: Color?,
    val borderWidthPt: Float,
    val shapeKind: String,
    val paragraphs: List<SlideParagraph>,
    val bitmap: Bitmap?,
    val verticalCenter: Boolean,
    val zOrder: Int
)

object PptxCanvasEngine {
    private val imageExts = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "jfif", "heic", "heif")
    private val mediaExts = setOf("mp4", "mov", "avi", "wmv", "m4v", "mp3", "wav", "m4a", "bin")
    private val diagramDataRegex = Regex("""diagrams/data(\d+)\.xml""", RegexOption.IGNORE_CASE)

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

    private fun readThemeColors(zipFile: ZipFile, themePath: String = "ppt/theme/theme1.xml"): Map<String, Color> {
        val defaults = mutableMapOf(
            "dk1" to Color(0xFF111827), "tx1" to Color(0xFF111827),
            "lt1" to Color(0xFFFFFFFF), "bg1" to Color(0xFFFFFFFF),
            "dk2" to Color(0xFF334155), "tx2" to Color(0xFF334155),
            "lt2" to Color(0xFFF1F5F9), "bg2" to Color(0xFFF1F5F9),
            "accent1" to Color(0xFF2563EB), "accent2" to Color(0xFFEA580C),
            "accent3" to Color(0xFF64748B), "accent4" to Color(0xFFD97706),
            "accent5" to Color(0xFF0284C7), "accent6" to Color(0xFF16A34A)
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
                            "dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6" -> curSlot = p.name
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

    private fun readPlaceholders(zipFile: ZipFile, xmlPath: String): Map<String, PlaceholderRect> {
        val result = mutableMapOf<String, PlaceholderRect>()
        val entry = zipFile.getEntry(xmlPath) ?: return result
        runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inSp = false
                var phType: String? = null
                var phIdx: String? = null
                var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
                var defSz: Float? = null
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "sp", "pic" -> { inSp = true; phType = null; phIdx = null; x = 0; y = 0; cx = 0; cy = 0; defSz = null }
                            "ph" -> if (inSp) {
                                phType = p.getAttributeValue(null, "type")
                                phIdx = p.getAttributeValue(null, "idx")
                            }
                            "off" -> if (inSp && cx == 0L) {
                                x = p.getAttributeValue(null, "x")?.toLongOrNull() ?: 0L
                                y = p.getAttributeValue(null, "y")?.toLongOrNull() ?: 0L
                            }
                            "ext" -> if (inSp && cx == 0L) {
                                cx = p.getAttributeValue(null, "cx")?.toLongOrNull() ?: 0L
                                cy = p.getAttributeValue(null, "cy")?.toLongOrNull() ?: 0L
                            }
                            "defRPr" -> if (inSp && defSz == null) {
                                defSz = p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)
                            }
                        }
                        XmlPullParser.END_TAG -> if ((p.name == "sp" || p.name == "pic") && inSp) {
                            if (cx > 0L && cy > 0L) {
                                val rect = PlaceholderRect(x, y, cx, cy, defSz)
                                if (!phIdx.isNullOrBlank()) result["idx:$phIdx"] = rect
                                if (!phType.isNullOrBlank()) result["type:$phType"] = rect
                            }
                            inSp = false
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return result
    }

    private fun readBackgroundColor(zipFile: ZipFile, xmlPath: String, theme: Map<String, Color>): Color? {
        val entry = zipFile.getEntry(xmlPath) ?: return null
        return runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inBg = false
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        when (p.name) {
                            "bg" -> inBg = true
                            "srgbClr" -> if (inBg) return parseHexColor(p.getAttributeValue(null, "val"))
                            "schemeClr" -> if (inBg) return theme[p.getAttributeValue(null, "val")]
                        }
                    } else if (ev == XmlPullParser.END_TAG && p.name == "bg") {
                        inBg = false
                    }
                    ev = p.next()
                }
            }
            null
        }.getOrNull()
    }

    private fun readBackgroundBitmap(zipFile: ZipFile, xmlPath: String, relsPath: String): Bitmap? {
        val entry = zipFile.getEntry(xmlPath) ?: return null
        val targetRels = readRels(zipFile, relsPath)
        if (targetRels.isEmpty()) return null
        return runCatching {
            zipFile.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inBg = false
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        when (p.name) {
                            "bg" -> inBg = true
                            "blip" -> if (inBg) {
                                val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                val embedId = p.getAttributeValue(relNs, "embed")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "embed" }?.let { p.getAttributeValue(it) }
                                    ?: p.getAttributeValue(relNs, "link")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "link" }?.let { p.getAttributeValue(it) }
                                if (embedId != null) {
                                    val rawTarget = targetRels[embedId]
                                    if (rawTarget != null) {
                                        val resolved = when {
                                            rawTarget.startsWith("../") -> rawTarget.replaceFirst("../", "ppt/")
                                            rawTarget.startsWith("/") -> rawTarget.removePrefix("/")
                                            rawTarget.startsWith("ppt/") -> rawTarget
                                            else -> {
                                                val baseDir = xmlPath.substringBeforeLast('/', "ppt")
                                                "$baseDir/$rawTarget"
                                            }
                                        }
                                        val imgEntry = zipFile.getEntry(resolved)
                                        if (imgEntry != null) {
                                            return decodeScaledBitmap(zipFile, imgEntry, 1280)
                                        }
                                    }
                                }
                            }
                        }
                    } else if (ev == XmlPullParser.END_TAG && p.name == "bg") {
                        inBg = false
                    }
                    ev = p.next()
                }
            }
            null
        }.getOrNull()
    }

    private fun applyColorMod(
        base: Color,
        tint: Float?,
        shade: Float?,
        lumMod: Float?,
        lumOff: Float?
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
        return Color(
            red = r.coerceIn(0f, 1f),
            green = g.coerceIn(0f, 1f),
            blue = b.coerceIn(0f, 1f),
            alpha = base.alpha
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
                    run.copy(fontSizePt = (run.fontSizePt * fontScale).coerceIn(6f, 72f))
                }
            )
        }
    }

    private fun applyDarkFillContrast(bgColor: Color?, paragraphs: List<SlideParagraph>, defaultTxColor: Color): List<SlideParagraph> {
        if (bgColor == null) return paragraphs
        val lum = 0.299f * bgColor.red + 0.587f * bgColor.green + 0.114f * bgColor.blue
        if (lum >= 0.52f) return paragraphs
        val darkDefault = Color(0xFF111827)
        return paragraphs.map { p -> p.copy(runs = p.runs.map { r -> if (r.color == defaultTxColor || r.color == darkDefault) r.copy(color = Color.White) else r }) }
    }

    fun loadSlide(zipFile: ZipFile, slideNum: Int, slideW: Long, slideH: Long): PositionedSlide {
        val ratio = (slideW.toFloat() / maxOf(1L, slideH).toFloat()).coerceIn(1.1f, 2.2f)
        val slideWidthPt = (slideW / 12700f).coerceIn(400f, 1600f)
        val slideEntry = zipFile.getEntry("ppt/slides/slide$slideNum.xml")
            ?: return PositionedSlide(slideNum, ratio, slideWidthPt, Color.White, null, emptyList(), 0)

        var theme = readThemeColors(zipFile)
        val rels = readRels(zipFile, "ppt/slides/_rels/slide$slideNum.xml.rels")

        val drawingTargets = rels.values
            .filter { it.contains("diagrams/drawing", ignoreCase = true) }
            .map { target ->
                when {
                    target.startsWith("../") -> target.replaceFirst("../", "ppt/")
                    target.startsWith("/") -> target.removePrefix("/")
                    target.startsWith("ppt/") -> target
                    else -> "ppt/slides/$target"
                }
            }
            .distinct()
            .toMutableList()

        // Fallback: if diagrams/drawing target is missing, infer from diagrams/data(\d+).xml
        for (target in rels.values) {
            val m = diagramDataRegex.find(target)
            if (m != null) {
                val num = m.groupValues[1]
                val inferred = "ppt/diagrams/drawing$num.xml"
                if (inferred !in drawingTargets && zipFile.getEntry(inferred) != null) {
                    drawingTargets.add(inferred)
                }
            }
        }
        val processedDrawings = mutableSetOf<String>()

        // Inherit placeholders and background from slideLayout & slideMaster
        val placeholders = mutableMapOf<String, PlaceholderRect>()
        var inheritedBg: Color? = null
        val layoutTarget = rels.values.firstOrNull { it.contains("slideLayout") }?.replace("../", "ppt/")
        var layoutRelsPath: String? = null
        var masterTarget: String? = null
        var masterRelsPath: String? = null
        if (layoutTarget != null) {
            val layoutName = layoutTarget.substringAfterLast('/')
            layoutRelsPath = "ppt/slideLayouts/_rels/$layoutName.rels"
            val layoutRels = readRels(zipFile, layoutRelsPath)
            masterTarget = layoutRels.values.firstOrNull { it.contains("slideMaster") }?.replace("../", "ppt/")
            if (masterTarget != null) {
                val masterName = masterTarget.substringAfterLast('/')
                masterRelsPath = "ppt/slideMasters/_rels/$masterName.rels"; val masterRels = readRels(zipFile, masterRelsPath); val masterThemeTarget = masterRels.values.firstOrNull { it.contains("theme/") }; if (masterThemeTarget != null) { val masterThemePath = if (masterThemeTarget.startsWith("../")) masterThemeTarget.replaceFirst("../", "ppt/") else if (masterThemeTarget.startsWith("/")) masterThemeTarget.removePrefix("/") else if (masterThemeTarget.startsWith("ppt/")) masterThemeTarget else "ppt/slideMasters/$masterThemeTarget"; theme = readThemeColors(zipFile, masterThemePath) }
                placeholders.putAll(readPlaceholders(zipFile, masterTarget))
                inheritedBg = readBackgroundColor(zipFile, masterTarget, theme)
            }
            placeholders.putAll(readPlaceholders(zipFile, layoutTarget))
            readBackgroundColor(zipFile, layoutTarget, theme)?.let { inheritedBg = it }
        }

        var bgColor = inheritedBg ?: Color(0xFFFFFFFF)
        var bgBitmap: Bitmap? = null
        val elements = mutableListOf<SlideElement>()
        var skippedMedia = 0
        var zCounter = 0

        runCatching {
            zipFile.getInputStream(slideEntry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }

                val groupStack = ArrayList<GroupFrame>()
                var inGrpSpPr = false
                var gOffX = 0.0; var gOffY = 0.0; var gExtX = 0.0; var gExtY = 0.0
                var gChOffX = 0.0; var gChOffY = 0.0; var gChExtX = 0.0; var gChExtY = 0.0

                var fallbackDepth = 0
                var inChoice = false
                var choiceHasPicOrSp = false; var elementsBeforeChoice = 0
                var allowFallback = false
                var inBg = false
                var inSp = false
                var inStyle = false
                var inFillRef = false
                var inLnRef = false
                var styleFillRefIdx = "0"
                var styleLnRefIdx = "0"
                var curVerticalCenter = false
                var inPic = false
                var inCxnSp = false
                var inGraphicFrame = false
                var inSpPr = false; var inXfrm = false; var hasExplicitFill = false
                var inLn = false
                var inSolidFill = false
                var inNoFill = false
                var inTxBody = false
                var inBodyPr = false
                var inLstStyle = false
                var inP = false
                var inPPr = false
                var inR = false
                var inRPr = false
                var inTable = false
                var inRow = false
                var inCell = false

                var phType: String? = null
                var phIdx: String? = null
                var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
                var flipH = false; var flipV = false
                var hasArrowEnd = false
                var fillColor: Color? = null
                var borderColor: Color? = null
                var borderWidthPt = 1f
                var shapeKind = "rect"
                var picRId: String? = null

                var shapeRotDeg = 0f; var shapePrstGeom = ""; var srcL = 0; var srcT = 0; var srcR = 0; var srcB = 0; var curFontScale = 1f; var curRunFont = ""
                var shapeDefSize: Float? = null
                var shapeDefBold: Boolean? = null
                var shapeDefItalic: Boolean? = null
                var pDefSize: Float? = null
                var pDefBold: Boolean? = null
                var pDefItalic: Boolean? = null

                var pendingColorTag: String? = null
                var pendingBaseColor: Color? = null
                var pendingTint: Float? = null
                var pendingShade: Float? = null
                var pendingLumMod: Float? = null
                var pendingLumOff: Float? = null

                val paragraphs = mutableListOf<SlideParagraph>()
                val curRuns = mutableListOf<SlideRun>()
                var curAlign = "l"
                var curBullet = ""
                var curSize = 18f
                var curBold = false
                var curItalic = false
                var curColor = Color(0xFF111827)
                val curRunText = StringBuilder()

                val curTable = mutableListOf<List<String>>()
                val curRowCells = mutableListOf<String>()
                val curCellText = StringBuilder()

                fun clearPendingColor() {
                    pendingColorTag = null
                    pendingBaseColor = null
                    pendingTint = null
                    pendingShade = null
                    pendingLumMod = null
                    pendingLumOff = null
                }

                fun commitPendingColor() {
                    val base = pendingBaseColor
                    if (base != null) {
                        val c = applyColorMod(base, pendingTint, pendingShade, pendingLumMod, pendingLumOff)
                        when {
                            inRPr && inSolidFill -> curColor = c
                            inLn && inSolidFill -> borderColor = c
                            inSpPr && inSolidFill && !inLn && !inNoFill -> { fillColor = c; hasExplicitFill = true }
                            inStyle && inFillRef && styleFillRefIdx != "0" && !hasExplicitFill && fillColor == null && !inNoFill -> { val hasMod = pendingLumMod != null || pendingLumOff != null || pendingTint != null || pendingShade != null; fillColor = if (!hasMod && styleFillRefIdx == "1") applyColorMod(base, 0.25f, null, null, null) else c }
                            inStyle && inLnRef && styleLnRefIdx != "0" && borderColor == null -> borderColor = c
                            inBg && inSolidFill -> bgColor = c
                        }
                    }
                    clearPendingColor()
                }

                fun resetShapeState() {
                    phType = null; phIdx = null
                    x = 0L; y = 0L; cx = 0L; cy = 0L
                    flipH = false; flipV = false; hasArrowEnd = false
                    fillColor = null; borderColor = null; borderWidthPt = 1f
                    shapeKind = "rect"; picRId = null; curVerticalCenter = false
                    curFontScale = 1f
                    shapeDefSize = null; shapeDefBold = null; shapeDefItalic = null
                    pDefSize = null; pDefBold = null; pDefItalic = null
                    clearPendingColor()
                    paragraphs.clear(); curRuns.clear()
                    inSpPr = false; inXfrm = false; hasExplicitFill = false; inLn = false; inSolidFill = false; inNoFill = false
                    inStyle = false; inFillRef = false; inLnRef = false
                    styleFillRefIdx = "0"; styleLnRefIdx = "0"
                    inTxBody = false; inBodyPr = false; inLstStyle = false; inPPr = false; shapeRotDeg = 0f; shapePrstGeom = ""; srcL = 0; srcT = 0; srcR = 0; srcB = 0
                }

                fun resolveColor(tag: String, value: String?): Color? {
                    if (value.isNullOrBlank()) return null
                    return if (tag == "srgbClr") parseHexColor(value) else theme[value]
                }

                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && p.name == "AlternateContent") { choiceHasPicOrSp = false; allowFallback = false; ev = p.next(); continue }
                    if (ev == XmlPullParser.START_TAG && p.name == "Choice") { inChoice = true; choiceHasPicOrSp = false; elementsBeforeChoice = elements.size; ev = p.next(); continue }
                    if (ev == XmlPullParser.END_TAG && p.name == "Choice") { inChoice = false; choiceHasPicOrSp = (elements.size > elementsBeforeChoice); ev = p.next(); continue }
                    if (ev == XmlPullParser.START_TAG && p.name == "Fallback") { if (fallbackDepth == 0 && !choiceHasPicOrSp) allowFallback = true
                        fallbackDepth++
                        ev = p.next()
                        continue
                    }
                    if (ev == XmlPullParser.END_TAG && p.name == "Fallback") {
                        if (fallbackDepth == 1) allowFallback = false; if (fallbackDepth > 0) fallbackDepth--
                        ev = p.next()
                        continue
                    }
                    // choiceHasPicOrSp is determined on END_TAG of Choice
                    if (fallbackDepth > 0 && !allowFallback) {
                        ev = p.next()
                        continue
                    }
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "bg" -> inBg = true
                            "grpSp" -> {
                                // Push placeholder frame; updated when grpSpPr ends
                                groupStack.add(GroupFrame(0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 1.0))
                            }
                            "grpSpPr" -> {
                                inGrpSpPr = true
                                gOffX = 0.0; gOffY = 0.0; gExtX = 1.0; gExtY = 1.0
                                gChOffX = 0.0; gChOffY = 0.0; gChExtX = 1.0; gChExtY = 1.0
                            }
                            "sp" -> { inSp = true; resetShapeState() }
                            "pic" -> { inPic = true; resetShapeState() }
                            "cxnSp" -> { inCxnSp = true; resetShapeState() }
                            "graphicFrame" -> { inGraphicFrame = true; resetShapeState(); curTable.clear() }
                            "ph" -> if (inSp || inPic) {
                                phType = p.getAttributeValue(null, "type")
                                phIdx = p.getAttributeValue(null, "idx")
                            }
                            "spPr" -> if (inSp || inPic || inCxnSp) inSpPr = true
                            "xfrm", "txXfrm" -> { inXfrm = true; if (inSpPr) {
                                if (p.getAttributeValue(null, "flipH") == "1") flipH = true
                                if (p.getAttributeValue(null, "flipV") == "1") flipV = true; val r = p.getAttributeValue(null, "rot")?.toLongOrNull(); if (r != null) shapeRotDeg = (r / 60000.0).toFloat() }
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
                            "prstGeom" -> if (inSpPr) {
                                val prst = p.getAttributeValue(null, "prst") ?: "rect"; shapePrstGeom = prst
                                shapeKind = when {
                                    prst.contains("round", ignoreCase = true) -> "roundRect"
                                    prst.contains("diamond", ignoreCase = true) || prst.contains("flowChartDecision", ignoreCase = true) -> "diamond"
                                    prst.contains("ellipse", ignoreCase = true) || prst.contains("oval", ignoreCase = true) -> "oval"
                                    prst.contains("Arrow", ignoreCase = true) -> if (prst.equals("downArrow", true)) "downArrow" else if (prst.equals("upArrow", true)) "upArrow" else if (prst.equals("leftArrow", true)) "leftArrow" else if (prst.equals("rightArrow", true)) "rightArrow" else "arrow"
                                    else -> "rect"
                                }
                            }
                            "ln" -> if (inSpPr) {
                                inLn = true
                                p.getAttributeValue(null, "w")?.toFloatOrNull()?.let {
                                    borderWidthPt = (it / 12700f).coerceIn(0.6f, 6f)
                                }
                            }
                            "tailEnd", "headEnd" -> if (inLn) {
                                val type = p.getAttributeValue(null, "type")
                                if (type != null && type != "none") hasArrowEnd = true
                            }
                            "solidFill" -> { inSolidFill = true; inNoFill = false }
                            "noFill" -> {
                                inNoFill = true
                                if (inSpPr && !inLn && !inRPr) { fillColor = null; hasExplicitFill = true }
                            }
                            "srgbClr", "schemeClr" -> {
                                pendingColorTag = p.name
                                pendingBaseColor = resolveColor(p.name, p.getAttributeValue(null, "val"))
                                pendingTint = null; pendingShade = null; pendingLumMod = null; pendingLumOff = null
                            }
                            "tint" -> if (pendingColorTag != null) {
                                pendingTint = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "shade" -> if (pendingColorTag != null) {
                                pendingShade = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "lumMod" -> if (pendingColorTag != null) {
                                pendingLumMod = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "lumOff" -> if (pendingColorTag != null) {
                                pendingLumOff = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "blip" -> {
                                val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                val embedId = p.getAttributeValue(relNs, "embed")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "embed" }?.let { p.getAttributeValue(it) }
                                    ?: p.getAttributeValue(relNs, "link")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "link" }?.let { p.getAttributeValue(it) }
                                if ((inPic || inSp) && embedId != null) {
                                    picRId = embedId
                                } else if (inBg && embedId != null) {
                                    val target = rels[embedId]?.replace("../", "ppt/")
                                    if (target != null) {
                                        findZipEntryCaseInsensitive(zipFile, target)?.let { bgBitmap = decodeScaledBitmap(zipFile, it, 1280) }
                                    }
                                }
                            }
                            "srcRect" -> if (inPic || inSp) { srcL = p.getAttributeValue(null, "l")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcL; srcT = p.getAttributeValue(null, "t")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcT; srcR = p.getAttributeValue(null, "r")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcR; srcB = p.getAttributeValue(null, "b")?.toIntOrNull()?.coerceIn(0, 99000) ?: srcB }
                            "style" -> if (inSp || inCxnSp) inStyle = true
                            "fillRef" -> if (inStyle) { inFillRef = true; styleFillRefIdx = p.getAttributeValue(null, "idx") ?: "0" }
                            "lnRef" -> if (inStyle) { inLnRef = true; styleLnRefIdx = p.getAttributeValue(null, "idx") ?: "0" }
                            "txBody" -> if (inSp) inTxBody = true
                            "bodyPr" -> if (inTxBody) {
                                inBodyPr = true
                                if (p.getAttributeValue(null, "anchor") == "ctr") curVerticalCenter = true
                            }
                            "normAutofit" -> if (inBodyPr) {
                                p.getAttributeValue(null, "fontScale")?.toFloatOrNull()?.let {
                                    curFontScale = (it / 100000f).coerceIn(0.45f, 1.0f)
                                }
                            }
                            "lstStyle" -> if (inTxBody) inLstStyle = true
                            "p" -> if (inTxBody || inCell) {
                                inP = true; curRuns.clear(); curAlign = "l"; curBullet = ""
                                pDefSize = null; pDefBold = null; pDefItalic = null
                            }
                            "pPr" -> if (inP) {
                                inPPr = true
                                p.getAttributeValue(null, "algn")?.let { curAlign = it }
                            }
                            "defRPr" -> if (inTxBody && (inLstStyle || inPPr)) {
                                val sz = p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)?.coerceIn(6f, 72f)
                                val b = p.getAttributeValue(null, "b")?.let { it == "1" }
                                val itAttr = p.getAttributeValue(null, "i")?.let { it == "1" }
                                if (inLstStyle) {
                                    if (sz != null && shapeDefSize == null) shapeDefSize = sz
                                    if (b != null && shapeDefBold == null) shapeDefBold = b
                                    if (itAttr != null && shapeDefItalic == null) shapeDefItalic = itAttr
                                }
                                if (inPPr) {
                                    if (sz != null) pDefSize = sz
                                    if (b != null) pDefBold = b
                                    if (itAttr != null) pDefItalic = itAttr
                                }
                            }
                            "buChar" -> if (inP) {
                                val ch = p.getAttributeValue(null, "char") ?: "•"
                                curBullet = if (ch.isNotEmpty() && ch[0].code in 0xF000..0xF8FF) "• " else "$ch "
                            }
                            "buAutoNum" -> if (inP) { curBullet = "• " }
                            "buNone" -> if (inP) { curBullet = "" }
                            "r" -> if (inP) {
                                inR = true; curRunText.setLength(0); curRunFont = ""
                                val phRect = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] }
                                curSize = pDefSize ?: shapeDefSize ?: phRect?.defaultFontPt ?: if (phType == "title" || phType == "ctrTitle") 32f else 18f
                                curBold = pDefBold ?: shapeDefBold ?: (phType == "title" || phType == "ctrTitle")
                                curItalic = pDefItalic ?: shapeDefItalic ?: false
                                curColor = theme["tx1"] ?: Color(0xFF111827)
                            }
                            "rPr" -> if (inR) {
                                inRPr = true
                                p.getAttributeValue(null, "sz")?.toFloatOrNull()?.let { curSize = (it / 100f).coerceIn(6f, 72f) }
                                p.getAttributeValue(null, "b")?.let { curBold = it == "1" }
                                p.getAttributeValue(null, "i")?.let { curItalic = it == "1" }
                            }
                            "br" -> if (inP) { curRuns.add(SlideRun("\n", curSize, curBold, curItalic, curColor)) }
                            "tbl" -> if (inGraphicFrame) inTable = true
                            "tr" -> if (inTable) { inRow = true; curRowCells.clear() }
                            "tc" -> if (inRow) { inCell = true; curCellText.setLength(0) }; "latin", "sym" -> if (inRPr) { p.getAttributeValue(null, "typeface")?.let { curRunFont = it } }
                        }

                        XmlPullParser.TEXT -> {
                            val txt = p.text
                            if (!txt.isNullOrEmpty()) {
                                if (inR && inTxBody) curRunText.append(cleanPua(txt))
                                else if (inCell) curCellText.append(cleanPua(txt))
                            }
                        }

                        XmlPullParser.END_TAG -> when (p.name) {
                            "bg" -> inBg = false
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
                            "ln" -> inLn = false
                            "srgbClr", "schemeClr" -> if (p.name == pendingColorTag) commitPendingColor()
                            "solidFill" -> inSolidFill = false
                            "fillRef" -> inFillRef = false
                            "lnRef" -> inLnRef = false
                            "style" -> { inStyle = false; inFillRef = false; inLnRef = false }
                            "bodyPr" -> inBodyPr = false
                            "lstStyle" -> inLstStyle = false
                            "pPr" -> inPPr = false
                            "rPr" -> inRPr = false
                            "r" -> {
                                if (inR && curRunText.isNotEmpty()) {
                                    val rt = if (curRunFont.contains("Wingdings", ignoreCase = true) && curRunText.toString() == "J") "☺" else curRunText.toString(); curRuns.add(SlideRun(rt, curSize, curBold, curItalic, curColor))
                                }
                                inR = false
                            }
                            "p" -> {
                                if (inP && inTxBody && curRuns.isNotEmpty()) {
                                    val combined = curRuns.joinToString("") { it.text }.trim()
                                    if (combined.isNotEmpty()) {
                                        paragraphs.add(SlideParagraph(curRuns.toList(), curAlign, curBullet))
                                    }
                                }
                                inP = false
                            }
                            "txBody" -> inTxBody = false
                            "tc" -> { curRowCells.add(curCellText.toString().trim()); inCell = false }
                            "tr" -> { if (curRowCells.any { it.isNotBlank() }) curTable.add(curRowCells.toList()); inRow = false }
                            "tbl" -> inTable = false
                            "sp" -> {
                                if (inSp) {
                                    if (cx == 0L || cy == 0L) {
                                        val ph = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] }
                                        if (ph != null) { x = ph.x; y = ph.y; cx = ph.cx; cy = ph.cy }
                                        if ((cx == 0L || cy == 0L) && paragraphs.isNotEmpty()) {
                                            if (phType == "title" || phType == "ctrTitle") { x = (slideW * 0.06).toLong(); y = (slideH * 0.05).toLong(); cx = (slideW * 0.88).toLong(); cy = (slideH * 0.14).toLong() }
                                            else { x = (slideW * 0.06).toLong(); y = (slideH * 0.22).toLong(); cx = (slideW * 0.88).toLong(); cy = (slideH * 0.65).toLong() }
                                        }
                                    }
                                    var spBitmap: Bitmap? = null; if (picRId != null) { val target = rels[picRId]?.replace("../", "ppt/"); if (target != null && target.substringAfterLast('.', "").lowercase() in imageExts) { val entry = findZipEntryCaseInsensitive(zipFile, target); if (entry != null && entry.size <= 50 * 1024 * 1024) { spBitmap = decodeScaledBitmap(zipFile, entry, 1440)?.let { applySrcRectCrop(it, srcL, srcT, srcR, srcB) } } } }; if (cx > 0L && cy > 0L && (paragraphs.isNotEmpty() || fillColor != null || borderColor != null || spBitmap != null)) {
                                        val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                        val scaledParagraphs = applyDarkFillContrast(fillColor, scaleParagraphs(paragraphs.toList(), curFontScale), theme["tx1"] ?: Color(0xFF111827))
                                        elements.add(
                                            SlideElement(
                                                xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.99f),
                                                yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.99f),
                                                wFrac = (m[2] / slideW).toFloat().coerceIn(0.015f, 1f),
                                                hFrac = (m[3] / slideH).toFloat().coerceIn(0.015f, 1f),
                                                bgColor = fillColor,
                                                borderColor = borderColor,
                                                borderWidthPt = borderWidthPt,
                                                shapeKind = shapeKind,
                                                paragraphs = scaledParagraphs,
                                                zOrder = zCounter++,
                                                bitmap = spBitmap, verticalCenter = curVerticalCenter || shapeKind == "diamond" || shapeKind == "roundRect", rotDeg = shapeRotDeg, prstGeom = shapePrstGeom
                                            )
                                        )
                                    }
                                }
                                inSp = false
                            }
                            "cxnSp" -> {
                                if (inCxnSp && (cx > 0L || cy > 0L)) {
                                    val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                    elements.add(
                                        SlideElement(
                                            xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.99f),
                                            yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.99f),
                                            wFrac = (m[2] / slideW).toFloat().coerceIn(0.004f, 1f),
                                            hFrac = (m[3] / slideH).toFloat().coerceIn(0.004f, 1f),
                                            borderColor = borderColor ?: Color(0xFF1E293B),
                                            borderWidthPt = borderWidthPt.coerceAtLeast(1.2f),
                                            isConnector = true,
                                            flipH = flipH,
                                            flipV = flipV,
                                            hasArrowEnd = hasArrowEnd,
                                            zOrder = zCounter++
                                        )
                                    )
                                }
                                inCxnSp = false
                            }
                            "pic" -> {
                                var inheritedPh = false; if (inPic && picRId != null && (cx <= 0L || cy <= 0L)) { val ph = phIdx?.let { placeholders["idx:$it"] } ?: phType?.let { placeholders["type:$it"] } ?: placeholders["type:pic"] ?: placeholders["type:obj"] ?: placeholders["type:body"]; if (ph != null) { x = ph.x; y = ph.y; cx = ph.cx; cy = ph.cy; inheritedPh = true } }; if (inPic && picRId != null && cx > 0L && cy > 0L) {
                                    val target = rels[picRId]?.replace("../", "ppt/")
                                    if (target != null) {
                                        val ext = target.substringAfterLast('.', "").lowercase()
                                        if (ext in imageExts) {
                                            val entry = findZipEntryCaseInsensitive(zipFile, target)
                                            if (entry != null && entry.size <= 50 * 1024 * 1024) {
                                                decodeScaledBitmap(zipFile, entry, 1800)?.let { applySrcRectCrop(it, srcL, srcT, srcR, srcB) }?.let { bmp ->
                                                    val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack); if (inheritedPh && bmp.width > 0 && bmp.height > 0 && m[2] > 0.0 && m[3] > 0.0) { val imgA = bmp.width.toDouble() / bmp.height.toDouble(); val boxA = m[2] / m[3]; if (imgA > boxA) { val nh = m[2] / imgA; m[1] += (m[3] - nh) / 2.0; m[3] = nh } else { val nw = m[3] * imgA; m[0] += (m[2] - nw) / 2.0; m[2] = nw } }
                                                    elements.add(
                                                        SlideElement(
                                                            xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.99f),
                                                            yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.99f),
                                                            wFrac = (m[2] / slideW).toFloat().coerceIn(0.02f, 1f),
                                                            hFrac = (m[3] / slideH).toFloat().coerceIn(0.02f, 1f),
                                                            bitmap = bmp, rotDeg = shapeRotDeg, prstGeom = shapePrstGeom,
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
                                inPic = false
                            }
                            "graphicFrame" -> {
                                if (inGraphicFrame && curTable.isEmpty()) {
                                    val nextDrawing = drawingTargets.firstOrNull { it !in processedDrawings }
                                    if (nextDrawing != null) {
                                        processedDrawings.add(nextDrawing)
                                        val m = if (cx > 0L && cy > 0L) {
                                            mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                        } else {
                                            doubleArrayOf(0.0, 0.0, slideW.toDouble(), slideH.toDouble())
                                        }
                                        val frameX = m[0].toLong()
                                        val frameY = m[1].toLong()
                                        val frameCx = if (cx > 0L) m[2].toLong() else slideW
                                        val frameCy = if (cy > 0L) m[3].toLong() else slideH
                                        val smartElems = parseSmartArtDrawing(
                                            zipFile, nextDrawing, frameX, frameY, frameCx, frameCy,
                                            slideW, slideH, theme, zCounter
                                        )
                                        elements.addAll(smartElems)
                                        zCounter += smartElems.size
                                    }
                                }
                                if (inGraphicFrame && curTable.isNotEmpty() && cx > 0L && cy > 0L) {
                                    val m = mapGroupRect(x.toDouble(), y.toDouble(), cx.toDouble(), cy.toDouble(), groupStack)
                                    elements.add(
                                        SlideElement(
                                            xFrac = (m[0] / slideW).toFloat().coerceIn(0f, 0.98f),
                                            yFrac = (m[1] / slideH).toFloat().coerceIn(0f, 0.98f),
                                            wFrac = (m[2] / slideW).toFloat().coerceIn(0.08f, 1f),
                                            hFrac = (m[3] / slideH).toFloat().coerceIn(0.06f, 1f),
                                            tableRows = curTable.toList(),
                                            zOrder = zCounter++
                                        )
                                    )
                                }
                                inGraphicFrame = false
                            }
                        }
                    }
                    ev = p.next()
                }
            }
        }

        // Inherit background bitmap from slideLayout or slideMaster if slide has none
        if (bgBitmap == null && layoutTarget != null && layoutRelsPath != null) {
            bgBitmap = readBackgroundBitmap(zipFile, layoutTarget, layoutRelsPath)
        }
        if (bgBitmap == null && masterTarget != null && masterRelsPath != null) {
            bgBitmap = readBackgroundBitmap(zipFile, masterTarget, masterRelsPath)
        }

        for (target in drawingTargets) {
            if (target !in processedDrawings) {
                processedDrawings.add(target)
                val smartElems = parseSmartArtDrawing(
                    zipFile, target, 0L, 0L, slideW, slideH, slideW, slideH, theme, zCounter
                )
                elements.addAll(smartElems)
                zCounter += smartElems.size
            }
        }

        return PositionedSlide(slideNum, ratio, slideWidthPt, bgColor, bgBitmap, elements.sortedBy { it.zOrder }, skippedMedia)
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

                var inSp = false
                var inSpPr = false; var inXfrm = false; var hasExplicitFill = false
                var inLn = false
                var inSolidFill = false
                var inNoFill = false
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
                var inRPr = false

                var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
                var fillColor: Color? = null
                var borderColor: Color? = null
                var borderWidthPt = 1f
                var shapeKind = "rect"
                var picRId: String? = null
                var curVerticalCenter = false

                var shapeRotDeg = 0f; var shapePrstGeom = ""; var srcL = 0; var srcT = 0; var srcR = 0; var srcB = 0; var curFontScale = 1f; var curRunFont = ""
                var shapeDefSize: Float? = null
                var shapeDefBold: Boolean? = null
                var shapeDefItalic: Boolean? = null
                var pDefSize: Float? = null
                var pDefBold: Boolean? = null
                var pDefItalic: Boolean? = null

                var pendingColorTag: String? = null
                var pendingBaseColor: Color? = null
                var pendingTint: Float? = null
                var pendingShade: Float? = null
                var pendingLumMod: Float? = null
                var pendingLumOff: Float? = null

                val paragraphs = mutableListOf<SlideParagraph>()
                val curRuns = mutableListOf<SlideRun>()
                var curAlign = "l"
                var curBullet = ""
                var curSize = 14f
                var curBold = false
                var curItalic = false
                var curColor = theme["tx1"] ?: Color(0xFF111827)
                val curRunText = StringBuilder()

                fun clearPendingColor() {
                    pendingColorTag = null
                    pendingBaseColor = null
                    pendingTint = null
                    pendingShade = null
                    pendingLumMod = null
                    pendingLumOff = null
                }

                fun commitPendingColor() {
                    val base = pendingBaseColor
                    if (base != null) {
                        val c = applyColorMod(base, pendingTint, pendingShade, pendingLumMod, pendingLumOff)
                        when {
                            inRPr && inSolidFill -> curColor = c
                            inLn && inSolidFill -> borderColor = c
                            inSpPr && inSolidFill && !inLn && !inNoFill -> { fillColor = c; hasExplicitFill = true }
                            inStyle && inFillRef && styleFillRefIdx != "0" && !hasExplicitFill && fillColor == null && !inNoFill -> { val hasMod = pendingLumMod != null || pendingLumOff != null || pendingTint != null || pendingShade != null; fillColor = if (!hasMod && styleFillRefIdx == "1") applyColorMod(base, 0.25f, null, null, null) else c }
                            inStyle && inLnRef && styleLnRefIdx != "0" && borderColor == null -> borderColor = c
                        }
                    }
                    clearPendingColor()
                }

                fun resetSp() {
                    x = 0L; y = 0L; cx = 0L; cy = 0L
                    fillColor = null; borderColor = null; borderWidthPt = 1f
                    shapeKind = "rect"; picRId = null; curVerticalCenter = false
                    curFontScale = 1f
                    shapeDefSize = null; shapeDefBold = null; shapeDefItalic = null
                    pDefSize = null; pDefBold = null; pDefItalic = null
                    clearPendingColor()
                    paragraphs.clear(); curRuns.clear()
                    inSpPr = false; inXfrm = false; hasExplicitFill = false; inLn = false; inSolidFill = false; inNoFill = false
                    inStyle = false; inFillRef = false; inLnRef = false
                    styleFillRefIdx = "0"; styleLnRefIdx = "0"
                    inTxBody = false; inBodyPr = false; inLstStyle = false; inP = false; inPPr = false; inR = false; inRPr = false
                }

                fun resolveColor(tag: String, value: String?): Color? {
                    if (value.isNullOrBlank()) return null
                    return if (tag == "srgbClr") parseHexColor(value) else theme[value]
                }

                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "sp" -> { inSp = true; resetSp() }
                            "spPr" -> if (inSp) inSpPr = true
                            "xfrm", "txXfrm" -> inXfrm = true
                            "off" -> if (inXfrm && inSpPr && cx == 0L) {
                                x = p.getAttributeValue(null, "x")?.toLongOrNull() ?: 0L
                                y = p.getAttributeValue(null, "y")?.toLongOrNull() ?: 0L
                            }
                            "ext" -> if (inXfrm && inSpPr && cx == 0L) {
                                cx = p.getAttributeValue(null, "cx")?.toLongOrNull() ?: 0L
                                cy = p.getAttributeValue(null, "cy")?.toLongOrNull() ?: 0L
                            }
                            "prstGeom" -> if (inSpPr) {
                                val prst = p.getAttributeValue(null, "prst") ?: "rect"
                                shapeKind = when {
                                    prst.contains("round", ignoreCase = true) -> "roundRect"
                                    prst.contains("diamond", ignoreCase = true) || prst.contains("flowChartDecision", ignoreCase = true) -> "diamond"
                                    prst.contains("ellipse", ignoreCase = true) || prst.contains("oval", ignoreCase = true) -> "oval"
                                    prst.contains("Arrow", ignoreCase = true) -> if (prst.equals("downArrow", true)) "downArrow" else if (prst.equals("upArrow", true)) "upArrow" else if (prst.equals("leftArrow", true)) "leftArrow" else if (prst.equals("rightArrow", true)) "rightArrow" else "arrow"
                                    else -> "rect"
                                }
                            }
                            "ln" -> if (inSpPr) {
                                inLn = true
                                p.getAttributeValue(null, "w")?.toFloatOrNull()?.let {
                                    borderWidthPt = (it / 12700f).coerceIn(0.6f, 6f)
                                }
                            }
                            "solidFill" -> { inSolidFill = true; inNoFill = false }
                            "noFill" -> {
                                inNoFill = true
                                if (inSpPr && !inLn && !inRPr) { fillColor = null; hasExplicitFill = true }
                            }
                            "style" -> if (inSp) inStyle = true
                            "fillRef" -> if (inStyle) {
                                inFillRef = true
                                styleFillRefIdx = p.getAttributeValue(null, "idx") ?: "0"
                            }
                            "lnRef" -> if (inStyle) {
                                inLnRef = true
                                styleLnRefIdx = p.getAttributeValue(null, "idx") ?: "0"
                            }
                            "srgbClr", "schemeClr" -> {
                                pendingColorTag = p.name
                                pendingBaseColor = resolveColor(p.name, p.getAttributeValue(null, "val"))
                                pendingTint = null; pendingShade = null; pendingLumMod = null; pendingLumOff = null
                            }
                            "tint" -> if (pendingColorTag != null) {
                                pendingTint = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "shade" -> if (pendingColorTag != null) {
                                pendingShade = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "lumMod" -> if (pendingColorTag != null) {
                                pendingLumMod = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "lumOff" -> if (pendingColorTag != null) {
                                pendingLumOff = p.getAttributeValue(null, "val")?.toFloatOrNull()?.div(100000f)
                            }
                            "blip" -> if (inSp) {
                                val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                val embedId = p.getAttributeValue(relNs, "embed")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "embed" }?.let { p.getAttributeValue(it) }
                                    ?: p.getAttributeValue(relNs, "link")
                                    ?: (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "link" }?.let { p.getAttributeValue(it) }
                                if (embedId != null) picRId = embedId
                            }
                            "txBody" -> if (inSp) inTxBody = true
                            "bodyPr" -> if (inTxBody) {
                                inBodyPr = true
                                if (p.getAttributeValue(null, "anchor") == "ctr") curVerticalCenter = true
                            }
                            "normAutofit" -> if (inBodyPr) {
                                p.getAttributeValue(null, "fontScale")?.toFloatOrNull()?.let {
                                    curFontScale = (it / 100000f).coerceIn(0.45f, 1.0f)
                                }
                            }
                            "lstStyle" -> if (inTxBody) inLstStyle = true
                            "p" -> if (inTxBody) {
                                inP = true; curRuns.clear(); curAlign = "l"; curBullet = ""
                                pDefSize = null; pDefBold = null; pDefItalic = null
                            }
                            "pPr" -> if (inP) {
                                inPPr = true
                                p.getAttributeValue(null, "algn")?.let { curAlign = it }
                            }
                            "defRPr" -> if (inTxBody && (inLstStyle || inPPr)) {
                                val sz = p.getAttributeValue(null, "sz")?.toFloatOrNull()?.div(100f)?.coerceIn(6f, 72f)
                                val b = p.getAttributeValue(null, "b")?.let { it == "1" }
                                val itAttr = p.getAttributeValue(null, "i")?.let { it == "1" }
                                if (inLstStyle) {
                                    if (sz != null && shapeDefSize == null) shapeDefSize = sz
                                    if (b != null && shapeDefBold == null) shapeDefBold = b
                                    if (itAttr != null && shapeDefItalic == null) shapeDefItalic = itAttr
                                }
                                if (inPPr) {
                                    if (sz != null) pDefSize = sz
                                    if (b != null) pDefBold = b
                                    if (itAttr != null) pDefItalic = itAttr
                                }
                            }
                            "buChar" -> if (inP) {
                                val ch = p.getAttributeValue(null, "char") ?: "•"
                                curBullet = if (ch.isNotEmpty() && ch[0].code in 0xF000..0xF8FF) "• " else "$ch "
                            }
                            "buAutoNum" -> if (inP) { curBullet = "• " }
                            "buNone" -> if (inP) { curBullet = "" }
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
                            "br" -> if (inP) { curRuns.add(SlideRun("\n", curSize, curBold, curItalic, curColor)) }
                        }

                        XmlPullParser.TEXT -> {
                            val txt = p.text
                            if (!txt.isNullOrEmpty() && inR && inTxBody) {
                                curRunText.append(cleanPua(txt))
                            }
                        }

                        XmlPullParser.END_TAG -> when (p.name) {
                            "xfrm", "txXfrm" -> inXfrm = false
                            "spPr" -> inSpPr = false
                            "ln" -> inLn = false
                            "srgbClr", "schemeClr" -> if (p.name == pendingColorTag) commitPendingColor()
                            "solidFill" -> inSolidFill = false
                            "fillRef" -> inFillRef = false
                            "lnRef" -> inLnRef = false
                            "style" -> { inStyle = false; inFillRef = false; inLnRef = false }
                            "bodyPr" -> inBodyPr = false
                            "lstStyle" -> inLstStyle = false
                            "pPr" -> inPPr = false
                            "rPr" -> inRPr = false
                            "r" -> {
                                if (inR && curRunText.isNotEmpty()) {
                                    val rt = if (curRunFont.contains("Wingdings", ignoreCase = true) && curRunText.toString() == "J") "☺" else curRunText.toString(); curRuns.add(SlideRun(rt, curSize, curBold, curItalic, curColor))
                                }
                                inR = false
                            }
                            "p" -> {
                                if (inP && inTxBody && curRuns.isNotEmpty()) {
                                    val combined = curRuns.joinToString("") { it.text }.trim()
                                    if (combined.isNotEmpty()) {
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
                                        val relTarget = drawingRels[picRId]
                                        if (relTarget != null) {
                                            val resolvedTarget = when {
                                                relTarget.startsWith("../") -> relTarget.replaceFirst("../", "ppt/")
                                                relTarget.startsWith("/") -> relTarget.removePrefix("/")
                                                relTarget.startsWith("ppt/") -> relTarget
                                                else -> "ppt/diagrams/$relTarget"
                                            }
                                            val ext = resolvedTarget.substringAfterLast('.', "").lowercase()
                                            if (ext in imageExts) {
                                                val imgEntry = zipFile.getEntry(resolvedTarget)
                                                if (imgEntry != null && imgEntry.size <= 50 * 1024 * 1024) {
                                                    bmp = decodeScaledBitmap(zipFile, imgEntry, 1440)
                                                }
                                            }
                                        }
                                    }

                                    if (bmp != null || paragraphs.isNotEmpty() || fillColor != null || borderColor != null) {
                                        rawShapes.add(
                                            RawSmartArtShape(
                                                x = x,
                                                y = y,
                                                cx = cx,
                                                cy = cy,
                                                bgColor = fillColor,
                                                borderColor = borderColor,
                                                borderWidthPt = borderWidthPt,
                                                shapeKind = shapeKind,
                                                paragraphs = scaleParagraphs(paragraphs.toList(), curFontScale),
                                                bitmap = bmp,
                                                verticalCenter = curVerticalCenter || shapeKind == "diamond" || shapeKind == "roundRect",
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
        val isZeroBased = (minX >= 0L && minY >= 0L && maxX <= frameCx * 1.15 && maxY <= frameCy * 1.15 && (frameX > 0L || frameY > 0L)) ||
            (minX <= frameCx * 0.15 && minY <= frameCy * 0.15 && (frameX > 0L || frameY > 0L))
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
                borderColor = s.borderColor,
                borderWidthPt = s.borderWidthPt,
                shapeKind = s.shapeKind,
                paragraphs = applyDarkFillContrast(s.bgColor, s.paragraphs, theme["tx1"] ?: Color(0xFF111827)),
                bitmap = s.bitmap,
                zOrder = s.zOrder,
                verticalCenter = s.verticalCenter
            )
        }
    }

    private fun cleanPua(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (ch == '\uF04A') sb.append("☺") else if (ch.code in 0xF000..0xF8FF) sb.append("• ")
            else if (ch.code >= 32 || ch == '\t') sb.append(ch)
        }
        return sb.toString()
    }

    private fun parseHexColor(hex: String?): Color? {
        if (hex == null || hex.length != 6) return null
        return runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
    }

    private fun findZipEntryCaseInsensitive(zipFile: ZipFile, target: String): ZipEntry? { findZipEntryCaseInsensitive(zipFile, target)?.let { return it }; val norm = target.trimStart('/'); zipFile.getEntry(norm)?.let { return it }; val entries = zipFile.entries(); while (entries.hasMoreElements()) { val e = entries.nextElement(); if (e.name.equals(norm, ignoreCase = true)) return e }; return null }

    private fun applySrcRectCrop(bmp: Bitmap, srcL: Int, srcT: Int, srcR: Int, srcB: Int): Bitmap { if (srcL <= 0 && srcT <= 0 && srcR <= 0 && srcB <= 0) return bmp; val cropX = (bmp.width * (srcL / 100000.0)).toInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)); val cropY = (bmp.height * (srcT / 100000.0)).toInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)); val cropW = (bmp.width - cropX - (bmp.width * (srcR / 100000.0)).toInt()).coerceIn(1, (bmp.width - cropX).coerceAtLeast(1)); val cropH = (bmp.height - cropY - (bmp.height * (srcB / 100000.0)).toInt()).coerceIn(1, (bmp.height - cropY).coerceAtLeast(1)); return if (cropX == 0 && cropY == 0 && cropW == bmp.width && cropH == bmp.height) bmp else runCatching { Bitmap.createBitmap(bmp, cropX, cropY, cropW, cropH) }.getOrDefault(bmp) }

    fun renderDeckToHtml(file: File, maxSlides: Int = 100): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>*{box-sizing:border-box}body{margin:0;background:#111827;font-family:sans-serif;padding:16px}.slide{position:relative;width:100%;max-width:1280px;aspect-ratio:16/9;margin:0 auto 24px;overflow:hidden;background:#fff;box-shadow:0 8px 24px rgba(0,0,0,.35)}.el{position:absolute;overflow:hidden;user-select:text;-webkit-user-select:text}.el img{width:100%;height:100%;object-fit:fill;display:block}.el p{margin:0 0 4px;line-height:1.25}.arrow{position:absolute;inset:0;width:100%;height:100%}</style></head><body>")
        fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun cssColor(c: Color): String { val a = (c.alpha * 255).toInt().coerceIn(0, 255); val r = (c.red * 255).toInt().coerceIn(0, 255); val g = (c.green * 255).toInt().coerceIn(0, 255); val b = (c.blue * 255).toInt().coerceIn(0, 255); return "rgba(" + r + "," + g + "," + b + "," + (a / 255f) + ")" }
        ZipFile(file).use { zip ->
            val size = readSlideSize(zip)
            val nums = ArrayList<Int>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) { val nm = entries.nextElement().name; if (nm.startsWith("ppt/slides/slide", true) && nm.endsWith(".xml", true)) { nm.substring(16, nm.length - 4).toIntOrNull()?.let { nums.add(it) } } }
            nums.sort()
            for (n in nums.take(maxSlides.coerceAtLeast(1))) {
                val slide = loadSlide(zip, n, size.first, size.second)
                sb.append("<section class=\"slide\" data-slide=\"" + slide.slideNumber + "\" style=\"background:" + cssColor(slide.backgroundColor) + ";\">")
                slide.backgroundBitmap?.let { bmp -> val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 90, os); val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP); sb.append("<img src=\"data:image/png;base64," + b64 + "\" style=\"position:absolute;inset:0;width:100%;height:100%;object-fit:cover;\" alt=\"\"/>") }
                for (el in slide.elements.sortedBy { it.zOrder }) {
                    val rot = if (el.rotDeg != 0f) "transform:rotate(" + el.rotDeg + "deg);transform-origin:center center;" else ""
                    val bg = el.bgColor?.let { "background:" + cssColor(it) + ";" } ?: ""
                    val brd = el.borderColor?.let { "border:" + el.borderWidthPt + "px solid " + cssColor(it) + ";" } ?: ""
                    val rad = if (el.shapeKind == "oval") "border-radius:50%;" else if (el.shapeKind == "roundRect") "border-radius:10px;" else ""
                    sb.append("<div class=\"el\" style=\"left:" + (el.xFrac * 100f) + "%;top:" + (el.yFrac * 100f) + "%;width:" + (el.wFrac * 100f) + "%;height:" + (el.hFrac * 100f) + "%;" + bg + brd + rad + rot + "\">")
                    if (el.shapeKind == "downArrow" || el.shapeKind == "upArrow" || el.shapeKind == "leftArrow" || el.shapeKind == "rightArrow") {
                        val pts = when (el.shapeKind) { "downArrow" -> "35,0 65,0 65,55 95,55 50,100 5,55 35,55"; "upArrow" -> "50,0 95,45 65,45 65,100 35,100 35,45 5,45"; "leftArrow" -> "0,50 45,5 45,35 100,35 100,65 45,65 45,95"; else -> "0,35 55,35 55,5 100,50 55,95 55,65 0,65" }
                        sb.append("<svg class=\"arrow\" viewBox=\"0 0 100 100\" preserveAspectRatio=\"none\"><polygon points=\"" + pts + "\" fill=\"" + (el.bgColor?.let { cssColor(it) } ?: "#2563eb") + "\"/></svg>")
                    }
                    el.bitmap?.let { bmp -> val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 90, os); val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP); sb.append("<img src=\"data:image/png;base64," + b64 + "\" alt=\"\"/>") }
                    for (para in el.paragraphs) {
                        val al = when (para.align) { "ctr" -> "center"; "r" -> "right"; "just" -> "justify"; else -> "left" }
                        sb.append("<p style=\"text-align:" + al + ";\">")
                        if (para.bullet.isNotEmpty()) sb.append(esc(para.bullet) + " ")
                        for (run in para.runs) {
                            sb.append("<span style=\"font-size:" + run.fontSizePt + "pt;font-weight:" + (if (run.bold) "700" else "400") + ";font-style:" + (if (run.italic) "italic" else "normal") + ";color:" + cssColor(run.color) + ";\">" + esc(run.text) + "</span>")
                        }
                        sb.append("</p>")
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

    fun renderDeckToHtml(file: File, maxSlides: Int = 100): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>*{box-sizing:border-box}body{margin:0;background:#111827;font-family:sans-serif;padding:16px}.slide{position:relative;width:100%;max-width:1280px;aspect-ratio:16/9;margin:0 auto 24px;overflow:hidden;background:#fff;box-shadow:0 8px 24px rgba(0,0,0,.35)}.el{position:absolute;overflow:hidden;user-select:text;-webkit-user-select:text}.el img{width:100%;height:100%;object-fit:fill;display:block}.el p{margin:0 0 4px;line-height:1.25}.arrow{position:absolute;inset:0;width:100%;height:100%}</style></head><body>")
        fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun cssColor(c: Color): String { val a = (c.alpha * 255).toInt().coerceIn(0, 255); val r = (c.red * 255).toInt().coerceIn(0, 255); val g = (c.green * 255).toInt().coerceIn(0, 255); val b = (c.blue * 255).toInt().coerceIn(0, 255); return "rgba(" + r + "," + g + "," + b + "," + (a / 255f) + ")" }
        ZipFile(file).use { zip ->
            val size = readSlideSize(zip)
            val nums = ArrayList<Int>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) { val nm = entries.nextElement().name; if (nm.startsWith("ppt/slides/slide", true) && nm.endsWith(".xml", true)) { nm.substring(16, nm.length - 4).toIntOrNull()?.let { nums.add(it) } } }
            nums.sort()
            for (n in nums.take(maxSlides.coerceAtLeast(1))) {
                val slide = loadSlide(zip, n, size.first, size.second)
                sb.append("<section class=\"slide\" data-slide=\"" + slide.slideNumber + "\" style=\"background:" + cssColor(slide.backgroundColor) + ";\">")
                slide.backgroundBitmap?.let { bmp -> val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 90, os); val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP); sb.append("<img src=\"data:image/png;base64," + b64 + "\" style=\"position:absolute;inset:0;width:100%;height:100%;object-fit:cover;\" alt=\"\"/>") }
                for (el in slide.elements.sortedBy { it.zOrder }) {
                    val rot = if (el.rotDeg != 0f) "transform:rotate(" + el.rotDeg + "deg);transform-origin:center center;" else ""
                    val bg = el.bgColor?.let { "background:" + cssColor(it) + ";" } ?: ""
                    val brd = el.borderColor?.let { "border:" + el.borderWidthPt + "px solid " + cssColor(it) + ";" } ?: ""
                    val rad = if (el.shapeKind == "oval") "border-radius:50%;" else if (el.shapeKind == "roundRect") "border-radius:10px;" else ""
                    sb.append("<div class=\"el\" style=\"left:" + (el.xFrac * 100f) + "%;top:" + (el.yFrac * 100f) + "%;width:" + (el.wFrac * 100f) + "%;height:" + (el.hFrac * 100f) + "%;" + bg + brd + rad + rot + "\">")
                    if (el.shapeKind == "downArrow" || el.shapeKind == "upArrow" || el.shapeKind == "leftArrow" || el.shapeKind == "rightArrow") {
                        val pts = when (el.shapeKind) { "downArrow" -> "35,0 65,0 65,55 95,55 50,100 5,55 35,55"; "upArrow" -> "50,0 95,45 65,45 65,100 35,100 35,45 5,45"; "leftArrow" -> "0,50 45,5 45,35 100,35 100,65 45,65 45,95"; else -> "0,35 55,35 55,5 100,50 55,95 55,65 0,65" }
                        sb.append("<svg class=\"arrow\" viewBox=\"0 0 100 100\" preserveAspectRatio=\"none\"><polygon points=\"" + pts + "\" fill=\"" + (el.bgColor?.let { cssColor(it) } ?: "#2563eb") + "\"/></svg>")
                    }
                    el.bitmap?.let { bmp -> val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 90, os); val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP); sb.append("<img src=\"data:image/png;base64," + b64 + "\" alt=\"\"/>") }
                    for (para in el.paragraphs) {
                        val al = when (para.align) { "ctr" -> "center"; "r" -> "right"; "just" -> "justify"; else -> "left" }
                        sb.append("<p style=\"text-align:" + al + ";\">")
                        if (para.bullet.isNotEmpty()) sb.append(esc(para.bullet) + " ")
                        for (run in para.runs) {
                            sb.append("<span style=\"font-size:" + run.fontSizePt + "pt;font-weight:" + (if (run.bold) "700" else "400") + ";font-style:" + (if (run.italic) "italic" else "normal") + ";color:" + cssColor(run.color) + ";\">" + esc(run.text) + "</span>")
                        }
                        sb.append("</p>")
                    }
                    sb.append("</div>")
                }
                sb.append("</section>")
            }
        }
        sb.append("</body></html>")
        return sb.toString()
    }
}
