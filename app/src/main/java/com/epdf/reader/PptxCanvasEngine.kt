package com.epdf.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.compose.ui.graphics.Color
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class SlideElement(
    val xFrac: Float,
    val yFrac: Float,
    val wFrac: Float,
    val hFrac: Float,
    val bgColor: Color? = null,
    val borderColor: Color? = null,
    val isRounded: Boolean = false,
    val isDiamond: Boolean = false,
    val textLines: List<SlideTextLine> = emptyList(),
    val bitmap: Bitmap? = null,
    val tableRows: List<List<String>> = emptyList(),
    val zOrder: Int = 0
)

data class SlideTextLine(
    val text: String,
    val fontSizePt: Float,
    val bold: Boolean,
    val italic: Boolean,
    val color: Color,
    val align: String // "l", "ctr", "r"
)

data class PositionedSlide(
    val number: Int,
    val aspectRatio: Float,
    val bgColor: Color,
    val bgBitmap: Bitmap?,
    val elements: List<SlideElement>,
    val skippedMediaCount: Int
)

object PptxCanvasEngine {
    private val imageExts = setOf("png", "jpg", "jpeg", "webp", "bmp")
    private val mediaExts = setOf("mp4", "mov", "avi", "wmv", "mkv", "mp3", "wav", "m4a")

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

    fun loadSlide(zipFile: ZipFile, slideNum: Int, slideW: Long, slideH: Long): PositionedSlide {
        val ratio = (slideW.toFloat() / maxOf(1L, slideH).toFloat()).coerceIn(1.2f, 2.2f)
        val slideEntry = zipFile.getEntry("ppt/slides/slide$slideNum.xml")
            ?: return PositionedSlide(slideNum, ratio, Color.White, null, emptyList(), 0)
        val rels = zipFile.getEntry("ppt/slides/_rels/slide$slideNum.xml.rels")
            ?.let { parseRels(zipFile.getInputStream(it).use { s -> s.readBytes() }) }
            .orEmpty()

        var bgColor = Color.White
        var bgBitmap: Bitmap? = null
        val elements = mutableListOf<SlideElement>()
        var skippedMedia = 0
        var zCounter = 0

        zipFile.getInputStream(slideEntry).use { stream ->
            val p = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(stream, "UTF-8")
            }

            var inBg = false
            var inSp = false
            var inPic = false
            var inGraphicFrame = false
            var inSpPr = false
            var inLn = false
            var inTxBody = false
            var inP = false
            var inR = false
            var inRPr = false
            var inTbl = false
            var inCell = false

            var x = 0L; var y = 0L; var cx = 0L; var cy = 0L
            var fillColor: Color? = null
            var borderColor: Color? = null
            var isRounded = false
            var isDiamond = false
            var picRId: String? = null

            val lines = mutableListOf<SlideTextLine>()
            val curLineText = StringBuilder()
            var curAlign = "l"
            var curSize = 18f
            var curBold = false
            var curItalic = false
            var curColor = Color(0xFF111827)

            var curTable = mutableListOf<List<String>>()
            var curRow = mutableListOf<String>()
            var curCellBuf = StringBuilder()

            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                when (ev) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "bg" -> inBg = true
                        "sp" -> {
                            inSp = true; x = 0; y = 0; cx = 0; cy = 0
                            fillColor = null; borderColor = null; isRounded = false; isDiamond = false
                            lines.clear()
                        }
                        "pic" -> {
                            inPic = true; x = 0; y = 0; cx = 0; cy = 0; picRId = null
                        }
                        "graphicFrame" -> {
                            inGraphicFrame = true; x = 0; y = 0; cx = 0; cy = 0; curTable = mutableListOf()
                        }
                        "spPr" -> if (inSp || inPic) inSpPr = true
                        "ln" -> if (inSpPr) inLn = true
                        "prstGeom" -> if (inSpPr) {
                            val prst = p.getAttributeValue(null, "prst").orEmpty()
                            if (prst.contains("round", true)) isRounded = true
                            if (prst.contains("diamond", true) || prst.contains("Decision", true)) isDiamond = true
                        }
                        "off" -> if (inSpPr || inGraphicFrame) {
                            val vx = p.getAttributeValue(null, "x")?.toLongOrNull()
                            val vy = p.getAttributeValue(null, "y")?.toLongOrNull()
                            if (vx != null && vy != null && cx == 0L) { x = vx; y = vy }
                        }
                        "ext" -> if (inSpPr || inGraphicFrame) {
                            val vcx = p.getAttributeValue(null, "cx")?.toLongOrNull()
                            val vcy = p.getAttributeValue(null, "cy")?.toLongOrNull()
                            if (vcx != null && vcy != null && cx == 0L) { cx = vcx; cy = vcy }
                        }
                        "srgbClr" -> {
                            val hex = p.getAttributeValue(null, "val").orEmpty()
                            parseHexColor(hex)?.let { col ->
                                when {
                                    inBg -> bgColor = col
                                    inRPr -> curColor = col
                                    inLn -> borderColor = col
                                    inSpPr -> fillColor = col
                                }
                            }
                        }
                        "txBody" -> if (inSp) inTxBody = true
                        "tbl" -> if (inGraphicFrame) { inTbl = true; curTable = mutableListOf() }
                        "tr" -> if (inTbl) curRow = mutableListOf()
                        "tc" -> if (inTbl) { inCell = true; curCellBuf = StringBuilder() }
                        "p" -> if (inTxBody || inCell) {
                            inP = true; curLineText.setLength(0)
                            curAlign = "l"; curSize = 16f; curBold = false; curItalic = false; curColor = Color(0xFF111827)
                        }
                        "pPr" -> if (inP) {
                            p.getAttributeValue(null, "algn")?.let { curAlign = it }
                        }
                        "r" -> if (inP) inR = true
                        "rPr" -> if (inR) {
                            inRPr = true
                            p.getAttributeValue(null, "sz")?.toFloatOrNull()?.let { curSize = (it / 100f).coerceIn(8f, 48f) }
                            if (p.getAttributeValue(null, "b") == "1") curBold = true
                            if (p.getAttributeValue(null, "i") == "1") curItalic = true
                        }
                        "t" -> if (inP) {
                            val clean = cleanPptText(p.nextText())
                            if (inCell) curCellBuf.append(clean) else curLineText.append(clean)
                        }
                        "blip" -> {
                            val rId = p.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "embed")
                                ?: p.getAttributeValue(null, "embed")
                            if (inBg && rId != null) {
                                val target = rels[rId]?.replace("../", "ppt/")
                                if (target != null) {
                                    zipFile.getEntry(target)?.let { bgBitmap = decodeScaledBitmap(zipFile, it, 1080) }
                                }
                            } else if (inPic && rId != null) {
                                picRId = rId
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> when (p.name) {
                        "bg" -> inBg = false
                        "ln" -> inLn = false
                        "spPr" -> inSpPr = false
                        "rPr" -> inRPr = false
                        "r" -> inR = false
                        "p" -> if (inP) {
                            val txt = curLineText.toString().trim()
                            if (txt.isNotEmpty() && !inCell) {
                                lines.add(SlideTextLine(txt, curSize, curBold, curItalic, curColor, curAlign))
                            } else if (inCell && curCellBuf.isNotEmpty()) {
                                curCellBuf.append(" ")
                            }
                            inP = false
                        }
                        "tc" -> if (inTbl && inCell) { curRow.add(curCellBuf.toString().trim()); inCell = false }
                        "tr" -> if (inTbl && curRow.isNotEmpty()) curTable.add(curRow.toList())
                        "tbl" -> inTbl = false
                        "txBody" -> inTxBody = false
                        "sp" -> {
                            if (inSp && cx > 0L && cy > 0L && (lines.isNotEmpty() || fillColor != null || borderColor != null)) {
                                elements.add(
                                    SlideElement(
                                        xFrac = (x.toFloat() / slideW).coerceIn(0f, 0.98f),
                                        yFrac = (y.toFloat() / slideH).coerceIn(0f, 0.98f),
                                        wFrac = (cx.toFloat() / slideW).coerceIn(0.03f, 1f),
                                        hFrac = (cy.toFloat() / slideH).coerceIn(0.03f, 1f),
                                        bgColor = fillColor,
                                        borderColor = borderColor,
                                        isRounded = isRounded,
                                        isDiamond = isDiamond,
                                        textLines = lines.toList(),
                                        zOrder = zCounter++
                                    )
                                )
                            }
                            inSp = false
                        }
                        "pic" -> {
                            if (inPic && picRId != null && cx > 0L && cy > 0L) {
                                val target = rels[picRId]?.replace("../", "ppt/")
                                if (target != null) {
                                    val ext = target.substringAfterLast('.', "").lowercase()
                                    if (ext in imageExts) {
                                        val entry = zipFile.getEntry(target)
                                        if (entry != null && entry.size <= 20 * 1024 * 1024) {
                                            decodeScaledBitmap(zipFile, entry, 960)?.let { bmp ->
                                                elements.add(
                                                    SlideElement(
                                                        xFrac = (x.toFloat() / slideW).coerceIn(0f, 0.98f),
                                                        yFrac = (y.toFloat() / slideH).coerceIn(0f, 0.98f),
                                                        wFrac = (cx.toFloat() / slideW).coerceIn(0.03f, 1f),
                                                        hFrac = (cy.toFloat() / slideH).coerceIn(0.03f, 1f),
                                                        bitmap = bmp,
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
                            if (inGraphicFrame && curTable.isNotEmpty() && cx > 0L && cy > 0L) {
                                elements.add(
                                    SlideElement(
                                        xFrac = (x.toFloat() / slideW).coerceIn(0f, 0.95f),
                                        yFrac = (y.toFloat() / slideH).coerceIn(0f, 0.95f),
                                        wFrac = (cx.toFloat() / slideW).coerceIn(0.1f, 1f),
                                        hFrac = (cy.toFloat() / slideH).coerceIn(0.08f, 1f),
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

        return PositionedSlide(slideNum, ratio, bgColor, bgBitmap, elements, skippedMedia)
    }

    private fun cleanPptText(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch.code in 0xF000..0xF8FF -> sb.append("• ")
                ch == '\u000B' -> sb.append('\n')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun parseHexColor(hex: String): Color? {
        if (hex.length != 6) return null
        return runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
    }

    private fun parseRels(bytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val p = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(bytes), "UTF-8")
        }
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.getAttributeValue(null, "Id")
                val t = p.getAttributeValue(null, "Target")
                if (id != null && t != null) map[id] = t
            }
            ev = p.next()
        }
        return map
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
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            zipFile.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull()
    }
}
