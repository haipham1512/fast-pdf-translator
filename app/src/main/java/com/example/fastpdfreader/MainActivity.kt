package com.example.fastpdfreader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
    var currentScreen by remember { mutableStateOf(Screen.Reader) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pdf_prefs", Context.MODE_PRIVATE) }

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

    when (currentScreen) {
        Screen.Reader -> PdfTranslatorScreen(
            sourceLang = sourceLang,
            targetLang = targetLang,
            enableOcr = enableOcr,
            overlayMode = overlayMode,
            fontSize = fontSize,
            scrollSpeed = scrollSpeed,
            onOpenSettings = { currentScreen = Screen.Settings }
        )
        Screen.Settings -> SettingsScreen(
            sourceLang = sourceLang,
            targetLang = targetLang,
            enableOcr = enableOcr,
            overlayMode = overlayMode,
            fontSize = fontSize,
            scrollSpeed = scrollSpeed,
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
            containerColor = Color(0xFF1E1E1E)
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
    onSourceLangChange: (String) -> Unit,
    onTargetLangChange: (String) -> Unit,
    onEnableOcrChange: (Boolean) -> Unit,
    onOverlayModeChange: (Boolean) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onScrollSpeedChange: (Float) -> Unit,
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
            modifier = Modifier.fillMaxWidth().clickable { onEnableOcrChange(!enableOcr) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Bật OCR (trang scan)", color = Color.White)
                Text("Nhận diện chữ khi PDF không có text", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(checked = enableOcr, onCheckedChange = onEnableOcrChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50)))
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth().clickable { onOverlayModeChange(!overlayMode) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Chế độ Overlay", color = Color.White)
                Text("Hiện bản dịch đè lên từng dòng", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(checked = overlayMode, onCheckedChange = onOverlayModeChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50)))
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text("Cỡ chữ bảng dưới: ${fontSize.toInt()}sp", color = Color.White)
        Slider(value = fontSize, onValueChange = onFontSizeChange, valueRange = 12f..22f,
            colors = SliderDefaults.colors(thumbColor = Color(0xFF4CAF50), activeTrackColor = Color(0xFF4CAF50)))

        Spacer(modifier = Modifier.height(20.dp))
        Text("Tốc độ lướt trang: ${String.format("%.1f", scrollSpeed)} trang/giây", color = Color.White)
        Slider(value = scrollSpeed, onValueChange = onScrollSpeedChange, valueRange = 1f..6f, steps = 9,
            colors = SliderDefaults.colors(thumbColor = Color(0xFF4CAF50), activeTrackColor = Color(0xFF4CAF50)))

        Spacer(modifier = Modifier.height(24.dp))
    }
}

// ===== Recent Files helpers =====
private fun loadRecentFiles(prefs: android.content.SharedPreferences): List<RecentFile> {
    val json = prefs.getString("recent_files", "[]") ?: "[]"
    return try {
        val arr = JSONArray(json)
        val list = mutableListOf<RecentFile>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(RecentFile(obj.getString("uri"), obj.getString("name"), obj.getLong("time")))
        }
        list.sortedByDescending { it.time }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveRecentFile(prefs: android.content.SharedPreferences, uri: String, name: String) {
    val list = loadRecentFiles(prefs).toMutableList()
    list.removeAll { it.uri == uri }
    list.add(0, RecentFile(uri, name, System.currentTimeMillis()))
    val limited = list.take(15)
    val arr = JSONArray()
    limited.forEach {
        val obj = JSONObject()
        obj.put("uri", it.uri)
        obj.put("name", it.name)
        obj.put("time", it.time)
        arr.put(obj)
    }
    prefs.edit().putString("recent_files", arr.toString()).apply()
}

private fun getFileName(context: Context, uri: Uri): String {
    var name = "PDF"
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(idx) ?: "PDF"
            }
        }
    } catch (_: Exception) {}
    return name
}

private suspend fun extractTextFromPdfPage(context: Context, uri: Uri, pageIndex: Int): String =
    withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val document = PDDocument.load(inputStream)
                val stripper = PDFTextStripper().apply {
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }
                val text = stripper.getText(document)
                    .replace("-\n", "")
                    .replace("\n", " ")
                    .replace("\\s+".toRegex(), " ")
                    .trim()
                document.close()
                text
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

private suspend fun recognizeTextFromBitmap(bitmap: Bitmap): String =
    suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val cleaned = visionText.text
                    .replace("-\n", "")
                    .replace("\n", " ")
                    .replace("\\s+".toRegex(), " ")
                    .trim()
                recognizer.close()
                if (cont.isActive) cont.resume(cleaned)
            }
            .addOnFailureListener { e ->
                recognizer.close()
                if (cont.isActive) cont.resumeWithException(e)
            }
    }

private suspend fun recognizeLinesFromBitmap(bitmap: Bitmap): List<Pair<Rect, String>> =
    suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val pairs = mutableListOf<Pair<Rect, String>>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox
                        val txt = line.text.trim()
                        if (box != null && txt.isNotEmpty()) {
                            pairs.add(box to txt)
                        }
                    }
                }
                pairs.sortBy { it.first.top }
                recognizer.close()
                if (cont.isActive) cont.resume(pairs)
            }
            .addOnFailureListener { e ->
                recognizer.close()
                if (cont.isActive) cont.resumeWithException(e)
            }
    }

private suspend fun translateLinePairs(
    translator: Translator,
    rawLines: List<Pair<Rect, String>>
): List<TranslatedLineItem> {
    val result = mutableListOf<TranslatedLineItem>()
    for ((rect, lineText) in rawLines) {
        val clean = lineText.trim()
        if (clean.isEmpty()) continue

        val translated = suspendCancellableCoroutine<String> { cont ->
            translator.translate(clean)
                .addOnSuccessListener { out ->
                    if (cont.isActive) cont.resume(out)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(clean)
                }
        }
        result.add(TranslatedLineItem(boundingBox = rect, translatedText = translated))
    }
    return result
}

@Composable
fun PdfTranslatorScreen(
    sourceLang: String,
    targetLang: String,
    enableOcr: Boolean,
    overlayMode: Boolean,
    fontSize: Float,
    scrollSpeed: Float,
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
            while (isActive && isHoldingPrev) {
                if (currentPage > 0) {
                    currentPage--
                    translatedText = null
                    translatedLines = emptyList()
                    statusNote = null
                }
                delay((1000 / scrollSpeed).toLong().coerceAtLeast(100))
            }
        }
    }

    // Long press Next
    LaunchedEffect(isHoldingNext) {
        if (isHoldingNext) {
            while (isActive && isHoldingNext) {
                if (currentPage < totalPages - 1) {
                    currentPage++
                    translatedText = null
                    translatedLines = emptyList()
                    statusNote = null
                }
                delay((1000 / scrollSpeed).toLong().coerceAtLeast(100))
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
                modelStatus = "Lỗi tải model. Cần mạng lần đầu."
                Toast.makeText(context, "Cần mạng để tải gói ngôn ngữ lần đầu", Toast.LENGTH_LONG).show()
            }
    }

    LaunchedEffect(Unit) {
        val savedUriString = prefs.getString("last_uri", null)
        if (savedUriString != null) {
            try {
                val uri = Uri.parse(savedUriString)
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
                    Toast.makeText(context, "Không thể mở file PDF này", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun openPdf(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        val name = getFileName(context, uri)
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
        if (!isModelReady || translator == null) {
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
                            translatedText = "Không thể đọc trang này."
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
                            translatedText = "Không nhận diện được chữ."
                            isTranslating = false
                        }
                        return@launch
                    }

                    val items = translateLinePairs(translator!!, rawLines)
                    withContext(Dispatchers.Main) {
                        statusNote = "Nguồn: OCR"
                        translatedLines = items
                        translatedText = items.joinToString("\n") { it.translatedText }
                        isTranslating = false
                    }
                } else {
                    var textToTranslate = extractTextFromPdfPage(context, uri, pageIndex)
                    var sourceMode = "Text PDF"

                    if (textToTranslate.isBlank() && enableOcr && bmp != null) {
                        withContext(Dispatchers.Main) { statusNote = "Trang scan - Đang OCR..." }
                        textToTranslate = recognizeTextFromBitmap(bmp)
                        sourceMode = "OCR"
                    }

                    if (textToTranslate.isBlank()) {
                        withContext(Dispatchers.Main) {
                            statusNote = null
                            translatedLines = emptyList()
                            translatedText = "Không nhận diện được chữ."
                            isTranslating = false
                        }
                        return@launch
                    }

                    withContext(Dispatchers.Main) { statusNote = "Đang dịch ($sourceMode)..." }
                    translator!!.translate(textToTranslate)
                        .addOnSuccessListener { result ->
                            statusNote = "Nguồn: $sourceMode"
                            translatedLines = emptyList()
                            translatedText = result
                            isTranslating = false
                        }
                        .addOnFailureListener {
                            statusNote = null
                            translatedLines = emptyList()
                            translatedText = "Lỗi dịch: ${it.localizedMessage}"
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
                    contentDescription = "PDF Page",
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                ) {
                    Text("Chọn file PDF")
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = { showRecentDialog = true }) {
                    Text("Xem lịch sử file", color = Color(0xFF81C784))
                }
            }
        }

        // ===== TOP BAR =====
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.75f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (pdfUri != null) {
                Text(
                    text = "Trang ${currentPage + 1} / $totalPages",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clickable {
                            pageInput = (currentPage + 1).toString()
                            showPageJumpDialog = true
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            } else {
                Text("Fast PDF Translator", color = Color.White, fontWeight = FontWeight.Bold)
            }

            Row {
                if (scale > 1.01f) {
                    IconButton(onClick = {
                        scale = 1f
                        offset = Offset.Zero
                    }) {
                        Icon(Icons.Default.ZoomOutMap, contentDescription = null, tint = Color.White)
                    }
                }
                IconButton(onClick = { showRecentDialog = true }) {
                    Icon(Icons.Default.History, contentDescription = "Lịch sử", tint = Color.White)
                }
                IconButton(onClick = { filePicker.launch(arrayOf("application/pdf")) }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = Color.White)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = null, tint = Color.White)
                }
            }
        }

        // ===== SLIDER =====
        if (pdfUri != null && totalPages > 1) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isScrubbing) {
                    Text(
                        text = "Trang ${sliderValue.toInt() + 1} / $totalPages",
                        color = Color(0xFF81C784),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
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

        // ===== RECENT FILES DIALOG =====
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
                                                Toast.makeText(context, "Không mở được file này", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .padding(vertical = 12.dp)
                                )
                                HorizontalDivider(color = Color(0xFF333333))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showRecentDialog = false }) {
                        Text("Đóng", color = Color(0xFF4CAF50))
                    }
                },
                containerColor = Color(0xFF1E1E1E)
            )
        }

        // ===== PAGE JUMP DIALOG =====
        if (showPageJumpDialog) {
            AlertDialog(
                onDismissRequest = { showPageJumpDialog = false },
                title = { Text("Nhảy tới trang", color = Color.White) },
                text = {
                    OutlinedTextField(
                        value = pageInput,
                        onValueChange = { pageInput = it.filter { c -> c.isDigit() } },
                        label = { Text("Số trang (1 – $totalPages)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF4CAF50),
                            unfocusedBorderColor = Color(0xFF555555),
                            focusedLabelColor = Color(0xFF81C784),
                            unfocusedLabelColor = Color(0xFFAAAAAA),
                            cursorColor = Color(0xFF4CAF50),
                            focusedContainerColor = Color(0xFF1A1A1A),
                            unfocusedContainerColor = Color(0xFF1A1A1A)
                        )
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val target = pageInput.toIntOrNull()?.coerceIn(1, totalPages) ?: return@TextButton
                        currentPage = target - 1
                        translatedText = null
                        translatedLines = emptyList()
                        statusNote = null
                        showPageJumpDialog = false
                    }) {
                        Text("Đi tới", color = Color(0xFF4CAF50))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showPageJumpDialog = false }) {
                        Text("Hủy", color = Color(0xFFAAAAAA))
                    }
                },
                containerColor = Color(0xFF1E1E1E)
            )
        }

        // ===== OVERLAY / PANEL =====
        if (showTranslationPanel && (translatedLines.isNotEmpty() || translatedText != null || isTranslating)) {
            if (overlayMode) {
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

                                // === KHUNG SÁT CHỮ HƠN NHIỀU ===
                                val autoFontSize = with(density) {
                                    (heightPx * 0.85f).coerceIn(13f, 18f).toSp()
                                }

                                Box(
                                    modifier = Modifier
                                        .offset(x = leftDp, y = topDp)
                                        .width(widthDp)
                                        .height(heightDp.coerceAtLeast(16.dp))
                                        .background(
                                            color = Color(0xF20A0A0A),
                                            shape = RoundedCornerShape(2.dp)
                                        )
                                        .padding(horizontal = 2.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = item.translatedText,
                                        color = Color.White,
                                        fontSize = autoFontSize,
                                        maxLines = 1,               // không xuống dòng
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = autoFontSize
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                translatedLines = emptyList()
                                translatedText = null
                                showTranslationPanel = false
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 100.dp, end = 14.dp)
                                .size(40.dp)
                                .background(Color(0xDD1A1A1A), CircleShape)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            } else {
                val displayText = translatedText ?: translatedLines.joinToString("\n") { it.translatedText }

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
                                Text("Bản dịch trang ${currentPage + 1}", color = Color(0xFF81C784), fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
                                    text = displayText,
                                    color = Color(0xFFF5F5F5),
                                    fontSize = fontSize.sp,
                                    lineHeight = (fontSize * 1.45f).sp
                                )
                            }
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
                // Prev button + long press
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isHoldingPrev = true
                                    tryAwaitRelease()
                                    isHoldingPrev = false
                                }
                            )
                        }
                ) {
                    OutlinedButton(
                        onClick = {
                            if (currentPage > 0) {
                                currentPage--
                                translatedText = null
                                translatedLines = emptyList()
                                statusNote = null
                            }
                        },
                        modifier = Modifier.fillMaxHeight(),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.NavigateBefore, contentDescription = null, tint = Color.White)
                    }
                }

                Button(
                    onClick = { pdfUri?.let { translateGivenPage(it, currentPage, pageBitmap) } },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Dịch trang", fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Trang sau + Dịch", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                // Next button + long press
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isHoldingNext = true
                                    tryAwaitRelease()
                                    isHoldingNext = false
                                }
                            )
                        }
                ) {
                    OutlinedButton(
                        onClick = {
                            if (currentPage < totalPages - 1) {
                                currentPage++
                                translatedText = null
                                translatedLines = emptyList()
                                statusNote = null
                            }
                        },
                        modifier = Modifier.fillMaxHeight(),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.NavigateNext, contentDescription = null, tint = Color.White)
                    }
                }
            }
        }
    }
}
