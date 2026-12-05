package com.example.fastpdfreader

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.style.LeadingMarginSpan
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.max
import kotlin.math.min

private class BlockLayout(
    val x: Float,
    val y: Float,
    val layout: StaticLayout,
    val padX: Float,
    val gap: Float,
    val radius: Float,
    val boxLeft: Float,
    val boxRight: Float,
    val orig: List<RectF>,
    val bgColor: Int,
    val textColor: Int
)

private fun makeLayout(text: String, indentPx: Int, textColor: Int, sizePx: Float, width: Int): StaticLayout {
    // Mỗi layout PHẢI có TextPaint riêng (Layout giữ tham chiếu paint tới lúc vẽ)
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    paint.color = textColor
    paint.typeface = Typeface.DEFAULT
    paint.textSize = sizePx
    val cs = SpannableString(text)
    if (indentPx > 0 && text.isNotEmpty()) {
        cs.setSpan(LeadingMarginSpan.Standard(indentPx, 0), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return StaticLayout.Builder.obtain(cs, 0, cs.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .setLineSpacing(0f, 1.0f)
        .build()
}

/** Màu nền chiếm đa số trong vùng chữ gốc (lượng tử hoá 4 bit/kênh). */
private fun sampleBackground(bmp: Bitmap, r: Rect): Int {
    val l = r.left.coerceIn(0, bmp.width - 1)
    val t = r.top.coerceIn(0, bmp.height - 1)
    val rt = r.right.coerceIn(l + 1, bmp.width)
    val b = r.bottom.coerceIn(t + 1, bmp.height)
    val stepX = max(1, (rt - l) / 24)
    val stepY = max(1, (b - t) / 6)
    val counts = HashMap<Int, Int>()
    var y = t
    while (y < b) {
        var x = l
        while (x < rt) {
            val c = bmp.getPixel(x, y)
            val key = (((c shr 20) and 0xF) shl 8) or (((c shr 12) and 0xF) shl 4) or ((c shr 4) and 0xF)
            counts[key] = (counts[key] ?: 0) + 1
            x += stepX
        }
        y += stepY
    }
    val best = counts.maxByOrNull { it.value }?.key ?: 0xFFF
    val r8 = ((best shr 8) and 0xF) * 16 + 8
    val g8 = ((best shr 4) and 0xF) * 16 + 8
    val b8 = (best and 0xF) * 16 + 8
    return android.graphics.Color.rgb(r8, g8, b8)
}

/**
 * Vẽ bản dịch đè lên trang giống Screen Translate:
 *  - Mỗi KHỐI chữ: bản dịch được xuống dòng lại trong đúng bề rộng khối gốc.
 *  - Cỡ chữ tự co bằng tìm kiếm nhị phân cho vừa chiều cao khối gốc.
 *  - Mỗi dòng chữ có 1 nền tối bo góc, bán trong suốt, ôm đúng độ dài dòng.
 *  - Chữ trắng.
 */
@Composable
fun TranslationOverlayCanvas(
    items: List<TranslatedLineItem>,
    containerWidth: Float,
    containerHeight: Float,
    imageWidth: Float,
    imageHeight: Float,
    bgAlpha: Float,
    fontScale: Float,
    byLine: Boolean,
    smartBg: Boolean,
    pageBitmap: Bitmap?,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    val fitScale = min(containerWidth / imageWidth, containerHeight / imageHeight)
    val offsetX = (containerWidth - imageWidth * fitScale) / 2f
    val offsetY = (containerHeight - imageHeight * fitScale) / 2f

    // "Hiển thị theo dòng": mỗi dòng gốc -> 1 dòng dịch, cỡ chữ từng dòng tự co/giãn cho vừa dòng
    val expanded = remember(items, byLine) {
        if (!byLine) items
        else items.flatMap { item ->
            if (item.lineBoxes.size <= 1) listOf(item)
            else {
                val parts = OverlayPipeline.distributeToLines(item.translatedText, item.lineBoxes)
                item.lineBoxes.indices.map { i ->
                    TranslatedLineItem(item.lineBoxes[i], parts[i], listOf(item.lineBoxes[i]))
                }
            }
        }
    }

    val layouts = remember(expanded, fitScale, offsetX, offsetY, fontScale, density, smartBg, pageBitmap, bgAlpha) {
        val minPx = 5f * density
        expanded.mapNotNull { item ->
            // dòng không có chữ dịch vẫn phải được che nền để không lòi chữ gốc
            val text = if (item.translatedText.isBlank()) " " else item.translatedText

            var bgColor = android.graphics.Color.argb(
                (bgAlpha.coerceIn(0f, 1f) * 255).toInt(), 38, 38, 38
            )
            var textColor = android.graphics.Color.WHITE
            if (smartBg && pageBitmap != null && !pageBitmap.isRecycled) {
                val c = sampleBackground(pageBitmap, item.boundingBox)
                val lum = 0.299f * android.graphics.Color.red(c) +
                    0.587f * android.graphics.Color.green(c) +
                    0.114f * android.graphics.Color.blue(c)
                bgColor = android.graphics.Color.argb(
                    245, android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c)
                )
                textColor = if (lum > 140f) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }

            val boxLeft = item.boundingBox.left * fitScale + offsetX
            val boxTop = item.boundingBox.top * fitScale + offsetY
            val boxW = max(1f, item.boundingBox.width() * fitScale)
            val boxH = max(1f, item.boundingBox.height() * fitScale)

            // chiều cao 1 dòng gốc (px màn hình) -> cận trên của cỡ chữ
            val lineH = if (item.lineBoxes.isNotEmpty()) {
                val hs = item.lineBoxes.map { it.height() }.sorted()
                hs[hs.size / 2] * fitScale
            } else boxH
            val maxPx = max(minPx + 1f, lineH * 1.1f)

            // tìm nhị phân cỡ chữ lớn nhất mà chữ vẫn nằm gọn trong khối
            // thụt đầu dòng của đoạn gốc -> bản dịch cũng thụt như vậy
            val firstLine = item.lineBoxes.minByOrNull { it.top }
            val indentPx = if (firstLine != null &&
                (firstLine.left - item.boundingBox.left) > 0.7f * lineH / fitScale
            ) ((firstLine.left - item.boundingBox.left) * fitScale).toInt() else 0

            var lo = minPx
            var hi = maxPx
            var best: StaticLayout? = null
            var bestSize = minPx
            while (hi - lo > 0.4f) {
                val mid = (lo + hi) / 2f
                val l = makeLayout(text, indentPx, textColor, mid, boxW.toInt().coerceAtLeast(1))
                if (l.height <= boxH) {
                    lo = mid
                    best = l
                    bestSize = mid
                } else {
                    hi = mid
                }
            }
            val finalSize = bestSize * fontScale
            val layout = if (best != null && fontScale == 1f) best
            else makeLayout(text, indentPx, textColor, finalSize, boxW.toInt().coerceAtLeast(1))

            val textTop = boxTop + max(0f, (boxH - layout.height) / 2f)
            BlockLayout(
                x = boxLeft,
                y = textTop,
                layout = layout,
                padX = finalSize * 0.22f,
                gap = finalSize * 0.04f,
                radius = finalSize * 0.28f,
                boxLeft = boxLeft,
                boxRight = boxLeft + boxW,
                bgColor = bgColor,
                textColor = textColor,
                orig = item.lineBoxes.map { r ->
                    val e = 0.07f * lineH
                    RectF(
                        r.left * fitScale + offsetX - e, r.top * fitScale + offsetY - e,
                        r.right * fitScale + offsetX + e, r.bottom * fitScale + offsetY + e
                    )
                }
            )
        }
    }

    val bgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val rect = remember { RectF() }
    val path = remember { Path() }

    Canvas(modifier = modifier) {
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (b in layouts) {
                val l = b.layout
                // Nền = hợp của: (1) mọi dòng chữ GỐC (che hết chữ gốc),
                // (2) mỗi dòng dịch kéo dài hết bề rộng khối (dòng cuối thì ôm chữ).
                // Gộp vào 1 Path để vùng chồng nhau không bị đậm gấp đôi.
                path.reset()
                for (r in b.orig) path.addRoundRect(r, b.radius, b.radius, Path.Direction.CW)
                val last = l.lineCount - 1
                for (i in 0..last) {
                    val w = l.getLineWidth(i)
                    if (w <= 0f) continue
                    val right = if (i < last) b.boxRight + b.padX
                    else b.x + l.getLineLeft(i) + w + b.padX
                    rect.set(
                        b.boxLeft - b.padX,
                        b.y + l.getLineTop(i) + b.gap,
                        right,
                        b.y + l.getLineBottom(i) - b.gap
                    )
                    path.addRoundRect(rect, b.radius, b.radius, Path.Direction.CW)
                }
                bgPaint.color = b.bgColor
                nc.drawPath(path, bgPaint)

                // chữ trắng
                nc.save()
                nc.translate(b.x, b.y)
                l.draw(nc)
                nc.restore()
            }
        }
    }
}
