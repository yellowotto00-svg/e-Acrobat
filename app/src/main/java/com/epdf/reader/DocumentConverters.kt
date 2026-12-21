package com.epdf.reader

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object DocumentConverters {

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

    fun pdfToDocx(pdfFile: File, outDocx: File): File {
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
                pageText.lines().forEach { line ->
                    val esc = xmlEscape(line)
                    append("<w:p><w:r><w:t xml:space=\"preserve\">$esc</w:t></w:r></w:p>")
                }
                if (idx < pages.lastIndex) {
                    append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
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

        ZipOutputStream(FileOutputStream(outDocx)).use { zos ->
            zos.putNextEntry(ZipEntry("[Content_Types].xml")); zos.write(contentTypes.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("_rels/.rels")); zos.write(rels.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("word/document.xml")); zos.write(docXml.toByteArray()); zos.closeEntry()
        }
        return outDocx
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

    fun docxToPdf(docxFile: File, outPdf: File): File {
        val plainLines = mutableListOf<String>()
        ZipFile(docxFile).use { zf ->
            val entry = zf.getEntry("word/document.xml")
            if (entry != null) {
                zf.getInputStream(entry).use { stream ->
                    val p = android.util.Xml.newPullParser().apply {
                        setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        setInput(stream, "UTF-8")
                    }
                    val buf = StringBuilder()
                    var inP = false
                    var ev = p.eventType
                    while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                        when (ev) {
                            org.xmlpull.v1.XmlPullParser.START_TAG -> {
                                if (p.name == "p") { inP = true; buf.setLength(0) }
                                else if (p.name == "t" && inP) buf.append(p.nextText())
                            }
                            org.xmlpull.v1.XmlPullParser.END_TAG -> {
                                if (p.name == "p" && inP) {
                                    plainLines.add(buf.toString())
                                    inP = false
                                }
                            }
                        }
                        ev = p.next()
                    }
                }
            }
        }
        return textToPdf(docxFile.nameWithoutExtension, plainLines.ifEmpty { listOf("Boş belge") }, outPdf)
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
                canvas.drawColor(AndroidColor.WHITE)
                slide.bgBitmap?.let { bmp ->
                    canvas.drawBitmap(bmp, null, Rect(0, 0, pageW, pageH), null)
                }
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK; textSize = 13f }
                slide.elements.forEach { el ->
                    val left = (el.xFrac * pageW).toInt()
                    val top = (el.yFrac * pageH).toInt()
                    val right = ((el.xFrac + el.wFrac) * pageW).toInt().coerceAtLeast(left + 10)
                    val bottom = ((el.yFrac + el.hFrac) * pageH).toInt().coerceAtLeast(top + 10)
                    el.bitmap?.let { bmp ->
                        canvas.drawBitmap(bmp, null, Rect(left, top, right, bottom), null)
                    }
                    if (el.textLines.isNotEmpty()) {
                        val txt = el.textLines.joinToString("\n") { it.text }
                        val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, paint, (right - left).coerceAtLeast(40)).build()
                        canvas.save()
                        canvas.translate(left.toFloat(), top.toFloat())
                        layout.draw(canvas)
                        canvas.restore()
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

    fun pdfToImages(context: Context, pdfFile: File): Int {
        var count = 0
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val limit = renderer.pageCount.coerceAtMost(30)
                for (i in 0 until limit) {
                    renderer.openPage(i).use { page ->
                        val bmp = Bitmap.createBitmap(1240, (1240f * page.height / maxOf(1, page.width)).toInt(), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val tmp = File(context.cacheDir, "${pdfFile.nameWithoutExtension}_sayfa_${i + 1}.png")
                        FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                        bmp.recycle()
                        saveFileToDownloads(context, tmp, "image/png")
                        tmp.delete()
                        count++
                    }
                }
            }
        }
        return count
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

    private fun xmlEscape(s: String) = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
