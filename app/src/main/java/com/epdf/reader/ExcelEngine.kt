package com.epdf.reader

import android.util.Xml
import androidx.compose.ui.graphics.Color
import jxl.CellType
import jxl.Workbook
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
    val bgColor: Color? = null,
    val textColor: Color? = null,
    val align: String = "",
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
    val hiddenByMerge: Boolean = false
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
        val isOle2 = runCatching {
            file.inputStream().use { stream ->
                val header = ByteArray(4)
                val read = stream.read(header)
                read == 4 &&
                    header[0] == 0xD0.toByte() &&
                    header[1] == 0xCF.toByte() &&
                    header[2] == 0x11.toByte() &&
                    header[3] == 0xE0.toByte()
            }
        }.getOrDefault(false)

        if (isOle2 || ext == "xls") {
            return parseXls(file, displayName)
        }
        if (ext == "csv" || ext == "tsv" || ext == "txt") {
            return parseCsv(file, displayName)
        }
        return runCatching { parseXlsx(file, displayName) }.getOrElse {
            parseCsv(file, displayName)
        }
    }

    private fun parseXls(file: File, displayName: String): ExcelWorkbookData {
        val wb = Workbook.getWorkbook(file)
        try {
            val sheets = mutableListOf<ExcelSheetData>()
            for (sheet in wb.sheets) {
                val rowCount = sheet.rows.coerceIn(0, 2000)
                val colCount = sheet.columns.coerceIn(1, 100)
                val denseRows = ArrayList<MutableList<ExcelCell>>(rowCount)

                for (r in 0 until rowCount) {
                    val rowList = ArrayList<ExcelCell>(colCount)
                    for (c in 0 until colCount) {
                        val cell = sheet.getCell(c, r)
                        val text = cell.contents ?: ""
                        val isNum = cell.type == CellType.NUMBER || cell.type == CellType.NUMBER_FORMULA
                        val isBold = runCatching {
                            val font = cell.cellFormat?.font
                            (font?.boldWeight ?: 400) >= 700
                        }.getOrDefault(false) || r == 0
                        rowList.add(
                            ExcelCell(
                                text = text,
                                isNumeric = isNum,
                                isBold = isBold
                            )
                        )
                    }
                    denseRows.add(rowList)
                }

                for (range in sheet.mergedCells) {
                    val r1 = range.topLeft.row
                    val c1 = range.topLeft.column
                    val r2 = range.bottomRight.row
                    val c2 = range.bottomRight.column
                    if (r1 in 0 until rowCount && c1 in 0 until colCount) {
                        val endR = r2.coerceAtMost(rowCount - 1)
                        val endC = c2.coerceAtMost(colCount - 1)
                        val spanR = endR - r1 + 1
                        val spanC = endC - c1 + 1
                        denseRows[r1][c1] = denseRows[r1][c1].copy(
                            colSpan = spanC,
                            rowSpan = spanR
                        )
                        for (r in r1..endR) {
                            for (c in c1..endC) {
                                if (r != r1 || c != c1) {
                                    denseRows[r][c] = denseRows[r][c].copy(hiddenByMerge = true)
                                }
                            }
                        }
                    }
                }

                val widths = computeColumnWidths(denseRows, colCount)
                sheets.add(
                    ExcelSheetData(
                        name = sheet.name ?: "Sayfa ${sheets.size + 1}",
                        colCount = colCount,
                        rows = denseRows,
                        colWidthsDp = widths
                    )
                )
            }
            return ExcelWorkbookData(displayName, sheets)
        } finally {
            wb.close()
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

    private data class MergeRange(val r1: Int, val c1: Int, val r2: Int, val c2: Int)

    private fun parseCellRef(ref: String): Pair<Int, Int>? {
        val colPart = ref.takeWhile { it.isLetter() }
        val rowPart = ref.dropWhile { it.isLetter() }.takeWhile { it.isDigit() }
        if (colPart.isEmpty() || rowPart.isEmpty()) return null
        val c = colLettersToIndex(colPart)
        val r = (rowPart.toIntOrNull() ?: return null) - 1
        if (r < 0 || c < 0) return null
        return r to c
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
                val explicitColWidths = HashMap<Int, Int>()
                val mergedRanges = mutableListOf<MergeRange>()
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
                                "col" -> {
                                    val minC = p.getAttributeValue(null, "min")?.toIntOrNull()
                                    val maxC = p.getAttributeValue(null, "max")?.toIntOrNull()
                                    val wVal = p.getAttributeValue(null, "width")?.toDoubleOrNull()
                                    if (minC != null && maxC != null && wVal != null) {
                                        val dp = (wVal * 7.8 + 16).toInt().coerceIn(68, 320)
                                        for (c in (minC - 1).coerceAtLeast(0)..(maxC - 1).coerceAtMost(99)) {
                                            explicitColWidths[c] = dp
                                        }
                                    }
                                }
                                "mergeCell" -> {
                                    val ref = p.getAttributeValue(null, "ref")
                                    if (!ref.isNullOrBlank() && ref.contains(':')) {
                                        val parts = ref.split(':')
                                        if (parts.size == 2) {
                                            val start = parseCellRef(parts[0].trim())
                                            val end = parseCellRef(parts[1].trim())
                                            if (start != null && end != null) {
                                                val r1 = minOf(start.first, end.first)
                                                val c1 = minOf(start.second, end.second)
                                                val r2 = maxOf(start.first, end.first)
                                                val c2 = maxOf(start.second, end.second)
                                                mergedRanges.add(MergeRange(r1, c1, r2, c2))
                                                if (r2 in 0..1999 && r2 > maxRow) maxRow = r2
                                                if (c2 in 0..99 && c2 > maxCol) maxCol = c2
                                            }
                                        }
                                    }
                                }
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
                                        if (displayText.isNotEmpty() || styleInfo?.bgColor != null || styleInfo?.textColor != null) {
                                            val rMap = rowMap.getOrPut(curRowIdx) { HashMap() }
                                            rMap[curColIdx] = ExcelCell(
                                                text = displayText,
                                                isNumeric = isNum,
                                                isBold = (styleInfo?.isBold == true) || curRowIdx == 0,
                                                bgColor = styleInfo?.bgColor,
                                                textColor = styleInfo?.textColor,
                                                align = styleInfo?.align ?: ""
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
                val denseRows = ArrayList<MutableList<ExcelCell>>(rowCount)
                for (r in 0 until rowCount) {
                    val map = rowMap[r]
                    val rowList = ArrayList<ExcelCell>(colCount)
                    for (c in 0 until colCount) {
                        rowList.add(map?.get(c) ?: ExcelCell(""))
                    }
                    denseRows.add(rowList)
                }

                for (m in mergedRanges) {
                    if (m.r1 in 0 until rowCount && m.c1 in 0 until colCount) {
                        val endR = m.r2.coerceAtMost(rowCount - 1)
                        val endC = m.c2.coerceAtMost(colCount - 1)
                        val spanR = endR - m.r1 + 1
                        val spanC = endC - m.c1 + 1
                        denseRows[m.r1][m.c1] = denseRows[m.r1][m.c1].copy(
                            colSpan = spanC,
                            rowSpan = spanR
                        )
                        for (r in m.r1..endR) {
                            for (c in m.c1..endC) {
                                if (r != m.r1 || c != m.c1) {
                                    denseRows[r][c] = denseRows[r][c].copy(hiddenByMerge = true)
                                }
                            }
                        }
                    }
                }

                val computedWidths = computeColumnWidths(denseRows, colCount)
                val finalWidths = computedWidths.mapIndexed { idx, w ->
                    explicitColWidths[idx] ?: w
                }
                sheets.add(ExcelSheetData(sheetName, colCount, denseRows, finalWidths))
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

    private data class CellStyleInfo(
        val isDate: Boolean,
        val isBold: Boolean,
        val bgColor: Color?,
        val textColor: Color? = null,
        val align: String = ""
    )

    private fun readStyles(zip: ZipFile): List<CellStyleInfo> {
        val result = mutableListOf<CellStyleInfo>()
        val entry = zip.getEntry("xl/styles.xml") ?: return result
        val customDateIds = mutableSetOf<Int>()
        val fontBoldList = mutableListOf<Boolean>()
        val fontColorList = mutableListOf<Color?>()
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
                var curFontColor: Color? = null
                var curFillColor: Color? = null
                var curXfNumFmtId = 0
                var curXfFontId = 0
                var curXfFillId = 0
                var curXfAlign = ""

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
                            "font" -> if (section == "fonts") {
                                curBold = false
                                curFontColor = null
                            }
                            "b" -> if (section == "fonts") curBold = p.getAttributeValue(null, "val") != "0"
                            "color" -> if (section == "fonts") {
                                val rgb = p.getAttributeValue(null, "rgb")
                                if (!rgb.isNullOrBlank() && rgb.length >= 6) {
                                    val hex = rgb.takeLast(6)
                                    curFontColor = runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
                                }
                            }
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
                                curXfNumFmtId = p.getAttributeValue(null, "numFmtId")?.toIntOrNull() ?: 0
                                curXfFontId = p.getAttributeValue(null, "fontId")?.toIntOrNull() ?: 0
                                curXfFillId = p.getAttributeValue(null, "fillId")?.toIntOrNull() ?: 0
                                curXfAlign = ""
                            }
                            "alignment" -> if (section == "cellXfs") {
                                val h = p.getAttributeValue(null, "horizontal")?.lowercase() ?: ""
                                if (h == "center" || h == "right" || h == "left") {
                                    curXfAlign = h
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> when (p.name) {
                            "font" -> if (section == "fonts") {
                                fontBoldList.add(curBold)
                                fontColorList.add(curFontColor)
                            }
                            "fill" -> if (section == "fills") fillColorList.add(curFillColor)
                            "xf" -> if (section == "cellXfs") {
                                val isDate = curXfNumFmtId in dateFmtIds || curXfNumFmtId in customDateIds
                                val isBold = fontBoldList.getOrNull(curXfFontId) == true
                                val textColor = fontColorList.getOrNull(curXfFontId)
                                val bg = if (curXfFillId >= 2) fillColorList.getOrNull(curXfFillId) else null
                                result.add(CellStyleInfo(isDate, isBold, bg, textColor, curXfAlign))
                            }
                            "numFmts", "fonts", "fills", "cellXfs" -> section = ""
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return result
    }

    fun renderSheetToHtml(sheet: ExcelSheetData, searchQuery: String = ""): String {
        val sb = StringBuilder()
        val trimmedQuery = searchQuery.trim()
        sb.append(
            """<!DOCTYPE html>
<html lang="tr">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=0.85, minimum-scale=0.35, maximum-scale=5.0, user-scalable=yes">
<style>
  * { box-sizing: border-box; }
  html, body {
    margin: 0;
    padding: 0;
    background: #FFFFFF;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Arial, sans-serif;
    color: #0F172A; -webkit-font-smoothing: antialiased; text-rendering: optimizeLegibility;
  }
  .sheet-wrap {
    width: 100%;
    overflow: visible;
  }
  table {
    border-collapse: collapse;
    width: max-content;
    table-layout: auto;
    background: #FFFFFF;
  }
  th.corner {
    position: sticky;
    top: 0;
    left: 0;
    z-index: 5;
    width: 44px;
    background: #E2E8F0;
    border-right: 1px solid #CBD5E1;
    border-bottom: 1px solid #CBD5E1;
    padding: 6px 4px;
    font-size: 12px;
    font-weight: 600;
    color: #475569;
  }
  th.col-header {
    position: sticky;
    top: 0;
    z-index: 4;
    background: #F1F5F9;
    border-right: 1px solid #CBD5E1;
    border-bottom: 1px solid #CBD5E1;
    padding: 6px 8px;
    font-size: 12px;
    font-weight: 600;
    color: #334155;
    text-align: center;
    user-select: none;
  }
  th.row-header {
    position: sticky;
    left: 0;
    z-index: 3;
    width: 44px;
    background: #F8FAFC;
    border-right: 1px solid #CBD5E1;
    border-bottom: 1px solid #CBD5E1;
    padding: 6px 4px;
    font-size: 12px;
    font-weight: 600;
    color: #64748B;
    text-align: center;
    user-select: none;
  }
  th, td {
    border: 0.75px solid #CBD5E1;
    padding: 6px 11px;
    font-size: 12.5px;
    line-height: 1.35; font-variant-numeric: tabular-nums;
    vertical-align: middle;
  }
  td {
    cursor: cell;
  }
  td.excel-selected {
    outline: 2px solid #107C41;
    outline-offset: -2px;
    position: relative;
    z-index: 2;
  }
  td.excel-match-active { background-color: #FB923C !important; color: #FFFFFF !important; outline: 2.5px solid #EA580C; outline-offset: -2px; } </style>
</head>
<body>
<div class="sheet-wrap">
<table>
<colgroup>
<col style="width:44px">
"""
        )

        for (c in 0 until sheet.colCount) {
            val w = (sheet.colWidthsDp.getOrElse(c) { 110 }).coerceIn(78, 260)
            sb.append("<col style=\"min-width: ").append(w).append("px;\">\n")
        }
        sb.append("</colgroup>\n<thead>\n<tr><th class=\"corner\"></th>")
        for (c in 0 until sheet.colCount) {
            sb.append("<th class=\"col-header\">").append(indexToColLetters(c)).append("</th>")
        }
        sb.append("</tr>\n</thead>\n<tbody>\n")

        for (r in sheet.rows.indices) {
            val row = sheet.rows[r]
            sb.append("<tr><th class=\"row-header\">").append(r + 1).append("</th>")
            for (c in 0 until minOf(sheet.colCount, row.size)) {
                val cell = row[c]
                if (cell.hiddenByMerge) continue

                val styles = StringBuilder()
                val isMatch = trimmedQuery.isNotEmpty() && cell.text.contains(trimmedQuery, ignoreCase = true)
                if (isMatch) {
                    styles.append("background-color:#FEF08A;")
                } else if (cell.bgColor != null) {
                    styles.append("background-color:").append(colorToCssHex(cell.bgColor)).append(";")
                }
                if (cell.textColor != null) {
                    styles.append("color:").append(colorToCssHex(cell.textColor)).append(";")
                }
                if (cell.isBold) {
                    styles.append("font-weight:700;")
                }
                val textAlign = when {
                    cell.isNumeric -> "right"
                    cell.align.isNotEmpty() -> cell.align
                    else -> ""
                }
                if (textAlign.isNotEmpty()) {
                    styles.append("text-align:").append(textAlign).append(";")
                }
                if (cell.text.length <= 36 && !cell.text.contains('\n')) {
                    styles.append("white-space: nowrap;")
                } else {
                    styles.append("white-space: pre-wrap; min-width: 180px; max-width: 320px;")
                }

                val ref = "${indexToColLetters(c)}${r + 1}"
                sb.append("<td data-ref=\"").append(ref).append("\"")
                if (isMatch) sb.append(" class=\"excel-match\""); if (cell.colSpan > 1) sb.append(" colspan=\"").append(cell.colSpan).append("\"")
                if (cell.rowSpan > 1) sb.append(" rowspan=\"").append(cell.rowSpan).append("\"")
                if (styles.isNotEmpty()) sb.append(" style=\"").append(styles).append("\"")
                sb.append(">").append(escapeHtml(cell.text)).append("</td>")
            }
            sb.append("</tr>\n")
        }

        sb.append(
            """</tbody>
</table>
</div>
<script>
(function() {
  var selected = null;
  document.addEventListener('click', function(e) {
    var td = e.target && e.target.closest ? e.target.closest('td') : null;
    if (!td) return;
    if (selected) selected.classList.remove('excel-selected');
    selected = td;
    td.classList.add('excel-selected');
    var ref = td.getAttribute('data-ref') || '';
    var text = td.textContent || '';
    if (window.ExcelBridge && typeof window.ExcelBridge.onCellSelected === 'function') {
      window.ExcelBridge.onCellSelected(ref, text);
    }
  });
})();
window.__excelMatches = Array.from(document.querySelectorAll('td.excel-match')); window.__excelMatchIdx = -1; window.excelJumpMatch = function(delta) { var list = window.__excelMatches || []; if (!list.length) { if (window.ExcelBridge && window.ExcelBridge.onSearchStatus) window.ExcelBridge.onSearchStatus(0, 0); return; } if (window.__excelMatchIdx >= 0 && window.__excelMatchIdx < list.length) { list[window.__excelMatchIdx].classList.remove('excel-match-active'); } if (window.__excelMatchIdx < 0) { window.__excelMatchIdx = delta >= 0 ? 0 : list.length - 1; } else { window.__excelMatchIdx = (window.__excelMatchIdx + delta + list.length) % list.length; } var el = list[window.__excelMatchIdx]; el.classList.add('excel-match-active'); el.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' }); if (window.ExcelBridge && window.ExcelBridge.onSearchStatus) window.ExcelBridge.onSearchStatus(window.__excelMatchIdx + 1, list.length); }; setTimeout(function() { if ((window.__excelMatches || []).length > 0) { window.excelJumpMatch(1); } else if (window.ExcelBridge && window.ExcelBridge.onSearchStatus) { window.ExcelBridge.onSearchStatus(0, 0); } }, 80); </script>
</body>
</html>"""
        )
        return sb.toString()
    }

    private fun colorToCssHex(color: Color): String {
        val r = (color.red * 255f).toInt().coerceIn(0, 255)
        val g = (color.green * 255f).toInt().coerceIn(0, 255)
        val b = (color.blue * 255f).toInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    private fun escapeHtml(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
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
