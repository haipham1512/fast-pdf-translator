package com.example.fastpdfreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Một KHỐI chữ (thường là 1 đoạn văn) do OCR nhận ra.
 * Toạ độ theo pixel của bitmap trang PDF.
 */
data class OcrBlock(
    val box: Rect,
    val lineBoxes: List<Rect>,
    val lines: List<String>
)

/**
 * Pipeline "dịch toàn trang" kiểu Screen Translate:
 *  1. OCR -> các khối chữ (không phải từng dòng lẻ)
 *  2. Gộp các khối bị cắt giữa đoạn
 *  3. Dịch CẢ ĐOẠN (có ngữ cảnh), gửi theo lô để nhanh
 *     - Có mạng: Google Translate online (gộp nhiều đoạn / 1 request)
 *     - Lỗi mạng / lệch số dòng: tự rơi về ML Kit offline
 *  4. Trả về danh sách đoạn đã dịch để vẽ overlay
 */
object OverlayPipeline {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    // ---------------------------------------------------------------- OCR

    suspend fun recognizeBlocks(bitmap: Bitmap): List<OcrBlock> = withContext(Dispatchers.IO) {
        val raw = suspendCancellableCoroutine<List<OcrBlock>> { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    val out = ArrayList<OcrBlock>()
                    for (block in result.textBlocks) {
                        val box = block.boundingBox ?: continue
                        val lineBoxes = ArrayList<Rect>()
                        val lineTexts = ArrayList<String>()
                        for (line in block.lines) {
                            val lb = line.boundingBox ?: continue
                            val t = line.text.trim()
                            if (t.isEmpty()) continue
                            lineBoxes.add(Rect(lb))
                            lineTexts.add(t)
                        }
                        if (lineTexts.isEmpty()) continue
                        for (para in splitParagraphs(lineBoxes, lineTexts)) {
                            if (para.lines.any { s -> s.any { ch -> ch.isLetter() } }) out.add(para)
                        }
                    }
                    if (cont.isActive) cont.resume(out)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }
        mergeBlocks(raw.sortedWith(compareBy({ it.box.top }, { it.box.left })))
    }

    /**
     * ML Kit hay gộp nhiều đoạn vào 1 khối. Tách lại: dòng thụt đầu dòng, hoặc
     * dòng trước đó ngắn (kết thúc đoạn) => bắt đầu đoạn mới.
     */
    private fun splitParagraphs(boxes: List<Rect>, texts: List<String>): List<OcrBlock> {
        val idx = boxes.indices.sortedBy { boxes[it].top }
        val hs = boxes.map { it.height() }.sorted()
        val h = hs[hs.size / 2].toFloat().coerceAtLeast(1f)
        val left = boxes.minOf { it.left }
        val right = boxes.maxOf { it.right }

        val out = ArrayList<OcrBlock>()
        var curB = ArrayList<Rect>()
        var curT = ArrayList<String>()
        var prev: Rect? = null
        for (i in idx) {
            val b = boxes[i]
            val p = prev
            if (p != null && curB.isNotEmpty()) {
                val indented = b.left - left > 0.7f * h
                val prevShort = p.right < right - 2.5f * h
                if (indented || prevShort) {
                    out.add(OcrBlock(unionOf(curB), curB, curT))
                    curB = ArrayList()
                    curT = ArrayList()
                }
            }
            curB.add(Rect(b))
            curT.add(texts[i])
            prev = b
        }
        if (curB.isNotEmpty()) out.add(OcrBlock(unionOf(curB), curB, curT))
        return out
    }

    private fun unionOf(rs: List<Rect>): Rect = Rect(
        rs.minOf { it.left }, rs.minOf { it.top },
        rs.maxOf { it.right }, rs.maxOf { it.bottom }
    )

    private fun medianLineHeight(b: OcrBlock): Float {
        val hs = b.lineBoxes.map { it.height() }.sorted()
        if (hs.isEmpty()) return 1f
        return hs[hs.size / 2].toFloat().coerceAtLeast(1f)
    }

    /** Hai khối có phải cùng 1 đoạn bị OCR cắt đôi không? */
    private fun canMerge(a: OcrBlock, b: OcrBlock): Boolean {
        val ha = medianLineHeight(a)
        val hb = medianLineHeight(b)
        val ratio = ha / hb
        if (ratio < 0.8f || ratio > 1.25f) return false

        val gap = b.box.top - a.box.bottom
        if (gap < -0.3f * ha || gap > 0.75f * ha) return false

        val aLast = a.lineBoxes.maxByOrNull { it.bottom } ?: return false
        val bFirst = b.lineBoxes.minByOrNull { it.top } ?: return false

        // dòng đầu của b thụt vào so với lề của b = đoạn mới
        if (bFirst.left - b.box.left > 0.7f * hb) return false
        // b phải thẳng lề với dòng cuối của a
        if (abs(aLast.left - bFirst.left) > 0.6f * ha) return false
        // dòng cuối của a phải gần chạm lề phải (nếu ngắn = a đã kết thúc đoạn)
        if (aLast.right < a.box.right - 2.0f * ha) return false
        return true
    }

    private fun mergeBlocks(sorted: List<OcrBlock>): List<OcrBlock> {
        val result = ArrayList<OcrBlock>()
        for (b in sorted) {
            var target = -1
            for (i in result.indices.reversed()) {
                if (canMerge(result[i], b)) {
                    target = i
                    break
                }
            }
            if (target >= 0) {
                val a = result[target]
                val box = Rect(
                    minOf(a.box.left, b.box.left),
                    minOf(a.box.top, b.box.top),
                    maxOf(a.box.right, b.box.right),
                    maxOf(a.box.bottom, b.box.bottom)
                )
                result[target] = OcrBlock(box, a.lineBoxes + b.lineBoxes, a.lines + b.lines)
            } else {
                result.add(b)
            }
        }
        return result
    }

    /** Nối các dòng của 1 khối thành 1 đoạn văn liền mạch (xử lý dấu gạch nối cuối dòng). */
    private fun joinLines(lines: List<String>, noSpace: Boolean): String {
        val sb = StringBuilder()
        for ((i, raw) in lines.withIndex()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (sb.isEmpty()) {
                sb.append(line)
                continue
            }
            if (noSpace) {
                sb.append(line)
            } else if (sb.length > 1 &&
                sb[sb.length - 1] == '-' &&
                sb[sb.length - 2].isLetter() &&
                line[0].isLowerCase()
            ) {
                sb.setLength(sb.length - 1) // "invest-" + "ment" -> "investment"
                sb.append(line)
            } else {
                sb.append(' ').append(line)
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------ Chia bản dịch theo dòng

    /**
     * Chia bản dịch của cả đoạn về từng dòng gốc, tỉ lệ theo độ dài (px) của mỗi dòng,
     * cắt ở ranh giới từ. Nhờ vậy mỗi dòng gốc có đúng 1 dòng dịch (giống chế độ
     * "Hiển thị theo dòng" của Screen Translate) mà vẫn giữ chất lượng dịch cả đoạn.
     * Kết quả theo đúng thứ tự index của lineBoxes.
     */
    fun distributeToLines(text: String, lineBoxes: List<Rect>): List<String> {
        val n = lineBoxes.size
        if (n <= 1) return listOf(text)
        val order = lineBoxes.indices.sortedBy { lineBoxes[it].top }
        val widths = order.map { lineBoxes[it].width().toFloat().coerceAtLeast(1f) }
        val totalW = widths.sum()

        val hasSpace = text.contains(' ')
        val tokens: List<String> =
            if (hasSpace) text.split(' ').filter { it.isNotEmpty() } else text.map { it.toString() }
        val sep = if (hasSpace) " " else ""
        val lens = tokens.map { it.length + sep.length }
        val totalLen = lens.sum().toFloat()

        val parts = Array(n) { "" }
        var ti = 0
        var cum = 0f
        var acc = 0f
        for (k in 0 until n - 1) {
            acc += widths[k]
            val target = totalLen * acc / totalW
            val start = ti
            while (ti < tokens.size && (ti == start || cum + lens[ti] / 2f <= target)) {
                cum += lens[ti]
                ti++
            }
            parts[k] = tokens.subList(start, ti).joinToString(sep)
        }
        parts[n - 1] = tokens.subList(ti, tokens.size).joinToString(sep)

        val result = Array(n) { "" }
        for (k in 0 until n) result[order[k]] = parts[k]
        return result.toList()
    }

    // ---------------------------------------------------------- Translate

    suspend fun translateBlocks(
        blocks: List<OcrBlock>,
        translator: Translator?,
        sourceLang: String,
        targetLang: String,
        preferOnline: Boolean,
        context: Context
    ): Pair<List<TranslatedLineItem>, String> {
        val noSpace = sourceLang == "zh" || sourceLang == "ja" || sourceLang == "th"
        val texts = blocks.map { joinLines(it.lines, noSpace) }
        val results = arrayOfNulls<String>(texts.size)

        var usedOnline = false
        var usedOffline = false

        // ---- 1) Online (Google Translate), theo lô
        if (preferOnline && isNetworkAvailable(context)) {
            var start = 0
            while (start < texts.size) {
                var end = start
                var chars = 0
                while (end < texts.size && (end - start) < 30 &&
                    (end == start || chars + texts[end].length <= 1400)
                ) {
                    chars += texts[end].length + 1
                    end++
                }
                val out = translateBatchOnline(texts.subList(start, end), sourceLang, targetLang)
                if (out != null) {
                    for (k in out.indices) results[start + k] = out[k]
                    usedOnline = true
                }
                start = end
            }
        }

        // ---- 2) Offline (ML Kit) cho những đoạn chưa có kết quả
        if (translator != null) {
            for (i in texts.indices) {
                if (results[i].isNullOrBlank()) {
                    val off = translateOffline(translator, texts[i])
                    if (!off.isNullOrBlank()) {
                        results[i] = off
                        usedOffline = true
                    }
                }
            }
        }

        val label = when {
            usedOnline && usedOffline -> "Online + Offline"
            usedOnline -> "Online"
            usedOffline -> "Offline"
            else -> "Chưa dịch được (kiểm tra mạng / model offline)"
        }

        val items = blocks.indices.map { i ->
            TranslatedLineItem(
                boundingBox = blocks[i].box,
                translatedText = results[i]?.takeIf { it.isNotBlank() } ?: texts[i],
                lineBoxes = blocks[i].lineBoxes
            )
        }
        return Pair(items, label)
    }

    /**
     * Gửi nhiều đoạn trong 1 request (ngăn cách bằng '\n'), rồi tách lại theo số dòng.
     * Nếu số dòng trả về không khớp -> dịch từng đoạn riêng. Lỗi mạng -> null.
     */
    private suspend fun translateBatchOnline(
        batch: List<String>,
        sourceLang: String,
        targetLang: String
    ): List<String>? {
        if (batch.size == 1) {
            val one = translateOnline(batch[0], sourceLang, targetLang) ?: return null
            return listOf(one)
        }
        val joined = batch.joinToString("\n")
        val response = withContext(Dispatchers.IO) {
            translateOnlineSingle(joined, sourceLang, targetLang)
        } ?: return null

        var parts = response.split("\n").map { it.trim() }
        if (parts.size != batch.size) parts = parts.filter { it.isNotEmpty() }
        if (parts.size == batch.size) return parts

        // lệch số dòng -> dịch riêng từng đoạn
        val out = ArrayList<String>(batch.size)
        for (t in batch) {
            val r = translateOnline(t, sourceLang, targetLang) ?: return null
            out.add(r)
        }
        return out
    }

    private suspend fun translateOffline(translator: Translator, text: String): String? =
        suspendCancellableCoroutine { cont ->
            translator.translate(text)
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }
}
