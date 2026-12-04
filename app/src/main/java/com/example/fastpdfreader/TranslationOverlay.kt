package com.example.fastpdfreader

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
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
    val radius: Float
)

private fun makeLayout(text: String, paint: TextPaint, sizePx: Float, width: Int): StaticLayout {
    paint.textSize = sizePx
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .setLineSpacing(0f, 1.0f)
        .build()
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
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    val fitScale = min(containerWidth / imageWidth, containerHeight / imageHeight)
    val offsetX = (containerWidth - imageWidth * fitScale) / 2f
    val offsetY = (containerHeight - imageHeight * fitScale) / 2f

    val layouts = remember(items, fitScale, offsetX, offsetY, fontScale, density) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = Typeface.DEFAULT
        }
        val minPx = 5f * density
        items.mapNotNull { item ->
            val text = item.translatedText
            if (text.isBlank()) return@mapNotNull null

            val boxLeft = item.boundingBox.left * fitScale + offsetX
            val boxTop = item.boundingBox.top * fitScale + offsetY
            val boxW = max(1f, item.boundingBox.width() * fitScale)
            val boxH = max(1f, item.boundingBox.height() * fitScale)

            // chiều cao 1 dòng gốc (px màn hình) -> cận trên của cỡ chữ
            val lineH = if (item.lineBoxes.isNotEmpty()) {
                val hs = item.lineBoxes.map { it.height() }.sorted()
                hs[hs.size / 2] * fitScale
            } else boxH
            val maxPx = max(minPx + 1f, lineH)

            // tìm nhị phân cỡ chữ lớn nhất mà chữ vẫn nằm gọn trong khối
            var lo = minPx
            var hi = maxPx
            var best: StaticLayout? = null
            var bestSize = minPx
            while (hi - lo > 0.4f) {
                val mid = (lo + hi) / 2f
                val l = makeLayout(text, paint, mid, boxW.toInt().coerceAtLeast(1))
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
            else makeLayout(text, paint, finalSize, boxW.toInt().coerceAtLeast(1))

            val textTop = boxTop + max(0f, (boxH - layout.height) / 2f)
            BlockLayout(
                x = boxLeft,
                y = textTop,
                layout = layout,
                padX = finalSize * 0.22f,
                gap = finalSize * 0.04f,
                radius = finalSize * 0.28f
            )
        }
    }

    val bgPaint = remember(bgAlpha) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.argb(
                (bgAlpha.coerceIn(0f, 1f) * 255).toInt(), 38, 38, 38
            )
        }
    }
    val rect = remember { RectF() }

    Canvas(modifier = modifier) {
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (b in layouts) {
                val l = b.layout
                // nền ôm từng dòng
                for (i in 0 until l.lineCount) {
                    val w = l.getLineWidth(i)
                    if (w <= 0f) continue
                    val left = l.getLineLeft(i)
                    rect.set(
                        b.x + left - b.padX,
                        b.y + l.getLineTop(i) + b.gap,
                        b.x + left + w + b.padX,
                        b.y + l.getLineBottom(i) - b.gap
                    )
                    nc.drawRoundRect(rect, b.radius, b.radius, bgPaint)
                }
                // chữ trắng
                nc.save()
                nc.translate(b.x, b.y)
                l.draw(nc)
                nc.restore()
            }
        }
    }
}
