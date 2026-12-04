package com.example.fastpdfreader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

data class TranslatedLineItem(
    val boundingBox: Rect,
    val translatedText: String
)

data class RecentFile(
    val uri: String,
    val name: String,
    val time: Long
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF4CAF50),
                    secondary = Color(0xFF2196F3),
                    background = Color(0xFF0D0D0D),
                    surface = Color(0xFF1A1A1A)
                )
            ) {
                AppRoot()
            }
        }
    }
}

enum class Screen { Reader, Settings }

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pdf_prefs", Context.MODE_PRIVATE) }

    var currentScreen by remember { mutableStateOf(Screen.Reader) }
    var sourceLang by remember {
        mutableStateOf(prefs.getString("source_lang", TranslateLanguage.ENGLISH) ?: TranslateLanguage.ENGLISH)
    }
    var targetLang by remember {
        mutableStateOf(prefs.getString("target_lang", TranslateLanguage.VIETNAMESE) ?: TranslateLanguage.VIETNAMESE)
    }
    var enableOcr by remember { mutableStateOf(prefs.getBoolean("enable_ocr", true)) }
    var overlayMode by remember { mutableStateOf(prefs.getBoolean("overlay_mode", true)) }
    var fontSize by remember { mutableFloatStateOf(prefs.getFloat("font_size", 15f)) }
    var scrollSpeed by remember { mutableFloatStateOf(prefs.getFloat("scroll_speed", 2.5f)) }
    var preferOnline by remember { mutableStateOf(prefs.getBoolean("prefer_online", true)) }

    when (currentScreen) {
        Screen.Reader -> PdfTranslatorScreen(
            sourceLang = sourceLang,
            targetLang = targetLang,
            enableOcr = enableOcr,
            overlayMode = overlayMode,
            fontSize = fontSize,
            scrollSpeed = scrollSpeed,
            preferOnline = preferOnline,
            onOpenSettings = { currentScreen = Screen.Settings }
        )
        Screen.Settings -> SettingsScreen(
            sourceLang = sourceLang,
            targetLang = targetLang,
            enableOcr = enableOcr,
            overlayMode = overlayMode,
            fontSize = fontSize,
            scrollSpeed = scrollSpeed,
            preferOnline = preferOnline,
            onSourceLangChange = {
                sourceLang = it
                prefs.edit().putString("source_lang", it).apply()
            },
            onTargetLangChange = {
                targetLang = it
                prefs.edit().putString("target_lang", it).apply()
            },
            onEnableOcrChange = {
                enableOcr = it
                prefs.edit().putBoolean("enable_ocr", it).apply()
            },
            onOverlayModeChange = {
                overlayMode = it
                prefs.edit().putBoolean("overlay_mode", it).apply()
            },
            onFontSizeChange = {
                fontSize = it
                prefs.edit().putFloat("font_size", it).apply()
            },
            onScrollSpeedChange = {
                scrollSpeed = it
                prefs.edit().putFloat("scroll_speed", it).apply()
            },
            onPreferOnlineChange = {
                preferOnline = it
                prefs.edit().putBoolean("prefer_online", it).apply()
            },
            onBack = { currentScreen = Screen.Reader }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageDropdown(
    label: String,
    selectedCode: String,
    languages: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = languages.firstOrNull { it.first == selectedCode }?.second ?: selectedCode

    Text(label, color = Color(0xFFAAAAAA), fontSize = 14.sp)
    Spacer(modifier = Modifier.height(6.dp))
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF4CAF50),
                unfocusedBorderColor = Color(0xFF444444),
                focusedContainerColor = Color(0xFF1A1A1A),
                unfocusedContainerColor = Color(0xFF1A1A1A)
            ),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Color(0xFF1A1A1A))
        ) {
            languages.forEach { (code, name) ->
                DropdownMenuItem(
                    text = { Text(name, color = Color.White) },
                    onClick = {
                        onSelect(code)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun SettingsScreen(
    sourceLang: String,
    targetLang: String,
    enableOcr: Boolean,
    overlayMode: Boolean,
    fontSize: Float,
    scrollSpeed: Float,
    preferOnline: Boolean,
    onSourceLangChange: (String) -> Unit,
    onTargetLangChange: (String) -> Unit,
    onEnableOcrChange: (Boolean) -> Unit,
    onOverlayModeChange: (Boolean) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onScrollSpeedChange: (Float) -> Unit,
    onPreferOnlineChange: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val languages = listOf(
        TranslateLanguage.ENGLISH to "English",
        TranslateLanguage.VIETNAMESE to "Tiếng Việt",
        TranslateLanguage.CHINESE to "中文",
        TranslateLanguage.JAPANESE to "日本語",
        TranslateLanguage.KOREAN to "한국어",
        TranslateLanguage.FRENCH to "Français",
        TranslateLanguage.GERMAN to "Deutsch",
        TranslateLanguage.SPANISH to "Español",
        TranslateLanguage.RUSSIAN to "Русский",
        TranslateLanguage.THAI to "ไทย"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D0D0D))
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Cài đặt", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(16.dp))

        LanguageDropdown("Ngôn ngữ nguồn", sourceLang, languages, onSourceLangChange)
        Spacer(modifier = Modifier.height(16.dp))
        LanguageDropdown("Ngôn ngữ đích", targetLang, languages, onTargetLangChange)

        Spacer(modifier = Modifier.height(20.dp))
        HorizontalDivider(color = Color(0xFF333333))
        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth().clickable { onPreferOnlineChange(!preferOnline) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Ưu tiên Google Translate Online", color = Color.White)
                Text("Có mạng → Online (tốt hơn). Mất mạng → Offline tự động", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(
                checked = preferOnline,
                onCheckedChange = onPreferOnlineChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth().clickable { onEnableOcrChange(!enableOcr) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Bật OCR (trang scan)", color = Color.White)
                Text("Dùng khi PDF là ảnh scan", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(
                checked = enableOcr,
                onCheckedChange = onEnableOcrChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth().clickable { onOverlayModeChange(!overlayMode) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Chế độ Overlay", color = Color.White)
                Text("Hiện bản dịch đè lên từng đoạn", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(
                checked = overlayMode,
                onCheckedChange = onOverlayModeChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text("Cỡ chữ bảng dưới: ${fontSize.toInt()}sp", color = Color.White)
        Slider(
            value = fontSize,
            onValueChange = onFontSizeChange,
            valueRange = 12f..22f,
            colors = SliderDefaults.colors(thumbColor = Color(0xFF4CAF50), activeTrackColor = Color(0xFF4CAF50))
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text("Tốc độ lướt trang: ${String.format("%.1f", scrollSpeed)} trang/giây", color = Color.White)
        Slider(
            value = scrollSpeed,
            onValueChange = onScrollSpeedChange,
            valueRange = 1f..6f,
            steps = 9,
            colors = SliderDefaults.colors(thumbColor = Color(0xFF4CAF50), activeTrackColor = Color(0xFF4CAF50))
        )

        Spacer(modifier = Modifier.height(24.dp))
        Text(
            "• Có mạng + bật Online → dùng Google Translate (chất lượng cao)\n" +
                    "• Mất mạng → tự chuyển sang ML Kit Offline\n" +
                    "• Overlay đã gộp đoạn để dịch mượt hơn",
            color = Color(0xFF888888),
            fontSize = 13.sp,
            lineHeight = 18.sp
        )
    }
}

// ==================== NETWORK & ONLINE TRANSLATE ====================

private fun isNetworkAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

private suspend fun translateOnline(
    text: String,
    sourceLang: String,
    targetLang: String
): String? = withContext(Dispatchers.IO) {
    if (text.isBlank()) return@withContext null
    try {
        val maxChunk = 1800
        if (text.length <= maxChunk) {
            return@withContext translateOnlineSingle(text, sourceLang, targetLang)
        }
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = min(start + maxChunk, text.length)
            if (end < text.length) {
                val lastDot = text.lastIndexOf('.', end)
                val lastSpace = text.lastIndexOf(' ', end)
                if (lastDot > start + 200) end = lastDot + 1
                else if (lastSpace > start + 200) end = lastSpace + 1
            }
            chunks.add(text.substring(start, end).trim())
            start = end
        }
        val results = chunks.mapNotNull { translateOnlineSingle(it, sourceLang, targetLang) }
        if (results.size == chunks.size) results.joinToString(" ") else null
    } catch (e: Exception) {
        null
    }
}

private fun translateOnlineSingle(
    text: String,
    sourceLang: String,
    targetLang: String
): String? {
    try {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sourceLang&tl=$targetLang&dt=t&q=$encoded"
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")

        if (conn.responseCode != 200) return null

        val response = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        val outer = JSONArray(response)
        val translations = outer.getJSONArray(0)
        val sb = StringBuilder()
        for (i in 0 until translations.length()) {
            val part = translations.getJSONArray(i)
            if (part.length() > 0) {
                sb.append(part.getString(0))
            }
        }
        return sb.toString().trim().ifEmpty { null }
    } catch (e: Exception) {
        return null
    }
}

// ==================== TEXT EXTRACTION & GROUPING ====================

private suspend fun extractTextFromPdfPage(context: Context, uri: Uri, pageIndex: Int): String =
    withContext(Dispatchers.IO) {
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext ""
            inputStream.use { stream ->
                val document = PDDocument.load(stream)
                val stripper = PDFTextStripper().apply {
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }
                val text = stripper.getText(document)
                document.close()
                text.trim()
            }
        } catch (e: Exception) {
            ""
        }
    }

private suspend fun recognizeTextFromBitmap(bitmap: Bitmap): String =
    withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    cont.resume(result.text)
                }
                .addOnFailureListener {
                    cont.resume("")
                }
        }
    }

private suspend fun recognizeLinesFromBitmap(bitmap: Bitmap): List<Pair<Rect, String>> =
    withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    val lines = mutableListOf<Pair<Rect, String>>()
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            val box = line.boundingBox
                            if (box != null && line.text.isNotBlank()) {
                                lines.add(box to line.text)
                            }
                        }
                    }
                    cont.resume(lines)
                }
                .addOnFailureListener {
                    cont.resume(emptyList())
                }
        }
    }

/**
 * Gộp các dòng gần nhau thành đoạn để dịch có ngữ cảnh.
 * Nhưng vẫn giữ khá nhiều đoạn nhỏ để hiển thị đẹp.
 */
private fun groupLinesIntoParagraphs(
    rawLines: List<Pair<Rect, String>>,
    maxVerticalGapRatio: Float = 1.35f
): List<Pair<Rect, String>> {
    if (rawLines.isEmpty()) return emptyList()

    val sorted = rawLines.sortedWith(compareBy({ it.first.top }, { it.first.left }))

    val paragraphs = mutableListOf<Pair<Rect, String>>()
    var currentBox = sorted[0].first
    var currentText = sorted[0].second
    var avgHeight = currentBox.height().toFloat()

    for (i in 1 until sorted.size) {
        val (box, text) = sorted[i]
        val verticalGap = box.top - currentBox.bottom
        val threshold = avgHeight * maxVerticalGapRatio

        val horizontalOverlap = min(currentBox.right, box.right) - max(currentBox.left, box.left)
        val similarColumn = horizontalOverlap > min(currentBox.width(), box.width()) * 0.25f

        if (verticalGap >= 0 && verticalGap <= threshold && similarColumn) {
            currentBox = Rect(
                min(currentBox.left, box.left),
                min(currentBox.top, box.top),
                max(currentBox.right, box.right),
                max(currentBox.bottom, box.bottom)
            )
            currentText += " " + text
            avgHeight = (avgHeight + box.height()) / 2f
        } else {
            paragraphs.add(currentBox to currentText.trim())
            currentBox = box
            currentText = text
            avgHeight = box.height().toFloat()
        }
    }
    paragraphs.add(currentBox to currentText.trim())
    return paragraphs
}

private suspend fun translateWithFallback(
    text: String,
    translator: Translator?,
    sourceLang: String,
    targetLang: String,
    preferOnline: Boolean,
    context: Context
): String {
    if (text.isBlank()) return ""

    if (preferOnline && isNetworkAvailable(context)) {
        val online = translateOnline(text, sourceLang, targetLang)
        if (!online.isNullOrBlank()) return online
    }

    if (translator == null) return text
    return suspendCancellableCoroutine { cont ->
        translator.translate(text)
            .addOnSuccessListener { out ->
                if (cont.isActive) cont.resume(out)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(text)
            }
    }
}

private suspend fun translateLinePairs(
    rawLines: List<Pair<Rect, String>>,
    translator: Translator?,
    sourceLang: String,
    targetLang: String,
    preferOnline: Boolean,
    context: Context
): List<TranslatedLineItem> {
    val groups = groupLinesIntoParagraphs(rawLines)
    val result = mutableListOf<TranslatedLineItem>()

    for ((rect, text) in groups) {
        val clean = text.trim()
        if (clean.isEmpty()) continue
        val translated = translateWithFallback(clean, translator, sourceLang, targetLang, preferOnline, context)
        result.add(TranslatedLineItem(boundingBox = rect, translatedText = translated))
    }
    return result
}

// ==================== MAIN SCREEN ====================

@Composable
fun PdfTranslatorScreen(
    sourceLang: String,
    targetLang: String,
    enableOcr: Boolean,
    overlayMode: Boolean,
    fontSize: Float,
    scrollSpeed: Float,
    preferOnline: Boolean,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("pdf_prefs", Context.MODE_PRIVATE) }

    var translator by remember { mutableStateOf<Translator?>(null) }
    var isModelReady by remember { mutableStateOf(false) }
    var modelStatus by remember { mutableStateOf("Đang chuẩn bị model...") }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var currentPage by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sourceImageSize by remember { mutableStateOf(IntSize.Zero) }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var translatedLines by remember { mutableStateOf<List<TranslatedLineItem>>(emptyList()) }
    var statusNote by remember { mutableStateOf<String?>(null) }
    var isTranslating by remember { mutableStateOf(false) }
    var showTranslationPanel by remember { mutableStateOf(true) }

    var showPageJumpDialog by remember { mutableStateOf(false) }
    var pageInput by remember { mutableStateOf("") }
    var isScrubbing by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(0f) }

    var isHoldingPrev by remember { mutableStateOf(false) }
    var isHoldingNext by remember { mutableStateOf(false) }
    var showRecentDialog by remember { mutableStateOf(false) }
    var recentFiles by remember { mutableStateOf(loadRecentFiles(prefs)) }

    LaunchedEffect(currentPage) {
        if (!isScrubbing) sliderValue = currentPage.toFloat()
    }

    // Long press Prev
    LaunchedEffect(isHoldingPrev) {
        if (isHoldingPrev) {
            delay(280)
            while (isActive && isHoldingPrev) {
                if (currentPage > 0) {
                    currentPage--
                    translatedText = null
                    translatedLines = emptyList()
                    statusNote = null
                }
                delay((1000 / scrollSpeed).toLong().coerceAtLeast(80))
            }
        }
    }

    // Long press Next
    LaunchedEffect(isHoldingNext) {
        if (isHoldingNext) {
            delay(280)
            while (isActive && isHoldingNext) {
                if (currentPage < totalPages - 1) {
                    currentPage++
                    translatedText = null
                    translatedLines = emptyList()
                    statusNote = null
                }
                delay((1000 / scrollSpeed).toLong().coerceAtLeast(80))
            }
        }
    }

    LaunchedEffect(sourceLang, targetLang) {
        isModelReady = false
        modelStatus = "Đang tải model offline..."
        translator?.close()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLang)
            .setTargetLanguage(targetLang)
            .build()
        val t = Translation.getClient(options)
        translator = t
        t.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                isModelReady = true
                modelStatus = "Model sẵn sàng"
            }
            .addOnFailureListener {
                modelStatus = "Lỗi tải model"
                Toast.makeText(context, "Cần mạng để tải model lần đầu", Toast.LENGTH_LONG).show()
            }
    }

    LaunchedEffect(Unit) {
        val saved = prefs.getString("last_uri", null)
        if (saved != null) {
            try {
                val uri = Uri.parse(saved)
                pdfUri = uri
                currentPage = prefs.getInt("page_$uri", 0)
            } catch (_: Exception) {}
        }
    }

    fun renderPdfPageSync(uri: Uri, pageIndex: Int): Pair<Bitmap?, Int> {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
        pfd?.use { descriptor ->
            val renderer = PdfRenderer(descriptor)
            val count = renderer.pageCount
            val safeIndex = pageIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
            val page = renderer.openPage(safeIndex)
            val bitmap = Bitmap.createBitmap(
                (page.width * 2.0).toInt().coerceAtLeast(1),
                (page.height * 2.0).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            renderer.close()
            prefs.edit().putInt("page_$uri", safeIndex).apply()
            return Pair(bitmap, count)
        }
        return Pair(null, 0)
    }

    fun loadPage(uri: Uri, pageIndex: Int, onRendered: ((Bitmap) -> Unit)? = null) {
        scope.launch(Dispatchers.IO) {
            try {
                val (bitmap, count) = renderPdfPageSync(uri, pageIndex)
                val safeIndex = pageIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                withContext(Dispatchers.Main) {
                    totalPages = count
                    currentPage = safeIndex
                    pageBitmap = bitmap
                    sourceImageSize = if (bitmap != null) IntSize(bitmap.width, bitmap.height) else IntSize.Zero
                    if (bitmap != null) onRendered?.invoke(bitmap)
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Không mở được PDF", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun openPdf(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        val name = getFileName(context, uri) ?: "PDF"
        saveRecentFile(prefs, uri.toString(), name)
        recentFiles = loadRecentFiles(prefs)
        prefs.edit().putString("last_uri", uri.toString()).apply()
        pdfUri = uri
        currentPage = prefs.getInt("page_$uri", 0)
        translatedText = null
        translatedLines = emptyList()
        statusNote = null
        showRecentDialog = false
    }

    fun translateGivenPage(uri: Uri, pageIndex: Int, bitmapHint: Bitmap? = null) {
        if (!isModelReady && !preferOnline) {
            Toast.makeText(context, modelStatus, Toast.LENGTH_SHORT).show()
            return
        }
        isTranslating = true
        statusNote = "Đang đọc chữ..."
        showTranslationPanel = true

        scope.launch(Dispatchers.IO) {
            try {
                val bmp = bitmapHint ?: pageBitmap ?: renderPdfPageSync(uri, pageIndex).first
                if (bmp != null) {
                    withContext(Dispatchers.Main) {
                        sourceImageSize = IntSize(bmp.width, bmp.height)
                    }
                }

                if (overlayMode) {
                    if (bmp == null) {
                        withContext(Dispatchers.Main) {
                            statusNote = null
                            translatedLines = emptyList()
                            translatedText = "Không đọc được trang"
                            isTranslating = false
                        }
                        return@launch
                    }

                    withContext(Dispatchers.Main) { statusNote = "Đang OCR + dịch..." }
                    val rawLines = recognizeLinesFromBitmap(bmp)

                    if (rawLines.isEmpty()) {
                        withContext(Dispatchers.Main) {
                            statusNote = null
                            translatedLines = emptyList()
                            translatedText = "Không nhận diện được chữ"
                            isTranslating = false
                        }
                        return@launch
                    }

                    val items = translateLinePairs(
                        rawLines, translator, sourceLang, targetLang, preferOnline, context
                    )
                    withContext(Dispatchers.Main) {
                        statusNote = if (preferOnline && isNetworkAvailable(context)) "Online" else "Offline"
                        translatedLines = items
                        translatedText = items.joinToString("\n") { it.translatedText }
                        isTranslating = false
                    }
                } else {
                    var textToTranslate = extractTextFromPdfPage(context, uri, pageIndex)
                    var sourceMode = "Text PDF"

                    if (textToTranslate.isBlank() && enableOcr && bmp != null) {
                        withContext(Dispatchers.Main) { statusNote = "OCR..." }
                        textToTranslate = recognizeTextFromBitmap(bmp)
                        sourceMode = "OCR"
                    }

                    if (textToTranslate.isBlank()) {
                        withContext(Dispatchers.Main) {
                            statusNote = null
                            translatedLines = emptyList()
                            translatedText = "Không nhận diện được chữ"
                            isTranslating = false
                        }
                        return@launch
                    }

                    withContext(Dispatchers.Main) {
                        statusNote = if (preferOnline && isNetworkAvailable(context))
                            "Đang dịch Online..." else "Đang dịch Offline..."
                    }

                    val result = translateWithFallback(
                        textToTranslate, translator, sourceLang, targetLang, preferOnline, context
                    )
                    withContext(Dispatchers.Main) {
                        statusNote = if (preferOnline && isNetworkAvailable(context))
                            "Online + $sourceMode" else "Offline + $sourceMode"
                        translatedLines = emptyList()
                        translatedText = result
                        isTranslating = false
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusNote = null
                    translatedLines = emptyList()
                    translatedText = "Lỗi: ${e.localizedMessage}"
                    isTranslating = false
                }
            }
        }
    }

    LaunchedEffect(pdfUri, currentPage) {
        if (!isScrubbing) {
            pdfUri?.let { loadPage(it, currentPage) }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { openPdf(it) }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0D0D0D))) {

        // PDF Page
        if (pageBitmap != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(bottom = 76.dp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            val maxX = (size.width * (scale - 1)) / 2
                            val maxY = (size.height * (scale - 1)) / 2
                            offset = Offset(
                                x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                            )
                        }
                    }
            ) {
                Image(
                    bitmap = pageBitmap!!.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Chưa chọn file PDF", color = Color.White, fontSize = 18.sp)
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { filePicker.launch(arrayOf("application/pdf")) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                ) {
                    Text("Mở PDF")
                }
            }
        }

        // ===== TOP BAR =====
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .background(Color(0xCC000000))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // ← BẤM VÀO ĐÂY ĐỂ NHẢY TRANG
            Text(
                text = if (totalPages > 0) "Trang ${currentPage + 1} / $totalPages" else "Fast PDF Translator",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable {
                        if (totalPages > 0) {
                            pageInput = (currentPage + 1).toString()
                            showPageJumpDialog = true
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            )
            Row {
                IconButton(onClick = { showRecentDialog = true }) {
                    Icon(Icons.Default.History, contentDescription = "Lịch sử", tint = Color.White)
                }
                IconButton(onClick = { filePicker.launch(arrayOf("application/pdf")) }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Mở file", tint = Color.White)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Cài đặt", tint = Color.White)
                }
            }
        }

        // ===== SLIDER + HIỆN SỐ TRANG KHI KÉO =====
        if (totalPages > 1) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Hiện số trang khi đang kéo
                if (isScrubbing) {
                    Text(
                        text = "Trang ${sliderValue.toInt() + 1} / $totalPages",
                        color = Color(0xFF81C784),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                Slider(
                    value = sliderValue,
                    onValueChange = {
                        isScrubbing = true
                        sliderValue = it
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        val target = sliderValue.toInt().coerceIn(0, totalPages - 1)
                        if (target != currentPage) {
                            currentPage = target
                            translatedText = null
                            translatedLines = emptyList()
                            statusNote = null
                        }
                    },
                    valueRange = 0f..(totalPages - 1).coerceAtLeast(0).toFloat(),
                    steps = (totalPages - 2).coerceAtLeast(0),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF4CAF50),
                        activeTrackColor = Color(0xFF4CAF50),
                        inactiveTrackColor = Color(0xFF444444)
                    )
                )
            }
        }

        // ===== OVERLAY =====
        if (overlayMode && pageBitmap != null) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(bottom = 76.dp)
            ) {
                val density = LocalDensity.current
                val containerWidth = constraints.maxWidth.toFloat()
                val containerHeight = constraints.maxHeight.toFloat()

                val imgW = if (sourceImageSize.width > 0) sourceImageSize.width.toFloat() else containerWidth
                val imgH = if (sourceImageSize.height > 0) sourceImageSize.height.toFloat() else containerHeight
                val fitScale = minOf(containerWidth / imgW, containerHeight / imgH)

                val offsetX = (containerWidth - imgW * fitScale) / 2f
                val offsetY = (containerHeight - imgH * fitScale) / 2f

                if (isTranslating) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFF81C784))
                    }
                } else if (translatedLines.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    ) {
                        translatedLines.forEach { item ->
                            val rect = item.boundingBox

                            val leftPx = rect.left * fitScale + offsetX
                            val topPx = rect.top * fitScale + offsetY
                            val widthPx = rect.width() * fitScale
                            val heightPx = rect.height() * fitScale

                            val leftDp = with(density) { leftPx.toDp() }
                            val topDp = with(density) { topPx.toDp() }
                            val widthDp = with(density) { widthPx.toDp() }
                            val heightDp = with(density) { heightPx.toDp() }

                            // Font size dựa theo chiều cao gốc
                            val autoFontSize = with(density) {
                                (heightPx * 0.68f).coerceIn(12f, 18f).toSp()
                            }

                            Box(
                                modifier = Modifier
                                    .offset(x = leftDp, y = topDp)
                                    .width(widthDp.coerceAtLeast(24.dp))
                                    .heightIn(min = heightDp.coerceAtLeast(18.dp))
                                    .background(
                                        color = Color(0xE6101010),
                                        shape = RoundedCornerShape(3.dp)
                                    )
                                    .padding(horizontal = 5.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = item.translatedText,
                                    color = Color(0xFFF5F5F5),
                                    fontSize = autoFontSize,
                                    lineHeight = (autoFontSize.value * 1.28f).sp,
                                    maxLines = 12,               // cho phép nhiều dòng
                                    overflow = TextOverflow.Clip  // không dùng Ellipsis nữa
                                )
                            }
                        }
                    }

                    // ===== NÚT X ĐƯA XUỐNG DƯỚI THANH SLIDER =====
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 108.dp, end = 14.dp)   // ← đã hạ xuống
                            .size(38.dp)
                            .background(Color(0xCC1A1A1A), CircleShape)
                            .clickable {
                                translatedLines = emptyList()
                                translatedText = null
                                showTranslationPanel = false
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Đóng",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        } else if (!overlayMode && (translatedText != null || isTranslating)) {
            // Panel dưới (không overlay)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.42f)
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 6.dp, end = 6.dp, bottom = 74.dp),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                color = Color(0xF01A1A1A),
                shadowElevation = 12.dp
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "Bản dịch trang ${currentPage + 1}",
                                color = Color(0xFF81C784),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            if (statusNote != null) {
                                Text(statusNote!!, color = Color(0xFFB0BEC5), fontSize = 11.sp)
                            }
                        }
                        IconButton(onClick = {
                            translatedText = null
                            translatedLines = emptyList()
                            showTranslationPanel = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = Color(0xFFEF5350))
                        }
                    }
                    HorizontalDivider(color = Color(0xFF333333), modifier = Modifier.padding(vertical = 6.dp))

                    if (isTranslating) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color(0xFF81C784))
                        }
                    } else {
                        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text(
                                text = translatedText ?: "",
                                color = Color(0xFFF5F5F5),
                                fontSize = fontSize.sp,
                                lineHeight = (fontSize * 1.45f).sp
                            )
                        }
                    }
                }
            }
        }

        // ===== BOTTOM BAR =====
        if (pdfUri != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121212))
                    .navigationBarsPadding()
                    .height(68.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Prev
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(52.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isHoldingPrev = true
                                    tryAwaitRelease()
                                    isHoldingPrev = false
                                },
                                onTap = {
                                    if (currentPage > 0) {
                                        currentPage--
                                        translatedText = null
                                        translatedLines = emptyList()
                                        statusNote = null
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF2A2A2A),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.NavigateBefore, null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                Button(
                    onClick = {
                        pdfUri?.let { uri ->
                            pageBitmap?.let { bmp ->
                                translateGivenPage(uri, currentPage, bmp)
                            } ?: loadPage(uri, currentPage) { bmp ->
                                translateGivenPage(uri, currentPage, bmp)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    shape = RoundedCornerShape(10.dp),
                    enabled = !isTranslating
                ) {
                    Text(if (isTranslating) "Đang dịch..." else "Dịch trang", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        pdfUri?.let { uri ->
                            if (currentPage < totalPages - 1) {
                                val next = currentPage + 1
                                currentPage = next
                                translatedText = null
                                translatedLines = emptyList()
                                statusNote = null
                                loadPage(uri, next) { bmp ->
                                    translateGivenPage(uri, next, bmp)
                                }
                            } else {
                                Toast.makeText(context, "Đã hết trang!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.weight(1.2f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                    shape = RoundedCornerShape(10.dp),
                    enabled = !isTranslating
                ) {
                    Text("Trang sau + Dịch", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                // Next
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(52.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isHoldingNext = true
                                    tryAwaitRelease()
                                    isHoldingNext = false
                                },
                                onTap = {
                                    if (currentPage < totalPages - 1) {
                                        currentPage++
                                        translatedText = null
                                        translatedLines = emptyList()
                                        statusNote = null
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF2A2A2A),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.NavigateNext, null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }

        // Recent dialog
        if (showRecentDialog) {
            AlertDialog(
                onDismissRequest = { showRecentDialog = false },
                title = { Text("Lịch sử file", color = Color.White) },
                text = {
                    if (recentFiles.isEmpty()) {
                        Text("Chưa có file nào", color = Color(0xFFAAAAAA))
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                            items(recentFiles) { file ->
                                Text(
                                    text = file.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            try {
                                                openPdf(Uri.parse(file.uri))
                                            } catch (_: Exception) {
                                                Toast.makeText(context, "Không mở được", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .padding(vertical = 10.dp)
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showRecentDialog = false }) {
                        Text("Đóng", color = Color(0xFF4CAF50))
                    }
                },
                containerColor = Color(0xFF1A1A1A)
            )
        }

        // Page jump dialog
        if (showPageJumpDialog) {
            AlertDialog(
                onDismissRequest = { showPageJumpDialog = false },
                title = { Text("Nhảy đến trang", color = Color.White) },
                text = {
                    OutlinedTextField(
                        value = pageInput,
                        onValueChange = { pageInput = it.filter { c -> c.isDigit() } },
                        label = { Text("Số trang (1-$totalPages)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF4CAF50),
                            unfocusedBorderColor = Color(0xFF666666)
                        )
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val page = pageInput.toIntOrNull()
                        if (page != null && page in 1..totalPages) {
                            currentPage = page - 1
                            translatedText = null
                            translatedLines = emptyList()
                            statusNote = null
                        }
                        showPageJumpDialog = false
                        pageInput = ""
                    }) {
                        Text("Đi", color = Color(0xFF4CAF50))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showPageJumpDialog = false }) {
                        Text("Hủy", color = Color(0xFFAAAAAA))
                    }
                },
                containerColor = Color(0xFF1A1A1A)
            )
        }
    }
}

// ==================== HELPERS ====================

private fun getFileName(context: Context, uri: Uri): String? {
    var name: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = cursor.getString(idx)
            }
        }
    }
    if (name == null) name = uri.lastPathSegment
    return name
}

private fun loadRecentFiles(prefs: android.content.SharedPreferences): List<RecentFile> {
    val json = prefs.getString("recent_files", "[]") ?: "[]"
    return try {
        val arr = JSONArray(json)
        val list = mutableListOf<RecentFile>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(
                RecentFile(
                    uri = obj.getString("uri"),
                    name = obj.getString("name"),
                    time = obj.getLong("time")
                )
            )
        }
        list.sortedByDescending { it.time }.take(15)
    } catch (e: Exception) {
        emptyList()
    }
}

private fun saveRecentFile(prefs: android.content.SharedPreferences, uri: String, name: String) {
    val current = loadRecentFiles(prefs).toMutableList()
    current.removeAll { it.uri == uri }
    current.add(0, RecentFile(uri, name, System.currentTimeMillis()))
    val trimmed = current.take(15)
    val arr = JSONArray()
    trimmed.forEach {
        val obj = JSONObject()
        obj.put("uri", it.uri)
        obj.put("name", it.name)
        obj.put("time", it.time)
        arr.put(obj)
    }
    prefs.edit().putString("recent_files", arr.toString()).apply()
}
