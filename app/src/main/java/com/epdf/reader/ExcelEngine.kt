package com.epdf.reader

import android.util.Xml
import androidx.compose.ui.graphics.Color
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile

data class ExcelCell(
    val text: String,
    val isNumeric: Boolean = false,
    val isBold: Boolean = false,
    val bgColor: Color? = null
)

data class ExcelSheetData(
    val name: String,
    val colCount: Int,
    val rows: List<List<ExcelCell>>,
    val colWidthsDp: List<Int>
)

data class ExcelWorkbookData(
    val fileName: String,
    val sheets: List<ExcelSheetData>
)

object ExcelEngine {
    private val dateFmtIds = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47)
    private val numFormat = DecimalFormat("#,##0.####")

    fun colLettersToIndex(letters: String): Int {
        var idx = 0
        for (ch in letters) {
            if (ch in 'A'..'Z') idx = idx * 26 + (ch - 'A' + 1)
            else if (ch in 'a'..'z') idx = idx * 26 + (ch - 'a' + 1)
        }
        return (idx - 1).coerceAtLeast(0)
    }

    fun indexToColLetters(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    fun parse(file: File, displayName: String): ExcelWorkbookData {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext == "csv" || ext == "tsv" || ext == "txt") {
            return parseCsv(file, displayName)
        }
        return runCatching { parseXlsx(file, displayName) }.getOrElse {
            parseCsv(file, displayName)
        }
    }

    private fun parseCsv(file: File, displayName: String): ExcelWorkbookData {
        val rawLines = file.readLines(Charsets.UTF_8).take(1500)
        if (rawLines.isEmpty()) return ExcelWorkbookData(displayName, emptyList())
        val sample = rawLines.first()
        val delim = when {
            sample.count { it == ';' } >= sample.count { it == ',' } && sample.contains(';') -> ';'
            sample.contains('\t') -> '\t'
            else -> ','
        }
        val parsed = rawLines.mapIndexed { rIdx, line ->
            splitCsvLine(line, delim).map { cell ->
                val trimmed = cell.trim()
                val num = trimmed.replace(",", ".").toDoubleOrNull() != null
                ExcelCell(trimmed, isNumeric = num, isBold = rIdx == 0)
            }
        }
        val maxCols = parsed.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val padded = parsed.map { row ->
            if (row.size < maxCols) row + List(maxCols - row.size) { ExcelCell("") } else row
        }
        val widths = computeColumnWidths(padded, maxCols)
        return ExcelWorkbookData(displayName, listOf(ExcelSheetData("Sayfa 1", maxCols, padded, widths)))
    }

    private fun splitCsvLine(line: String, delim: Char): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delim && !inQuotes -> { out.add(cur.toString()); cur.setLength(0) }
                else -> cur.append(ch)
            }
        }
        out.add(cur.toString())
        return out
    }

    private fun parseXlsx(file: File, displayName: String): ExcelWorkbookData {
        ZipFile(file).use { zip ->
            val sharedStrings = readSharedStrings(zip)
            val styles = readStyles(zip)
            val sheetDefs = readSheetDefinitions(zip)
            val sheets = mutableListOf<ExcelSheetData>()

            for ((sheetName, sheetPath) in sheetDefs) {
                val entry = zip.getEntry(sheetPath) ?: continue
                val rowMap = LinkedHashMap<Int, MutableMap<Int, ExcelCell>>()
                var maxCol = 0
                var maxRow = 0

                zip.getInputStream(entry).use { stream ->
                    val p = Xml.newPullParser().apply {
                        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        setInput(stream, "UTF-8")
                    }
                    var ev = p.eventType
                    var curRowIdx = -1
                    var curColIdx = 0
                    var curType = ""
                    var curStyleIdx = 0
                    var inV = false
                    var inIs = false
                    var inT = false
                    val valBuf = StringBuilder()

                    while (ev != XmlPullParser.END_DOCUMENT) {
                        when (ev) {
                            XmlPullParser.START_TAG -> when (p.name) {
                                "row" -> {
                                    val rAttr = p.getAttributeValue(null, "r")?.toIntOrNull()
                                    curRowIdx = if (rAttr != null) rAttr - 1 else curRowIdx + 1
                                    curColIdx = 0
                                }
                                "c" -> {
                                    val ref = p.getAttributeValue(null, "r")
                                    if (!ref.isNullOrBlank()) {
                                        val colPart = ref.takeWhile { it.isLetter() }
                                        if (colPart.isNotEmpty()) curColIdx = colLettersToIndex(colPart)
                                    }
                                    curType = p.getAttributeValue(null, "t") ?: ""
                                    curStyleIdx = p.getAttributeValue(null, "s")?.toIntOrNull() ?: 0
                                    valBuf.setLength(0)
                                }
                                "v" -> inV = true
                                "is" -> inIs = true
                                "t" -> if (inIs) inT = true
                            }
                            XmlPullParser.TEXT -> {
                                if (inV || (inIs && inT)) valBuf.append(p.text ?: "")
                            }
                            XmlPullParser.END_TAG -> when (p.name) {
                                "v" -> inV = false
                                "t" -> inT = false
                                "is" -> inIs = false
                                "c" -> {
                                    if (curRowIdx in 0..1999 && curColIdx in 0..99) {
                                        val raw = valBuf.toString()
                                        val styleInfo = styles.getOrNull(curStyleIdx)
                                        var isNum = false
                                        val displayText = when (curType) {
                                            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                            "inlineStr", "str" -> raw
                                            "b" -> if (raw == "1") "DOĞRU" else "YANLIŞ"
                                            "e" -> raw
                                            else -> {
                                                val d = raw.toDoubleOrNull()
                                                if (d != null) {
                                                    if (styleInfo?.isDate == true && d > 1.0 && d < 100000.0) {
                                                        formatExcelDate(d)
                                                    } else {
                                                        isNum = true
                                                        formatNumber(d)
                                                    }
                                                } else raw
                                            }
                                        }
                                        if (displayText.isNotEmpty() || styleInfo?.bgColor != null) {
                                            val rMap = rowMap.getOrPut(curRowIdx) { HashMap() }
                                            rMap[curColIdx] = ExcelCell(
                                                text = displayText,
                                                isNumeric = isNum,
                                                isBold = (styleInfo?.isBold == true) || curRowIdx == 0,
                                                bgColor = styleInfo?.bgColor
                                            )
                                            if (curColIdx > maxCol) maxCol = curColIdx
                                            if (curRowIdx > maxRow) maxRow = curRowIdx
                                        }
                                    }
                                    curColIdx++
                                }
                            }
                        }
                        ev = p.next()
                    }
                }

                val colCount = (maxCol + 1).coerceIn(1, 100)
                val rowCount = (maxRow + 1).coerceIn(0, 2000)
                val denseRows = ArrayList<List<ExcelCell>>(rowCount)
                for (r in 0 until rowCount) {
                    val map = rowMap[r]
                    val rowList = ArrayList<ExcelCell>(colCount)
                    for (c in 0 until colCount) {
                        rowList.add(map?.get(c) ?: ExcelCell(""))
                    }
                    denseRows.add(rowList)
                }
                val widths = computeColumnWidths(denseRows, colCount)
                sheets.add(ExcelSheetData(sheetName, colCount, denseRows, widths))
            }
            return ExcelWorkbookData(displayName, sheets)
        }
    }

    private fun readSheetDefinitions(zip: ZipFile): List<Pair<String, String>> {
        val rels = mutableMapOf<String, String>()
        zip.getEntry("xl/_rels/workbook.xml.rels")?.let { entry ->
            runCatching {
                zip.getInputStream(entry).use { stream ->
                    val p = Xml.newPullParser().apply {
                        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        setInput(stream, "UTF-8")
                    }
                    var ev = p.eventType
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG && p.name == "Relationship") {
                            val id = p.getAttributeValue(null, "Id")
                            val target = p.getAttributeValue(null, "Target")
                            if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                                val normalized = if (target.startsWith("/")) target.drop(1)
                                else if (target.startsWith("xl/")) target
                                else "xl/$target"
                                rels[id] = normalized
                            }
                        }
                        ev = p.next()
                    }
                }
            }
        }

        val defs = mutableListOf<Pair<String, String>>()
        zip.getEntry("xl/workbook.xml")?.let { entry ->
            runCatching {
                zip.getInputStream(entry).use { stream ->
                    val p = Xml.newPullParser().apply {
                        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        setInput(stream, "UTF-8")
                    }
                    var ev = p.eventType
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG && p.name == "sheet") {
                            val name = p.getAttributeValue(null, "name") ?: "Sayfa ${defs.size + 1}"
                            val rId = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "id" }?.let { p.getAttributeValue(it) }
                            val path = rId?.let { rels[it] } ?: "xl/worksheets/sheet${defs.size + 1}.xml"
                            defs.add(name to path)
                        }
                        ev = p.next()
                    }
                }
            }
        }

        if (defs.isEmpty()) {
            zip.entries().asSequence()
                .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                .sortedBy { it.name }
                .forEachIndexed { idx, e -> defs.add("Sayfa ${idx + 1}" to e.name) }
        }
        return defs
    }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        val list = mutableListOf<String>()
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return list
        runCatching {
            zip.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                var inSi = false
                var inT = false
                val sb = StringBuilder()
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "si" -> { inSi = true; sb.setLength(0) }
                            "t" -> if (inSi) inT = true
                        }
                        XmlPullParser.TEXT -> if (inSi && inT) sb.append(p.text ?: "")
                        XmlPullParser.END_TAG -> when (p.name) {
                            "t" -> inT = false
                            "si" -> { list.add(sb.toString()); inSi = false }
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return list
    }

    private data class CellStyleInfo(val isDate: Boolean, val isBold: Boolean, val bgColor: Color?)

    private fun readStyles(zip: ZipFile): List<CellStyleInfo> {
        val result = mutableListOf<CellStyleInfo>()
        val entry = zip.getEntry("xl/styles.xml") ?: return result
        val customDateIds = mutableSetOf<Int>()
        val fontBoldList = mutableListOf<Boolean>()
        val fillColorList = mutableListOf<Color?>()

        runCatching {
            zip.getInputStream(entry).use { stream ->
                val p = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var ev = p.eventType
                var section = ""
                var curBold = false
                var curFillColor: Color? = null

                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "numFmts", "fonts", "fills", "cellXfs" -> section = p.name
                            "numFmt" -> if (section == "numFmts") {
                                val id = p.getAttributeValue(null, "numFmtId")?.toIntOrNull()
                                val code = p.getAttributeValue(null, "formatCode")?.lowercase() ?: ""
                                if (id != null && (code.contains("yy") || code.contains("dd") || code.contains("mm"))) {
                                    customDateIds.add(id)
                                }
                            }
                            "font" -> if (section == "fonts") curBold = false
                            "b" -> if (section == "fonts") curBold = p.getAttributeValue(null, "val") != "0"
                            "fill" -> if (section == "fills") curFillColor = null
                            "fgColor" -> if (section == "fills") {
                                val rgb = p.getAttributeValue(null, "rgb")
                                if (!rgb.isNullOrBlank() && rgb.length >= 6) {
                                    val hex = rgb.takeLast(6)
                                    if (!hex.equals("000000", true) && !hex.equals("FFFFFF", true)) {
                                        curFillColor = runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
                                    }
                                }
                            }
                            "xf" -> if (section == "cellXfs") {
                                val numFmtId = p.getAttributeValue(null, "numFmtId")?.toIntOrNull() ?: 0
                                val fontId = p.getAttributeValue(null, "fontId")?.toIntOrNull() ?: 0
                                val fillId = p.getAttributeValue(null, "fillId")?.toIntOrNull() ?: 0
                                val isDate = numFmtId in dateFmtIds || numFmtId in customDateIds
                                val isBold = fontBoldList.getOrNull(fontId) == true
                                val bg = if (fillId >= 2) fillColorList.getOrNull(fillId) else null
                                result.add(CellStyleInfo(isDate, isBold, bg))
                            }
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "font" -> if (section == "fonts") fontBoldList.add(curBold)
                            "fill" -> if (section == "fills") fillColorList.add(curFillColor)
                            "numFmts", "fonts", "fills", "cellXfs" -> section = ""
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return result
    }

    private fun formatExcelDate(serial: Double): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
        cal.add(Calendar.DAY_OF_YEAR, serial.toInt())
        return SimpleDateFormat("dd.MM.yyyy", Locale("tr")).format(cal.time)
    }

    private fun formatNumber(d: Double): String {
        return if (d == d.toLong().toDouble() && kotlin.math.abs(d) < 1e12) {
            d.toLong().toString()
        } else {
            numFormat.format(d)
        }
    }

    private fun computeColumnWidths(rows: List<List<ExcelCell>>, colCount: Int): List<Int> {
        val widths = IntArray(colCount) { 88 }
        val sampleRows = rows.take(80)
        for (row in sampleRows) {
            for (c in 0 until minOf(colCount, row.size)) {
                val len = row[c].text.length
                val est = (len * 8 + 26).coerceIn(76, 260)
                if (est > widths[c]) widths[c] = est
            }
        }
        return widths.toList()
    }
}
