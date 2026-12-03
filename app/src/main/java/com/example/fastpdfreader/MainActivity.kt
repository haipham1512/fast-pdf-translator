package com.example.fastpdfreader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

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

    // Settings state
    var sourceLang by remember { mutableStateOf(prefs.getString("source_lang", TranslateLanguage.ENGLISH) ?: TranslateLanguage.ENGLISH) }
    var targetLang by remember { mutableStateOf(prefs.getString("target_lang", TranslateLanguage.VIETNAMESE) ?: TranslateLanguage.VIETNAMESE) }
    var enableOcr by remember { mutableStateOf(prefs.getBoolean("enable_ocr", true)) }
    var overlayMode by remember { mutableStateOf(prefs.getBoolean("overlay_mode", true)) }
    var fontSize by remember { mutableFloatStateOf(prefs.getFloat("font_size", 15f)) }

    when (currentScreen) {
        Screen.Reader -> PdfTranslatorScreen(
            sourceLang = sourceLang,
            targetLang = targetLang,
            enableOcr = enableOcr,
            overlayMode = overlayMode,
            fontSize = fontSize,
            onOpenSettings = { currentScreen = Screen.Settings }
        )
        Screen.Settings -> SettingsScreen(
            sourceLang = sourceLang,
            targetLang = targetLang,
            enableOcr = enableOcr,
            overlayMode = overlayMode,
            fontSize = fontSize,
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
            onBack = { currentScreen = Screen.Reader }
        )
    }
}

@Composable
fun SettingsScreen(
    sourceLang: String,
    targetLang: String,
    enableOcr: Boolean,
    overlayMode: Boolean,
    fontSize: Float,
    onSourceLangChange: (String) -> Unit,
    onTargetLangChange: (String) -> Unit,
    onEnableOcrChange: (Boolean) -> Unit,
    onOverlayModeChange: (Boolean) -> Unit,
    onFontSizeChange: (Float) -> Unit,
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
            .padding(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                "Cài đặt",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text("Ngôn ngữ nguồn", color = Color(0xFFAAAAAA), fontSize = 14.sp)
        Spacer(modifier = Modifier.height(8.dp))
        languages.forEach { (code, name) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = sourceLang == code,
                    onClick = { onSourceLangChange(code) },
                    colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF4CAF50))
                )
                Text(name, color = Color.White, modifier = Modifier.padding(start = 8.dp))
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        HorizontalDivider(color = Color(0xFF333333))
        Spacer(modifier = Modifier.height(20.dp))

        Text("Ngôn ngữ đích", color = Color(0xFFAAAAAA), fontSize = 14.sp)
        Spacer(modifier = Modifier.height(8.dp))
        languages.forEach { (code, name) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = targetLang == code,
                    onClick = { onTargetLangChange(code) },
                    colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF4CAF50))
                )
                Text(name, color = Color.White, modifier = Modifier.padding(start = 8.dp))
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        HorizontalDivider(color = Color(0xFF333333))
        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Bật OCR (trang scan)", color = Color.White)
                Text("Nhận diện chữ khi PDF không có text", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(
                checked = enableOcr,
                onCheckedChange = onEnableOcrChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Chế độ Overlay", color = Color.White)
                Text("Hiện bản dịch đè lên trang", color = Color(0xFF888888), fontSize = 12.sp)
            }
            Switch(
                checked = overlayMode,
                onCheckedChange = onOverlayModeChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF4CAF50))
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text("Cỡ chữ bản dịch: ${fontSize.toInt()}sp", color = Color.White)
        Slider(
            value = fontSize,
            onValueChange = onFontSizeChange,
            valueRange = 12f..22f,
            colors = SliderDefaults.colors(thumbColor = Color(0xFF4CAF50), activeTrackColor = Color(0xFF4CAF50))
        )

        Spacer(modifier = Modifier.height(24.dp))
        Text(
            "Lưu ý: Lần đầu chọn cặp ngôn ngữ mới, app sẽ tải model offline (cần mạng).",
            color = Color(0xFF888888),
            fontSize = 12.sp
        )
    }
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
        } catch (e: Exception) {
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

@Composable
fun PdfTranslatorScreen(
    sourceLang: String,
    targetLang: String,
    enableOcr: Boolean,
    overlayMode: Boolean,
    fontSize: Float,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("pdf_prefs", Context.MODE_PRIVATE) }

    var translator by remember { mutableStateOf<Translator?>(null) }
    var isModelReady by remember { mutableStateOf(false) }
    var modelStatus by remember { mutableStateOf("Đang chuẩn bị model...") }

    // Zoom state - persists across pages
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var currentPage by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var statusNote by remember { mutableStateOf<String?>(null) }
    var isTranslating by remember { mutableStateOf(false) }
    var showTranslationPanel by remember { mutableStateOf(true) }

    // Load translator when language changes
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
        val conditions = DownloadConditions.Builder().build()
        t.downloadModelIfNeeded(conditions)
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
        val pfd: ParcelFileDescriptor? = context.contentResolver.openFileDescriptor(uri, "r")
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
                    if (bitmap != null) onRendered?.invoke(bitmap)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Không thể mở file PDF này", Toast.LENGTH_SHORT).show()
                }
            }
        }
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
                var textToTranslate = extractTextFromPdfPage(context, uri, pageIndex)
                var sourceMode = "Text PDF"

                if (textToTranslate.isBlank() && enableOcr) {
                    withContext(Dispatchers.Main) { statusNote = "Trang scan - Đang OCR..." }
                    val bmp = bitmapHint ?: pageBitmap ?: renderPdfPageSync(uri, pageIndex).first
                    if (bmp != null) {
                        textToTranslate = recognizeTextFromBitmap(bmp)
                        sourceMode = "OCR"
                    }
                }

                if (textToTranslate.isBlank()) {
                    withContext(Dispatchers.Main) {
                        statusNote = null
                        translatedText = "Không nhận diện được chữ trên trang này."
                        isTranslating = false
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) { statusNote = "Đang dịch ($sourceMode)..." }

                translator!!.translate(textToTranslate)
                    .addOnSuccessListener { result ->
                        statusNote = "Nguồn: $sourceMode"
                        translatedText = result
                        isTranslating = false
                    }
                    .addOnFailureListener {
                        statusNote = null
                        translatedText = "Lỗi dịch: ${it.localizedMessage}"
                        isTranslating = false
                    }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusNote = null
                    translatedText = "Lỗi xử lý: ${e.localizedMessage}"
                    isTranslating = false
                }
            }
        }
    }

    LaunchedEffect(pdfUri, currentPage) {
        pdfUri?.let { loadPage(it, currentPage) }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            prefs.edit().putString("last_uri", it.toString()).apply()
            pdfUri = it
            currentPage = prefs.getInt("page_$it", 0)
            translatedText = null
            statusNote = null
            // Keep current zoom when opening new file
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0D0D0D))) {

        // ===== PDF PAGE WITH ZOOM =====
        if (pageBitmap != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (showTranslationPanel && translatedText != null) 0.dp else 72.dp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            // Limit panning a bit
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
            }
        }

        // ===== TOP BAR =====
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.7f))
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
                    fontSize = 14.sp
                )
            } else {
                Text("Fast PDF Translator", color = Color.White, fontWeight = FontWeight.Bold)
            }

            Row {
                // Reset zoom
                if (scale > 1.01f) {
                    IconButton(onClick = {
                        scale = 1f
                        offset = Offset.Zero
                    }) {
                        Icon(Icons.Default.ZoomOutMap, contentDescription = "Reset zoom", tint = Color.White)
                    }
                }
                IconButton(onClick = { filePicker.launch(arrayOf("application/pdf")) }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Open PDF", tint = Color.White)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                }
            }
        }

        // ===== TRANSLATION OVERLAY / PANEL =====
        if (showTranslationPanel && (translatedText != null || isTranslating)) {
            val panelHeight = if (overlayMode) 0.55f else 0.45f
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(panelHeight)
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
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
                                text = "Bản dịch trang ${currentPage + 1}",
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
                            showTranslationPanel = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color(0xFFEF5350))
                        }
                    }
                    HorizontalDivider(color = Color(0xFF333333), modifier = Modifier.padding(vertical = 6.dp))

                    if (isTranslating) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color(0xFF81C784))
                        }
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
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

        // ===== BOTTOM CONTROL BAR =====
        if (pdfUri != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .background(Color(0xFF121212))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Prev page
                OutlinedButton(
                    onClick = {
                        if (currentPage > 0) {
                            currentPage--
                            translatedText = null
                            statusNote = null
                            // scale & offset are kept intentionally
                        }
                    },
                    modifier = Modifier.fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.NavigateBefore, contentDescription = "Trang trước", tint = Color.White)
                }

                // Translate current
                Button(
                    onClick = { pdfUri?.let { translateGivenPage(it, currentPage, pageBitmap) } },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Dịch trang", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                // Next + Translate
                Button(
                    onClick = {
                        pdfUri?.let { uri ->
                            if (currentPage < totalPages - 1) {
                                val next = currentPage + 1
                                currentPage = next
                                translatedText = null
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

                // Next page only
                OutlinedButton(
                    onClick = {
                        if (currentPage < totalPages - 1) {
                            currentPage++
                            translatedText = null
                            statusNote = null
                        }
                    },
                    modifier = Modifier.fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.NavigateNext, contentDescription = "Trang sau", tint = Color.White)
                }
            }
        }
    }
}
