package com.epdf.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object PptxSlideRenderer {

    private val chartPalette = intArrayOf(
        0xFF2563EB.toInt(),
        0xFFEA580C.toInt(),
        0xFF16A34A.toInt(),
        0xFFD97706.toInt(),
        0xFF7C3AED.toInt(),
        0xFF0284C7.toInt(),
        0xFFDB2777.toInt(),
        0xFF0D9488.toInt()
    )

    fun renderSlide(slide: PositionedSlide, targetWidthPx: Int = 1440): Bitmap {
        val w = targetWidthPx.coerceIn(720, 1920)
        val h = (w / slide.aspectRatio.coerceIn(1.0f, 2.4f)).toInt().coerceIn(400, 1600)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val ptToPx = w.toFloat() / maxOf(1f, slide.slideWidthPt)

        // 1. Background solid / gradient / image
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = slide.backgroundColor.toArgb()
        }
        val fullRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        if (slide.backgroundGradient != null && slide.backgroundGradient.colors.size >= 2) {
            bgPaint.shader = buildLinearGradient(fullRect, slide.backgroundGradient)
        }
        canvas.drawRect(fullRect, bgPaint)

        slide.backgroundBitmap?.let { bgBmp ->
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(bgBmp, null, fullRect, imgPaint)
        }

        // 2. Elements in zOrder
        val sorted = slide.elements.sortedBy { it.zOrder }
        for (el in sorted) {
            drawElement(canvas, el, w.toFloat(), h.toFloat(), ptToPx)
        }

        return bmp
    }

    private fun buildLinearGradient(rect: RectF, grad: GradientSpec): LinearGradient {
        val rad = Math.toRadians(grad.angleDeg.toDouble())
        val cx = rect.centerX()
        val cy = rect.centerY()
        val halfW = rect.width() / 2f
        val halfH = rect.height() / 2f
        val dx = (cos(rad) * halfW).toFloat()
        val dy = (sin(rad) * halfH).toFloat()
        val colors = grad.colors.map { it.toArgb() }.toIntArray()
        return LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, colors, null, Shader.TileMode.CLAMP)
    }

    private fun drawElement(canvas: Canvas, el: SlideElement, slideW: Float, slideH: Float, ptToPx: Float) {
        val left = slideW * el.xFrac
        val top = slideH * el.yFrac
        val ew = (slideW * el.wFrac).coerceAtLeast(1f)
        val eh = (slideH * el.hFrac).coerceAtLeast(1f)
        val rect = RectF(left, top, left + ew, top + eh)

        canvas.save()
        if (el.rotDeg != 0f) {
            canvas.rotate(el.rotDeg, rect.centerX(), rect.centerY())
        }

        if (el.isConnector) {
            drawConnector(canvas, el, rect, ptToPx)
            canvas.restore()
            return
        }

        val shapePath = buildShapePath(el, rect, ptToPx)

        // Fill
        val hasGrad = el.bgGradient != null && el.bgGradient.colors.size >= 2
        if (hasGrad || el.bgColor != null) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                if (hasGrad) shader = buildLinearGradient(rect, el.bgGradient!!)
                else color = el.bgColor!!.toArgb()
            }
            canvas.drawPath(shapePath, fillPaint)
        }

        // Image (clipped to shape when clipToShape)
        el.bitmap?.let { bmp ->
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (el.clipToShape) {
                canvas.save()
                canvas.clipPath(shapePath)
                canvas.drawBitmap(bmp, null, rect, imgPaint)
                canvas.restore()
            } else {
                canvas.drawBitmap(bmp, null, rect, imgPaint)
            }
        }

        // Border
        el.borderColor?.let { bCol ->
            val strokePx = (el.borderWidthPt * ptToPx).coerceAtLeast(1f)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = bCol.toArgb()
                strokeWidth = strokePx
                strokeJoin = Paint.Join.ROUND
                if (el.isDashed) {
                    pathEffect = DashPathEffect(floatArrayOf(strokePx * 4f, strokePx * 2.5f), 0f)
                }
            }
            canvas.drawPath(shapePath, borderPaint)
        }

        // Chart
        el.chartData?.let { chart ->
            drawChart(canvas, chart, rect, ptToPx)
        }

        // Table
        val td = el.tableData
        if (td != null && td.rows.isNotEmpty()) {
            drawTable(canvas, td, rect, ptToPx)
        } else if (el.tableRows.isNotEmpty()) {
            val fallbackRows = el.tableRows.map { r -> r.map { TableCellData(it) } }
            val cols = el.tableRows.maxOfOrNull { it.size } ?: 1
            drawTable(canvas, TableData(List(cols) { 1f }, fallbackRows), rect, ptToPx)
        }

        // Text paragraphs
        if (el.paragraphs.isNotEmpty()) {
            drawTextBox(canvas, el, rect, ptToPx)
        }

        canvas.restore()
    }

    private fun drawConnector(canvas: Canvas, el: SlideElement, rect: RectF, ptToPx: Float) {
        val sx = if (el.flipH) rect.right else rect.left
        val sy = if (el.flipV) rect.bottom else rect.top
        val ex = if (el.flipH) rect.left else rect.right
        val ey = if (el.flipV) rect.top else rect.bottom
        val lineCol = (el.borderColor ?: el.bgColor ?: Color(0xFF334155)).toArgb()
        val strokePx = (el.borderWidthPt * ptToPx).coerceAtLeast(1.5f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = lineCol
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            if (el.isDashed) {
                pathEffect = DashPathEffect(floatArrayOf(strokePx * 4f, strokePx * 2.5f), 0f)
            }
        }
        canvas.drawLine(sx, sy, ex, ey, paint)

        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = lineCol
        }
        fun drawArrowHead(tipX: Float, tipY: Float, fromX: Float, fromY: Float) {
            val ang = atan2((tipY - fromY).toDouble(), (tipX - fromX).toDouble())
            val len = (strokePx * 4.2f).coerceIn(8f, 26f)
            val p = Path().apply {
                moveTo(tipX, tipY)
                lineTo((tipX - len * cos(ang - Math.PI / 6)).toFloat(), (tipY - len * sin(ang - Math.PI / 6)).toFloat())
                lineTo((tipX - len * cos(ang + Math.PI / 6)).toFloat(), (tipY - len * sin(ang + Math.PI / 6)).toFloat())
                close()
            }
            canvas.drawPath(p, headPaint)
        }
        if (el.hasArrowEnd) drawArrowHead(ex, ey, sx, sy)
        if (el.hasArrowStart) drawArrowHead(sx, sy, ex, ey)
    }

    private fun buildShapePath(el: SlideElement, r: RectF, ptToPx: Float): Path {
        val custom = el.customPath
        if (custom != null && custom.commands.isNotEmpty() && custom.w > 0f && custom.h > 0f) {
            val sx = r.width() / custom.w
            val sy = r.height() / custom.h
            val p = Path()
            for (cmd in custom.commands) {
                when (cmd.type) {
                    'M' -> p.moveTo(r.left + cmd.x1 * sx, r.top + cmd.y1 * sy)
                    'L' -> p.lineTo(r.left + cmd.x1 * sx, r.top + cmd.y1 * sy)
                    'Q' -> p.quadTo(r.left + cmd.x1 * sx, r.top + cmd.y1 * sy, r.left + cmd.x2 * sx, r.top + cmd.y2 * sy)
                    'C' -> p.cubicTo(
                        r.left + cmd.x1 * sx, r.top + cmd.y1 * sy,
                        r.left + cmd.x2 * sx, r.top + cmd.y2 * sy,
                        r.left + cmd.x3 * sx, r.top + cmd.y3 * sy
                    )
                    'Z' -> p.close()
                }
            }
            return p
        }

        val p = Path()
        val w = r.width()
        val h = r.height()
        when (el.shapeKind.lowercase()) {
            "roundrect", "round_rect", "rounded" -> {
                val rad = min(w, h) * 0.14f
                p.addRoundRect(r, rad, rad, Path.Direction.CW)
            }
            "oval", "ellipse", "circle" -> p.addOval(r, Path.Direction.CW)
            "diamond" -> {
                p.moveTo(r.centerX(), r.top); p.lineTo(r.right, r.centerY())
                p.lineTo(r.centerX(), r.bottom); p.lineTo(r.left, r.centerY()); p.close()
            }
            "triangle" -> {
                p.moveTo(r.centerX(), r.top); p.lineTo(r.right, r.bottom); p.lineTo(r.left, r.bottom); p.close()
            }
            "rttriangle" -> {
                p.moveTo(r.left, r.top); p.lineTo(r.right, r.bottom); p.lineTo(r.left, r.bottom); p.close()
            }
            "parallelogram" -> {
                p.moveTo(r.left + w * 0.18f, r.top); p.lineTo(r.right, r.top)
                p.lineTo(r.left + w * 0.82f, r.bottom); p.lineTo(r.left, r.bottom); p.close()
            }
            "trapezoid" -> {
                p.moveTo(r.left + w * 0.18f, r.top); p.lineTo(r.left + w * 0.82f, r.top)
                p.lineTo(r.right, r.bottom); p.lineTo(r.left, r.bottom); p.close()
            }
            "chevron" -> {
                p.moveTo(r.left, r.top); p.lineTo(r.left + w * 0.78f, r.top); p.lineTo(r.right, r.centerY())
                p.lineTo(r.left + w * 0.78f, r.bottom); p.lineTo(r.left, r.bottom); p.lineTo(r.left + w * 0.22f, r.centerY()); p.close()
            }
            "pentagon" -> {
                p.moveTo(r.left, r.top); p.lineTo(r.left + w * 0.78f, r.top); p.lineTo(r.right, r.centerY())
                p.lineTo(r.left + w * 0.78f, r.bottom); p.lineTo(r.left, r.bottom); p.close()
            }
            "hexagon" -> {
                p.moveTo(r.left + w * 0.2f, r.top); p.lineTo(r.left + w * 0.8f, r.top); p.lineTo(r.right, r.centerY())
                p.lineTo(r.left + w * 0.8f, r.bottom); p.lineTo(r.left + w * 0.2f, r.bottom); p.lineTo(r.left, r.centerY()); p.close()
            }
            "octagon" -> {
                val c = min(w, h) * 0.28f
                p.moveTo(r.left + c, r.top); p.lineTo(r.right - c, r.top); p.lineTo(r.right, r.top + c)
                p.lineTo(r.right, r.bottom - c); p.lineTo(r.right - c, r.bottom); p.lineTo(r.left + c, r.bottom)
                p.lineTo(r.left, r.bottom - c); p.lineTo(r.left, r.top + c); p.close()
            }
            "plus" -> {
                p.moveTo(r.left + w * 0.32f, r.top); p.lineTo(r.left + w * 0.68f, r.top)
                p.lineTo(r.left + w * 0.68f, r.top + h * 0.32f); p.lineTo(r.right, r.top + h * 0.32f)
                p.lineTo(r.right, r.top + h * 0.68f); p.lineTo(r.left + w * 0.68f, r.top + h * 0.68f)
                p.lineTo(r.left + w * 0.68f, r.bottom); p.lineTo(r.left + w * 0.32f, r.bottom)
                p.lineTo(r.left + w * 0.32f, r.top + h * 0.68f); p.lineTo(r.left, r.top + h * 0.68f)
                p.lineTo(r.left, r.top + h * 0.32f); p.lineTo(r.left + w * 0.32f, r.top + h * 0.32f); p.close()
            }
            "star" -> {
                val cx = r.centerX(); val cy = r.centerY()
                val outerR = min(w, h) / 2f; val innerR = outerR * 0.42f
                for (i in 0 until 10) {
                    val rad = if (i % 2 == 0) outerR else innerR
                    val ang = Math.toRadians((i * 36.0) - 90.0)
                    val px = cx + (rad * cos(ang)).toFloat()
                    val py = cy + (rad * sin(ang)).toFloat()
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
            }
            "rightarrow", "arrow" -> {
                p.moveTo(r.left, r.top + h * 0.22f); p.lineTo(r.left + w * 0.72f, r.top + h * 0.22f)
                p.lineTo(r.left + w * 0.72f, r.top); p.lineTo(r.right, r.centerY())
                p.lineTo(r.left + w * 0.72f, r.bottom); p.lineTo(r.left + w * 0.72f, r.top + h * 0.78f)
                p.lineTo(r.left, r.top + h * 0.78f); p.close()
            }
            "leftarrow" -> {
                p.moveTo(r.right, r.top + h * 0.22f); p.lineTo(r.left + w * 0.28f, r.top + h * 0.22f)
                p.lineTo(r.left + w * 0.28f, r.top); p.lineTo(r.left, r.centerY())
                p.lineTo(r.left + w * 0.28f, r.bottom); p.lineTo(r.left + w * 0.28f, r.top + h * 0.78f)
                p.lineTo(r.right, r.top + h * 0.78f); p.close()
            }
            "downarrow" -> {
                p.moveTo(r.left + w * 0.22f, r.top); p.lineTo(r.left + w * 0.78f, r.top)
                p.lineTo(r.left + w * 0.78f, r.top + h * 0.68f); p.lineTo(r.right, r.top + h * 0.68f)
                p.lineTo(r.centerX(), r.bottom); p.lineTo(r.left, r.top + h * 0.68f)
                p.lineTo(r.left + w * 0.22f, r.top + h * 0.68f); p.close()
            }
            "uparrow" -> {
                p.moveTo(r.centerX(), r.top); p.lineTo(r.right, r.top + h * 0.32f)
                p.lineTo(r.left + w * 0.78f, r.top + h * 0.32f); p.lineTo(r.left + w * 0.78f, r.bottom)
                p.lineTo(r.left + w * 0.22f, r.bottom); p.lineTo(r.left + w * 0.22f, r.top + h * 0.32f)
                p.lineTo(r.left, r.top + h * 0.32f); p.close()
            }
            "leftrightarrow" -> {
                p.moveTo(r.left, r.centerY()); p.lineTo(r.left + w * 0.22f, r.top)
                p.lineTo(r.left + w * 0.22f, r.top + h * 0.28f); p.lineTo(r.left + w * 0.78f, r.top + h * 0.28f)
                p.lineTo(r.left + w * 0.78f, r.top); p.lineTo(r.right, r.centerY())
                p.lineTo(r.left + w * 0.78f, r.bottom); p.lineTo(r.left + w * 0.78f, r.top + h * 0.72f)
                p.lineTo(r.left + w * 0.22f, r.top + h * 0.72f); p.lineTo(r.left + w * 0.22f, r.bottom); p.close()
            }
            else -> p.addRect(r, Path.Direction.CW)
        }
        return p
    }

    private fun drawTextBox(canvas: Canvas, el: SlideElement, rect: RectF, ptToPx: Float) {
        val padL = (el.padLeftPt * ptToPx).coerceIn(2f, rect.width() * 0.25f)
        val padR = (el.padRightPt * ptToPx).coerceIn(2f, rect.width() * 0.25f)
        val padT = (el.padTopPt * ptToPx).coerceIn(1f, rect.height() * 0.25f)
        val padB = (el.padBottomPt * ptToPx).coerceIn(1f, rect.height() * 0.25f)
        val availW = (rect.width() - padL - padR).toInt().coerceAtLeast(8)
        val availH = (rect.height() - padT - padB).coerceAtLeast(8f)

        val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.SANS_SERIF
        }

        fun buildLayouts(scaleFactor: Float): Pair<List<StaticLayout>, Float> {
            val layouts = ArrayList<StaticLayout>(el.paragraphs.size)
            var totalH = 0f
            for (para in el.paragraphs) {
                val ssb = SpannableStringBuilder()
                if (para.bullet.isNotEmpty()) {
                    val first = para.runs.firstOrNull()
                    val bPx = ((first?.fontSizePt ?: 16f) * ptToPx * scaleFactor).toInt().coerceAtLeast(7)
                    val start = ssb.length
                    ssb.append(para.bullet)
                    ssb.setSpan(AbsoluteSizeSpan(bPx, false), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan((first?.color ?: Color(0xFF111827)).toArgb()), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                for (run in para.runs) {
                    val start = ssb.length
                    ssb.append(run.text)
                    val end = ssb.length
                    if (end > start) {
                        val sizePx = (run.fontSizePt * ptToPx * scaleFactor).toInt().coerceAtLeast(7)
                        ssb.setSpan(AbsoluteSizeSpan(sizePx, false), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(ForegroundColorSpan(run.color.toArgb()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        val style = when {
                            run.bold && run.italic -> Typeface.BOLD_ITALIC
                            run.bold -> Typeface.BOLD
                            run.italic -> Typeface.ITALIC
                            else -> Typeface.NORMAL
                        }
                        if (style != Typeface.NORMAL) {
                            ssb.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        if (run.underline) ssb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        if (run.strike) ssb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                if (ssb.isNotEmpty()) {
                    val align = when (para.align) {
                        "ctr" -> Layout.Alignment.ALIGN_CENTER
                        "r" -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    val layout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, basePaint, availW)
                        .setAlignment(align)
                        .setLineSpacing(0f, 1.12f)
                        .setIncludePad(false)
                        .build()
                    layouts.add(layout)
                    totalH += layout.height + (2.5f * ptToPx * scaleFactor)
                }
            }
            return layouts to totalH
        }

        // First measure at 0.96x (matches Office Calibri/Arial metrics on Android Roboto)
        var scale = 0.96f
        var (layouts, totalH) = buildLayouts(scale)
        if (totalH > availH * 1.06f && totalH > 0f) {
            val fit = (availH / totalH).coerceIn(0.68f, 0.94f)
            scale *= fit
            val res = buildLayouts(scale)
            layouts = res.first
            totalH = res.second
        }

        val startY = when (el.verticalAnchor) {
            "ctr" -> rect.top + padT + ((availH - totalH) / 2f).coerceAtLeast(0f)
            "b" -> rect.bottom - padB - totalH
            else -> rect.top + padT
        }

        var curY = startY
        for (layout in layouts) {
            canvas.save()
            canvas.translate(rect.left + padL, curY)
            layout.draw(canvas)
            canvas.restore()
            curY += layout.height + (2.5f * ptToPx * scale)
        }
    }

    private fun drawTable(canvas: Canvas, td: TableData, rect: RectF, ptToPx: Float) {
        val rowCount = td.rows.size
        if (rowCount == 0) return
        val rowH = rect.height() / rowCount.toFloat()
        val totalWeight = td.colWeights.sum().coerceAtLeast(0.01f)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFFCBD5E1.toInt()
            strokeWidth = (0.7f * ptToPx).coerceAtLeast(1f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.SANS_SERIF
        }

        td.rows.forEachIndexed { rIdx, row ->
            val y0 = rect.top + rIdx * rowH
            val y1 = y0 + rowH
            var xCursor = rect.left
            var colIdx = 0
            for (cell in row) {
                var spanW = 0f
                for (k in 0 until cell.colSpan) {
                    val w = td.colWeights.getOrElse(colIdx + k) { totalWeight / maxOf(1, row.size) }
                    spanW += (w / totalWeight) * rect.width()
                }
                colIdx += cell.colSpan
                val cellRect = RectF(xCursor, y0, (xCursor + spanW).coerceAtMost(rect.right), y1)
                xCursor += spanW

                fillPaint.color = (cell.bgColor ?: if (rIdx == 0) Color(0xFFF1F5F9) else Color.White).toArgb()
                canvas.drawRect(cellRect, fillPaint)
                canvas.drawRect(cellRect, borderPaint)

                if (cell.text.isNotBlank()) {
                    val pad = (2.5f * ptToPx).coerceAtLeast(3f)
                    val availW = (cellRect.width() - pad * 2).toInt().coerceAtLeast(6)
                    val fontSizePx = (10.5f * ptToPx).coerceIn(8f, (rowH * 0.55f).coerceAtLeast(8f))
                    textPaint.textSize = fontSizePx
                    textPaint.color = cell.textColor.toArgb()
                    textPaint.typeface = if (cell.bold || rIdx == 0) Typeface.DEFAULT_BOLD else Typeface.SANS_SERIF
                    val align = when (cell.align) {
                        "ctr" -> Layout.Alignment.ALIGN_CENTER
                        "r" -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    val layout = StaticLayout.Builder.obtain(cell.text, 0, cell.text.length, textPaint, availW)
                        .setAlignment(align)
                        .setIncludePad(false)
                        .build()
                    canvas.save()
                    canvas.clipRect(cellRect)
                    val ty = cellRect.top + ((cellRect.height() - layout.height) / 2f).coerceAtLeast(pad)
                    canvas.translate(cellRect.left + pad, ty)
                    layout.draw(canvas)
                    canvas.restore()
                }
            }
        }
    }

    private fun drawChart(canvas: Canvas, chart: ChartData, rect: RectF, ptToPx: Float) {
        if (chart.series.isEmpty()) return
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFFE2E8F0.toInt()
            strokeWidth = (0.8f * ptToPx).coerceAtLeast(1f)
        }
        canvas.drawRect(rect, bgPaint)
        canvas.drawRect(rect, borderPaint)

        val pad = (10f * ptToPx).coerceIn(8f, rect.width() * 0.08f)
        var topY = rect.top + pad

        // Title
        if (chart.title.isNotBlank()) {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF0F172A.toInt()
                textSize = (13f * ptToPx).coerceIn(12f, 34f)
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(chart.title, rect.centerX(), topY + titlePaint.textSize, titlePaint)
            topY += titlePaint.textSize + pad * 0.7f
        }

        val legendH = if (chart.series.size > 1 || chart.chartType == "pie" || chart.chartType == "doughnut") (16f * ptToPx).coerceIn(14f, 34f) else 0f
        val plotRect = RectF(rect.left + pad * 2.4f, topY, rect.right - pad, rect.bottom - pad - legendH)
        if (plotRect.width() < 20f || plotRect.height() < 20f) return

        when (chart.chartType) {
            "pie", "doughnut" -> {
                val values = chart.series.first().values
                val sum = values.sumOf { kotlin.math.abs(it) }.coerceAtLeast(0.0001)
                val size = min(plotRect.width(), plotRect.height()) * 0.88f
                val oval = RectF(plotRect.centerX() - size / 2f, plotRect.centerY() - size / 2f, plotRect.centerX() + size / 2f, plotRect.centerY() + size / 2f)
                val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                var startAng = -90f
                values.forEachIndexed { idx, v ->
                    val sweep = (kotlin.math.abs(v) / sum * 360.0).toFloat()
                    slicePaint.color = chartPalette[idx % chartPalette.size]
                    canvas.drawArc(oval, startAng, sweep, true, slicePaint)
                    startAng += sweep
                }
                if (chart.chartType == "doughnut") {
                    slicePaint.color = 0xFFFFFFFF.toInt()
                    canvas.drawCircle(oval.centerX(), oval.centerY(), size * 0.26f, slicePaint)
                }
            }
            else -> {
                val maxVal = chart.series.flatMap { it.values }.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
                val catCount = maxOf(chart.categories.size, chart.series.maxOfOrNull { it.values.size } ?: 1)
                val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFE2E8F0.toInt()
                    strokeWidth = 1f
                }
                val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF64748B.toInt()
                    textSize = (8.5f * ptToPx).coerceIn(9f, 22f)
                }
                for (step in 0..4) {
                    val frac = step / 4f
                    val y = plotRect.bottom - frac * plotRect.height()
                    canvas.drawLine(plotRect.left, y, plotRect.right, y, gridPaint)
                    val lbl = String.format(java.util.Locale.US, "%.0f", maxVal * frac)
                    axisPaint.textAlign = Paint.Align.RIGHT
                    canvas.drawText(lbl, plotRect.left - 4f, y + axisPaint.textSize * 0.35f, axisPaint)
                }

                val groupW = plotRect.width() / maxOf(1, catCount).toFloat()
                if (chart.chartType == "line" || chart.chartType == "area") {
                    chart.series.forEachIndexed { sIdx, ser ->
                        val col = ser.color?.toArgb() ?: chartPalette[sIdx % chartPalette.size]
                        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            color = col
                            strokeWidth = (2.2f * ptToPx).coerceIn(2f, 6f)
                        }
                        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.FILL
                            color = col
                        }
                        val path = Path()
                        ser.values.forEachIndexed { i, v ->
                            val x = plotRect.left + (i + 0.5f) * groupW
                            val y = plotRect.bottom - (v.coerceAtLeast(0.0) / maxVal).toFloat() * plotRect.height()
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            canvas.drawCircle(x, y, (3.2f * ptToPx).coerceIn(3f, 8f), dotPaint)
                        }
                        canvas.drawPath(path, linePaint)
                    }
                } else {
                    val sCount = chart.series.size.coerceAtLeast(1)
                    val barArea = groupW * 0.74f
                    val barW = barArea / sCount.toFloat()
                    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                    chart.series.forEachIndexed { sIdx, ser ->
                        barPaint.color = ser.color?.toArgb() ?: chartPalette[sIdx % chartPalette.size]
                        ser.values.forEachIndexed { cIdx, v ->
                            val x0 = plotRect.left + cIdx * groupW + (groupW - barArea) / 2f + sIdx * barW
                            val bh = (v.coerceAtLeast(0.0) / maxVal).toFloat() * plotRect.height()
                            canvas.drawRect(x0 + 1f, plotRect.bottom - bh, (x0 + barW - 1f).coerceAtLeast(x0 + 2f), plotRect.bottom, barPaint)
                        }
                    }
                }

                // Category labels
                axisPaint.textAlign = Paint.Align.CENTER
                chart.categories.take(catCount).forEachIndexed { i, cat ->
                    val x = plotRect.left + (i + 0.5f) * groupW
                    canvas.drawText(cat.take(12), x, plotRect.bottom + axisPaint.textSize + 2f, axisPaint)
                }
            }
        }

        // Legend
        if (legendH > 0f) {
            val legPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = (8.5f * ptToPx).coerceIn(9f, 20f)
                color = 0xFF334155.toInt()
            }
            val items = if (chart.chartType == "pie" || chart.chartType == "doughnut") chart.categories.take(6) else chart.series.map { it.name }.take(6)
            var lx = rect.left + pad
            val ly = rect.bottom - pad * 0.45f
            val box = (7f * ptToPx).coerceIn(6f, 16f)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            items.forEachIndexed { idx, label ->
                if (lx < rect.right - pad * 2f) {
                    dotPaint.color = if (chart.chartType == "pie" || chart.chartType == "doughnut") chartPalette[idx % chartPalette.size]
                    else chart.series.getOrNull(idx)?.color?.toArgb() ?: chartPalette[idx % chartPalette.size]
                    canvas.drawRect(lx, ly - box, lx + box, ly, dotPaint)
                    lx += box + 4f
                    val txt = label.ifBlank { "Seri ${idx + 1}" }.take(14)
                    canvas.drawText(txt, lx, ly, legPaint)
                    lx += legPaint.measureText(txt) + pad
                }
            }
        }
    }
}
