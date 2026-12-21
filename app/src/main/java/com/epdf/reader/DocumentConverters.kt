package com.epdf.reader

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.Xml
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class PdfWordBox(
    val text: String,
    val xFrac: Float,
    val yFrac: Float,
    val wFrac: Float,
    val hFrac: Float,
    val lineIndex: Int
)

object DocumentConverters {

    private data class DocxRun(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val fontSizePt: Float? = null,
        val colorInt: Int? = null
    )

    private data class DocxParagraph(
        val style: String?,
        val align: Layout.Alignment,
        val isBullet: Boolean,
        val runs: List<DocxRun>,
        val imageRIds: List<String>
    )

    private sealed class DocxBlock {
        data class Paragraph(val para: DocxParagraph) : DocxBlock()
        data class Table(val rows: List<List<String>>) : DocxBlock()
    }

    fun getConvertedDir(context: Context): File =
        File(context.filesDir, "converted").apply { mkdirs() }

    fun listConvertedFiles(context: Context): List<File> =
        getConvertedDir(context).listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun extractPdfPageWords(pdfFile: File, pageOneBased: Int): List<PdfWordBox> {
        val result = mutableListOf<PdfWordBox>()
        PDDocument.load(pdfFile).use { doc ->
            val targetPage = pageOneBased.coerceIn(1, maxOf(1, doc.numberOfPages))
            val pdPage = doc.getPage(targetPage - 1)
            val box = pdPage.cropBox ?: pdPage.mediaBox
            val pageW = box.width.coerceAtLeast(1f)
            val pageH = box.height.coerceAtLeast(1f)
            var currentLine = 0
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                    if (textPositions.isEmpty()) return
                    var i = 0
                    while (i < textPositions.size) {
                        while (i < textPositions.size && textPositions[i].unicode.isBlank()) i++
                        if (i >= textPositions.size) break
                        val sb = StringBuilder()
                        var minX = Float.MAX_VALUE; var maxX = Float.MIN_VALUE
                        var minY = Float.MAX_VALUE; var maxY = Float.MIN_VALUE
                        while (i < textPositions.size && !textPositions[i].unicode.isBlank()) {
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
                                    wFrac = ((maxX - minX) / pageW).coerceIn(0.01f, 1f),
                                    hFrac = ((maxY - minY) / pageH).coerceIn(0.01f, 0.25f),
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
        }
        return result
    }

    fun extractPdfPageText(pdfFile: File, pageNumber1Based: Int): String {
        return PDDocument.load(pdfFile).use { doc ->
            val safePage = pageNumber1Based.coerceIn(1, maxOf(1, doc.numberOfPages))
            val stripper = PDFTextStripper().apply {
                startPage = safePage
                endPage = safePage
            }
            stripper.getText(doc).trim()
        }
    }

    fun pdfToTextFile(pdfFile: File, outFile: File): File {
        val text = PDDocument.load(pdfFile).use { doc ->
            PDFTextStripper().getText(doc)
        }
        outFile.writeText(text, Charsets.UTF_8)
        return outFile
    }

    fun pdfToDocx(pdfFile: File, outFile: File): File {
        val pages = mutableListOf<String>()
        PDDocument.load(pdfFile).use { doc ->
            val stripper = PDFTextStripper()
            for (i in 1..doc.numberOfPages) {
                stripper.startPage = i
                stripper.endPage = i
                pages.add(stripper.getText(doc))
            }
        }

        val docXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            pages.forEachIndexed { idx, pageText ->
                val cleanedPage = buildString(pageText.length) {
                    for (ch in pageText) {
                        if (!(ch.code < 32 && ch != '\t' && ch != '\n')) {
                            append(ch)
                        }
                    }
                }
                cleanedPage.lines().forEach { line ->
                    val esc = xmlEscape(line)
                    append("""<w:p><w:pPr><w:spacing w:after="140" w:line="276" w:lineRule="auto"/></w:pPr><w:r><w:rPr><w:sz w:val="22"/></w:rPr><w:t xml:space="preserve">$esc</w:t></w:r></w:p>""")
                }
                if (idx < pages.lastIndex) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
            }
            append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134"/></w:sectPr>""")
            append("</w:body></w:document>")
        }

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
            </Types>""".trimIndent()

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>""".trimIndent()

        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            zos.putNextEntry(ZipEntry("[Content_Types].xml")); zos.write(contentTypes.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("_rels/.rels")); zos.write(rels.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("word/document.xml")); zos.write(docXml.toByteArray()); zos.closeEntry()
        }
        return outFile
    }

    fun textToPdf(title: String, lines: List<String>, outPdf: File): File {
        val doc = PdfDocument()
        val pageW = 595
        val pageH = 842
        val margin = 44
        val contentW = pageW - margin * 2
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.BLACK
            textSize = 11.5f
        }
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var y = margin.toFloat()

        for (rawLine in lines) {
            val line = rawLine.ifBlank { " " }
            val layout = StaticLayout.Builder.obtain(line, 0, line.length, paint, contentW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.15f)
                .build()
            if (y + layout.height > pageH - margin) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                y = margin.toFloat()
            }
            page.canvas.save()
            page.canvas.translate(margin.toFloat(), y)
            layout.draw(page.canvas)
            page.canvas.restore()
            y += layout.height + 4f
        }

        doc.finishPage(page)
        FileOutputStream(outPdf).use { doc.writeTo(it) }
        doc.close()
        return outPdf
    }

    fun docxToPdf(docxFile: File, outFile: File): File {
        val imageRels = mutableMapOf<String, String>()
        val blocks = mutableListOf<DocxBlock>()

        ZipFile(docxFile).use { zf ->
            val relsEntry = zf.getEntry("word/_rels/document.xml.rels")
            if (relsEntry != null) {
                zf.getInputStream(relsEntry).use { stream ->
                    val parser = Xml.newPullParser().apply {
                        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                        setInput(stream, "UTF-8")
                    }
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && parser.name.substringAfter(':') == "Relationship") {
                            val rId = attrValue(parser, "Id")
                            val target = attrValue(parser, "Target")
                            val type = attrValue(parser, "Type").orEmpty()
                            if (!rId.isNullOrBlank() && !target.isNullOrBlank() &&
                                (type.contains("image", ignoreCase = true) || target.contains("media/", ignoreCase = true))
                            ) {
                                val normalized = target.trimStart('/').let {
                                    if (it.startsWith("word/")) it else "word/$it"
                                }
                                imageRels[rId] = normalized
                            }
                        }
                        event = parser.next()
                    }
                }
            }

            val docEntry = zf.getEntry("word/document.xml")
            if (docEntry != null) {
                zf.getInputStream(docEntry).use { stream ->
                    val parser = Xml.newPullParser().apply {
                        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        setInput(stream, "UTF-8")
                    }
                    val skipTags = setOf("instrText", "delText", "fldData", "fallback")
                    var skipDepth = 0

                    var inTable = false
                    val tableRows = mutableListOf<List<String>>()
                    var currentRow = mutableListOf<String>()
                    var inCell = false
                    val cellBuf = StringBuilder()

                    var inP = false
                    var inPPr = false
                    var inR = false
                    var inRPr = false

                    var pStyle: String? = null
                    var pAlign = Layout.Alignment.ALIGN_NORMAL
                    var pIsBullet = false
                    val pRuns = mutableListOf<DocxRun>()
                    val pImageRIds = mutableListOf<String>()

                    var runBold = false
                    var runItalic = false
                    var runSizePt: Float? = null
                    var runColor: Int? = null

                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        val tag = parser.name?.substringAfter(':').orEmpty()
                        when (event) {
                            XmlPullParser.START_TAG -> {
                                if (skipDepth > 0 || tag in skipTags) {
                                    skipDepth++
                                    event = parser.next()
                                    continue
                                }
                                when (tag) {
                                    "tbl" -> {
                                        inTable = true
                                        tableRows.clear()
                                    }
                                    "tr" -> if (inTable) currentRow = mutableListOf()
                                    "tc" -> if (inTable) {
                                        inCell = true
                                        cellBuf.setLength(0)
                                    }
                                    "p" -> {
                                        if (inCell) {
                                            if (cellBuf.isNotEmpty()) cellBuf.append('\n')
                                        } else {
                                            inP = true
                                            pStyle = null
                                            pAlign = Layout.Alignment.ALIGN_NORMAL
                                            pIsBullet = false
                                            pRuns.clear()
                                            pImageRIds.clear()
                                        }
                                    }
                                    "pPr" -> if (inP) inPPr = true
                                    "pStyle" -> if (inPPr) pStyle = attrValue(parser, "val")
                                    "jc" -> if (inPPr) {
                                        pAlign = when (attrValue(parser, "val")?.lowercase()) {
                                            "center" -> Layout.Alignment.ALIGN_CENTER
                                            "right", "end" -> Layout.Alignment.ALIGN_OPPOSITE
                                            else -> Layout.Alignment.ALIGN_NORMAL
                                        }
                                    }
                                    "numPr" -> if (inPPr) pIsBullet = true
                                    "r" -> if (inP) {
                                        inR = true
                                        runBold = false
                                        runItalic = false
                                        runSizePt = null
                                        runColor = null
                                    }
                                    "rPr" -> if (inR) inRPr = true
                                    "b" -> if (inRPr) {
                                        val v = attrValue(parser, "val")?.lowercase()
                                        runBold = v != "0" && v != "false"
                                    }
                                    "i" -> if (inRPr) {
                                        val v = attrValue(parser, "val")?.lowercase()
                                        runItalic = v != "0" && v != "false"
                                    }
                                    "sz" -> if (inRPr) {
                                        val halfPt = attrValue(parser, "val")?.toFloatOrNull()
                                        if (halfPt != null && halfPt > 0f) {
                                            runSizePt = halfPt / 2f
                                        }
                                    }
                                    "color" -> if (inRPr) {
                                        val hex = attrValue(parser, "val")?.trim()
                                        if (!hex.isNullOrBlank() && hex.length == 6 && !hex.equals("auto", ignoreCase = true)) {
                                            runColor = runCatching { AndroidColor.parseColor("#$hex") }.getOrNull()
                                        }
                                    }
                                    "t" -> {
                                        val text = runCatching { parser.nextText() }.getOrDefault("")
                                        if (inCell) {
                                            cellBuf.append(text)
                                        } else if (inP && text.isNotEmpty()) {
                                            pRuns.add(DocxRun(text, runBold, runItalic, runSizePt, runColor))
                                        }
                                    }
                                    "tab" -> {
                                        if (inCell) {
                                            cellBuf.append("    ")
                                        } else if (inP) {
                                            pRuns.add(DocxRun("    ", runBold, runItalic, runSizePt, runColor))
                                        }
                                    }
                                    "br" -> {
                                        if (inCell) {
                                            cellBuf.append("\n")
                                        } else if (inP) {
                                            pRuns.add(DocxRun("\n", runBold, runItalic, runSizePt, runColor))
                                        }
                                    }
                                    "blip" -> if (inP) {
                                        val embed = attrValue(parser, "embed")
                                        if (!embed.isNullOrBlank()) pImageRIds.add(embed)
                                    }
                                }
                            }
                            XmlPullParser.END_TAG -> {
                                if (skipDepth > 0) {
                                    skipDepth--
                                    event = parser.next()
                                    continue
                                }
                                when (tag) {
                                    "rPr" -> inRPr = false
                                    "r" -> inR = false
                                    "pPr" -> inPPr = false
                                    "p" -> if (!inCell && inP) {
                                        blocks.add(
                                            DocxBlock.Paragraph(
                                                DocxParagraph(
                                                    style = pStyle,
                                                    align = pAlign,
                                                    isBullet = pIsBullet,
                                                    runs = pRuns.toList(),
                                                    imageRIds = pImageRIds.toList()
                                                )
                                            )
                                        )
                                        inP = false
                                    }
                                    "tc" -> if (inCell) {
                                        currentRow.add(cellBuf.toString().trim())
                                        inCell = false
                                    }
                                    "tr" -> if (inTable) {
                                        if (currentRow.isNotEmpty()) tableRows.add(currentRow.toList())
                                    }
                                    "tbl" -> if (inTable) {
                                        if (tableRows.isNotEmpty()) blocks.add(DocxBlock.Table(tableRows.toList()))
                                        inTable = false
                                    }
                                }
                            }
                        }
                        event = parser.next()
                    }
                }
            }

            val pdfDoc = PdfDocument()
            val pageW = 1190
            val pageH = 1684
            val margin = 88f
            val contentW = (pageW - margin * 2).toInt()
            val footerY = pageH - 42f
            val bottomLimit = pageH - margin - 36f

            val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.BLACK
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#64748B")
                textSize = 18f
                textAlign = Paint.Align.CENTER
            }
            val tableBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#94A3B8")
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            val tableHeaderFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#EEF2F6")
                style = Paint.Style.FILL
            }
            val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#111827")
                textSize = 18f
            }

            var pageNum = 1
            var page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            var canvas = page.canvas
            canvas.drawColor(AndroidColor.WHITE)
            var y = margin

            fun finishAndNextPage() {
                canvas.drawText(pageNum.toString(), pageW / 2f, footerY, footerPaint)
                pdfDoc.finishPage(page)
                pageNum++
                page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                canvas = page.canvas
                canvas.drawColor(AndroidColor.WHITE)
                y = margin
            }

            if (blocks.isEmpty()) {
                val layout = StaticLayout.Builder.obtain("Boş belge", 0, "Boş belge".length, basePaint, contentW).build()
                canvas.save()
                canvas.translate(margin, y)
                layout.draw(canvas)
                canvas.restore()
            } else {
                for (block in blocks) {
                    when (block) {
                        is DocxBlock.Paragraph -> {
                            val p = block.para
                            val styleLower = p.style?.lowercase().orEmpty()
                            val headingSizePx = when {
                                styleLower.contains("title") -> 48f
                                styleLower.contains("heading1") -> 38f
                                styleLower.contains("heading2") -> 30f
                                styleLower.contains("heading3") -> 25f
                                else -> 22f
                            }
                            val isHeading = styleLower.contains("title") || styleLower.contains("heading")
                            val ssb = SpannableStringBuilder()

                            if (p.isBullet) {
                                val start = ssb.length
                                ssb.append("• ")
                                ssb.setSpan(StyleSpan(Typeface.BOLD), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                            for (run in p.runs) {
                                val start = ssb.length
                                ssb.append(run.text)
                                val end = ssb.length
                                if (end > start) {
                                    val styleFlag = when {
                                        (run.bold || isHeading) && run.italic -> Typeface.BOLD_ITALIC
                                        run.bold || isHeading -> Typeface.BOLD
                                        run.italic -> Typeface.ITALIC
                                        else -> Typeface.NORMAL
                                    }
                                    if (styleFlag != Typeface.NORMAL) {
                                        ssb.setSpan(StyleSpan(styleFlag), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    }
                                    val sizePx = (run.fontSizePt?.times(2f) ?: headingSizePx).coerceIn(14f, 84f)
                                    ssb.setSpan(AbsoluteSizeSpan(sizePx.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    val color = run.colorInt ?: if (isHeading) AndroidColor.parseColor("#0F172A") else AndroidColor.parseColor("#111827")
                                    ssb.setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                            }

                            if (ssb.isNotEmpty() && ssb.toString().isNotBlank()) {
                                val layout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, basePaint, contentW)
                                    .setAlignment(p.align)
                                    .setLineSpacing(4f, 1.18f)
                                    .build()
                                if (y + layout.height > bottomLimit && y > margin) {
                                    finishAndNextPage()
                                }
                                if (isHeading && y > margin) y += 10f
                                canvas.save()
                                canvas.translate(margin, y)
                                layout.draw(canvas)
                                canvas.restore()
                                y += layout.height + if (isHeading) 16f else 12f
                            } else if (p.imageRIds.isEmpty()) {
                                y += 14f
                            }

                            for (rId in p.imageRIds) {
                                val mediaPath = imageRels[rId] ?: continue
                                val mediaEntry = zf.getEntry(mediaPath) ?: continue
                                val bmp = zf.getInputStream(mediaEntry).use { BitmapFactory.decodeStream(it) } ?: continue
                                val maxImgH = (bottomLimit - margin).coerceAtLeast(100f)
                                val scale = minOf(contentW.toFloat() / bmp.width.coerceAtLeast(1), maxImgH / bmp.height.coerceAtLeast(1), 1.5f)
                                val drawW = (bmp.width * scale).toInt().coerceAtLeast(1)
                                val drawH = (bmp.height * scale).toInt().coerceAtLeast(1)
                                if (y + drawH > bottomLimit && y > margin) {
                                    finishAndNextPage()
                                }
                                val left = when (p.align) {
                                    Layout.Alignment.ALIGN_CENTER -> (margin + (contentW - drawW) / 2f).toInt()
                                    Layout.Alignment.ALIGN_OPPOSITE -> (margin + contentW - drawW).toInt()
                                    else -> margin.toInt()
                                }
                                val top = y.toInt()
                                canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                                bmp.recycle()
                                y += drawH + 16f
                            }
                        }
                        is DocxBlock.Table -> {
                            val colCount = block.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                            val colW = contentW.toFloat() / colCount
                            val padH = 10f
                            val padV = 8f
                            y += 8f
                            block.rows.forEachIndexed { rIdx, row ->
                                val cellLayouts = (0 until colCount).map { cIdx ->
                                    val txt = row.getOrNull(cIdx).orEmpty()
                                    cellPaint.typeface = if (rIdx == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                                    val boxW = (colW - padH * 2).toInt().coerceAtLeast(24)
                                    StaticLayout.Builder.obtain(txt, 0, txt.length, cellPaint, boxW)
                                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                                        .build()
                                }
                                val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 20) + padV * 2
                                if (y + rowH > bottomLimit && y > margin) {
                                    finishAndNextPage()
                                }
                                for (cIdx in 0 until colCount) {
                                    val left = margin + cIdx * colW
                                    val right = left + colW
                                    if (rIdx == 0) {
                                        canvas.drawRect(left, y, right, y + rowH, tableHeaderFillPaint)
                                    }
                                    canvas.drawRect(left, y, right, y + rowH, tableBorderPaint)
                                    canvas.save()
                                    canvas.translate(left + padH, y + padV)
                                    cellLayouts[cIdx].draw(canvas)
                                    canvas.restore()
                                }
                                y += rowH
                            }
                            y += 18f
                        }
                    }
                }
            }

            canvas.drawText(pageNum.toString(), pageW / 2f, footerY, footerPaint)
            pdfDoc.finishPage(page)
            FileOutputStream(outFile).use { pdfDoc.writeTo(it) }
            pdfDoc.close()
        }
        return outFile
    }

    fun excelToPdf(excelFile: File, displayName: String, outFile: File): File {
        val workbook = ExcelEngine.parse(excelFile, displayName)
        val pdfDoc = PdfDocument()
        val pageW = 1684
        val pageH = 1190
        val margin = 56f
        val contentW = pageW - margin * 2
        val bottomLimit = pageH - margin - 34f
        val footerY = pageH - 28f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#0F172A")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#1E3A5F")
            style = Paint.Style.FILL
        }
        val zebraBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#F8FAFC")
            style = Paint.Style.FILL
        }
        val customBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#1E293B")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#64748B")
            textSize = 14f
            textAlign = Paint.Align.CENTER
        }

        var pageNum = 0

        if (workbook.sheets.isEmpty()) {
            pageNum++
            val page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            page.canvas.drawColor(AndroidColor.WHITE)
            page.canvas.drawText("Boş Excel dosyası", margin, margin + 30f, titlePaint)
            page.canvas.drawText(pageNum.toString(), pageW / 2f, footerY, footerPaint)
            pdfDoc.finishPage(page)
        } else {
            for (sheet in workbook.sheets) {
                val colCount = sheet.colCount.coerceAtLeast(1)
                val rawWeights = if (sheet.colWidthsDp.size == colCount) {
                    sheet.colWidthsDp.map { it.coerceAtLeast(48).toFloat() }
                } else {
                    List(colCount) { 100f }
                }
                val totalWeight = rawWeights.sum().coerceAtLeast(1f)
                val colWidths = rawWeights.map { contentW * (it / totalWeight) }

                val hasHeaderRow = sheet.rows.isNotEmpty()
                val headerLabels = if (hasHeaderRow) {
                    (0 until colCount).map { c ->
                        sheet.rows.first().getOrNull(c)?.text?.ifBlank { ExcelEngine.indexToColLetters(c) }
                            ?: ExcelEngine.indexToColLetters(c)
                    }
                } else {
                    (0 until colCount).map { ExcelEngine.indexToColLetters(it) }
                }
                val dataRows = if (hasHeaderRow) sheet.rows.drop(1) else emptyList()

                var page: PdfDocument.Page? = null
                var canvas: android.graphics.Canvas? = null
                var y = margin

                fun startSheetPage() {
                    if (page != null) {
                        canvas?.drawText(pageNum.toString(), pageW / 2f, footerY, footerPaint)
                        pdfDoc.finishPage(page)
                    }
                    pageNum++
                    page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    canvas = page!!.canvas
                    canvas!!.drawColor(AndroidColor.WHITE)
                    y = margin
                    canvas!!.drawText(sheet.name, margin, y + 24f, titlePaint)
                    y += 42f

                    val headerLayouts = (0 until colCount).map { c ->
                        val label = headerLabels[c]
                        val boxW = (colWidths[c] - 12f).toInt().coerceAtLeast(16)
                        StaticLayout.Builder.obtain(label, 0, label.length, headerTextPaint, boxW).build()
                    }
                    val headerH = (headerLayouts.maxOfOrNull { it.height } ?: 18) + 16f
                    var x = margin
                    for (c in 0 until colCount) {
                        val cw = colWidths[c]
                        canvas!!.drawRect(x, y, x + cw, y + headerH, headerBgPaint)
                        canvas!!.drawRect(x, y, x + cw, y + headerH, borderPaint)
                        canvas!!.save()
                        canvas!!.translate(x + 6f, y + 8f)
                        headerLayouts[c].draw(canvas)
                        canvas!!.restore()
                        x += cw
                    }
                    y += headerH
                }

                startSheetPage()

                dataRows.forEachIndexed { rIdx, row ->
                    val layouts = (0 until colCount).map { c ->
                        val cell = row.getOrNull(c)
                        val txt = cell?.text.orEmpty()
                        cellTextPaint.typeface = if (cell?.isBold == true) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        val boxW = (colWidths[c] - 12f).toInt().coerceAtLeast(16)
                        StaticLayout.Builder.obtain(txt, 0, txt.length, cellTextPaint, boxW)
                            .setAlignment(if (cell?.isNumeric == true) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
                            .build()
                    }
                    val rowH = ((layouts.maxOfOrNull { it.height } ?: 16) + 12f).coerceAtLeast(28f)
                    if (y + rowH > bottomLimit) {
                        startSheetPage()
                    }
                    var x = margin
                    for (c in 0 until colCount) {
                        val cw = colWidths[c]
                        val cell = row.getOrNull(c)
                        val bg = cell?.bgColor
                        if (bg != null) {
                            customBgPaint.color = AndroidColor.argb(
                                (bg.alpha * 255).toInt(),
                                (bg.red * 255).toInt(),
                                (bg.green * 255).toInt(),
                                (bg.blue * 255).toInt()
                            )
                            canvas!!.drawRect(x, y, x + cw, y + rowH, customBgPaint)
                        } else if (rIdx % 2 == 1) {
                            canvas!!.drawRect(x, y, x + cw, y + rowH, zebraBgPaint)
                        }
                        canvas!!.drawRect(x, y, x + cw, y + rowH, borderPaint)
                        canvas!!.save()
                        canvas!!.translate(x + 6f, y + 6f)
                        layouts[c].draw(canvas)
                        canvas!!.restore()
                        x += cw
                    }
                    y += rowH
                }

                if (page != null) {
                    canvas?.drawText(pageNum.toString(), pageW / 2f, footerY, footerPaint)
                    pdfDoc.finishPage(page)
                }
            }
        }

        FileOutputStream(outFile).use { pdfDoc.writeTo(it) }
        pdfDoc.close()
        return outFile
    }

    fun pptxToPdf(pptxFile: File, outPdf: File): File {
        val doc = PdfDocument()
        val pageW = 842
        val pageH = 474
        ZipFile(pptxFile).use { zf ->
            val (sw, sh) = PptxCanvasEngine.readSlideSize(zf)
            val rx = Regex("ppt/slides/slide(\\d+)\\.xml", RegexOption.IGNORE_CASE)
            val nums = mutableListOf<Int>()
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                rx.matchEntire(entries.nextElement().name)?.let { nums.add(it.groupValues[1].toInt()) }
            }
            val sorted = nums.sorted().take(150)
            sorted.forEachIndexed { idx, sNum ->
                val slide = PptxCanvasEngine.loadSlide(zf, sNum, sw, sh)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
                val canvas = page.canvas
                canvas.drawColor(android.graphics.Color.argb((slide.backgroundColor.alpha * 255).toInt(), (slide.backgroundColor.red * 255).toInt(), (slide.backgroundColor.green * 255).toInt(), (slide.backgroundColor.blue * 255).toInt()))
                slide.backgroundBitmap?.let { bmp ->
                    canvas.drawBitmap(bmp, null, Rect(0, 0, pageW, pageH), null)
                }
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
                slide.elements.forEach { el ->
                    val left = (el.xFrac * pageW).toInt()
                    val top = (el.yFrac * pageH).toInt()
                    val right = ((el.xFrac + el.wFrac) * pageW).toInt().coerceAtLeast(left + 10)
                    val bottom = ((el.yFrac + el.hFrac) * pageH).toInt().coerceAtLeast(top + 10)
                    el.bitmap?.let { bmp ->
                        canvas.drawBitmap(bmp, null, Rect(left, top, right, bottom), null)
                    }
                    if (el.paragraphs.isNotEmpty()) {
                        var cursorY = top.toFloat()
                        val boxW = (right - left).coerceAtLeast(40)
                        for (para in el.paragraphs) {
                            val firstRun = para.runs.firstOrNull() ?: continue
                            val lineStr = para.bullet + para.runs.joinToString("") { it.text }
                            if (lineStr.isBlank()) {
                                cursorY += 10f
                                continue
                            }
                            paint.color = android.graphics.Color.argb((firstRun.color.alpha * 255).toInt(), (firstRun.color.red * 255).toInt(), (firstRun.color.green * 255).toInt(), (firstRun.color.blue * 255).toInt())
                            paint.textSize = (firstRun.fontSizePt * (pageW / slide.slideWidthPt)).coerceIn(10f, 64f)
                            paint.isFakeBoldText = firstRun.bold
                            val layout = StaticLayout.Builder.obtain(lineStr, 0, lineStr.length, paint, boxW).build()
                            canvas.save()
                            canvas.translate(left.toFloat(), cursorY)
                            layout.draw(canvas)
                            canvas.restore()
                            cursorY += layout.height + 2f
                        }
                    }
                }
                doc.finishPage(page)
            }
        }
        FileOutputStream(outPdf).use { doc.writeTo(it) }
        doc.close()
        return outPdf
    }

    fun imagesToPdf(context: Context, imageUris: List<Uri>, outPdf: File): File {
        val doc = PdfDocument()
        val pageW = 595
        val pageH = 842
        imageUris.forEachIndexed { idx, uri ->
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return@forEachIndexed
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
            val canvas = page.canvas
            canvas.drawColor(AndroidColor.WHITE)
            val margin = 24f
            val availW = pageW - margin * 2
            val availH = pageH - margin * 2
            val scale = minOf(availW / bmp.width, availH / bmp.height)
            val drawW = (bmp.width * scale).toInt()
            val drawH = (bmp.height * scale).toInt()
            val left = ((pageW - drawW) / 2)
            val top = ((pageH - drawH) / 2)
            canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
            bmp.recycle()
            doc.finishPage(page)
        }
        FileOutputStream(outPdf).use { doc.writeTo(it) }
        doc.close()
        return outPdf
    }

    fun pdfToImages(context: Context, pdfFile: File): List<File> {
        val savedFiles = mutableListOf<File>()
        val outDir = getConvertedDir(context)
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val limit = renderer.pageCount.coerceAtMost(30)
                for (i in 0 until limit) {
                    renderer.openPage(i).use { page ->
                        val targetW = 1440
                        val targetH = (targetW.toFloat() * page.height / maxOf(1, page.width)).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val localPng = File(outDir, "${pdfFile.nameWithoutExtension}_sayfa_${i + 1}.png")
                        FileOutputStream(localPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                        bmp.recycle()
                        saveFileToDownloads(context, localPng, "image/png")
                        savedFiles.add(localPng)
                    }
                }
            }
        }
        return savedFiles
    }

    fun mergePdfs(pdfFiles: List<File>, outPdf: File): File {
        val merger = PDFMergerUtility()
        pdfFiles.forEach { merger.addSource(it) }
        merger.destinationFileName = outPdf.absolutePath
        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
        return outPdf
    }

    fun splitPdf(pdfFile: File, startPage1: Int, endPage1: Int, outPdf: File): File {
        PDDocument.load(pdfFile).use { src ->
            val maxP = src.numberOfPages
            val s = startPage1.coerceIn(1, maxP)
            val e = endPage1.coerceIn(s, maxP)
            PDDocument().use { dst ->
                for (i in (s - 1)..(e - 1)) {
                    dst.addPage(src.getPage(i))
                }
                dst.save(outPdf)
            }
        }
        return outPdf
    }

    fun saveFileToDownloads(context: Context, file: File, mimeType: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ePDF")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                context.contentResolver.openOutputStream(uri)?.use { outs ->
                    FileInputStream(file).use { ins -> ins.copyTo(outs, 16384) }
                }
                true
            } else {
                val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val target = File(dl, file.name)
                file.copyTo(target, overwrite = true)
                true
            }
        }.getOrDefault(false)
    }

    private fun attrValue(parser: XmlPullParser, localName: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i).substringAfter(':') == localName) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun xmlEscape(s: String) = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
