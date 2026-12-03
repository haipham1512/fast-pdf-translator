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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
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

        Spacer(modifier = Modifier.height(16.dp))

        LanguageDropdown(
            label = "Ngôn ngữ nguồn",
            selectedCode = sourceLang,
            languages = languages,
            onSelect = onSourceLangChange
        )

        Spacer(modifier = Modifier.height(16.dp))

        LanguageDropdown(
            label = "Ngôn ngữ đích",
            selectedCode = targetLang,
            languages = languages,
            onSelect = onTargetLangChange
        )

        Spacer(modifier = Modifier.height(20.dp))
        HorizontalDivider(color = Color(0xFF333333))
        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onEnableOcrChange(!enableOcr) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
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
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOverlayModeChange(!overlayMode) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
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

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            "Lưu ý: Lần đầu chọn cặp ngôn ngữ mới, app sẽ tải model offline (cần mạng).",
            color = Color(0xFF888888),
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(24.dp))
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
            } catch (_: Exception) {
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
        }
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
                    fontSize = 14.sp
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

    if (overlayMode) {
        // ===== TRANSLATION OVERLAY / PANEL =====
if (showTranslationPanel && (translatedLines.isNotEmpty() || isTranslating)) {

    if (overlayMode) {
        // ========== CHẾ ĐỘ OVERLAY TỪNG DÒNG ==========
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 74.dp) // Chừa chỗ cho thanh điều khiển dưới
                .statusBarsPadding()
        ) {
            val density = LocalDensity.current
            val containerWidth = constraints.maxWidth.toFloat()
            val containerHeight = constraints.maxHeight.toFloat()

            // Tính tỷ lệ scale và phần viền trống (nếu ảnh hiển thị kiểu Fit)
            val imgW = if (sourceImageSize.width > 0) sourceImageSize.width else containerWidth
            val imgH = if (sourceImageSize.height > 0) sourceImageSize.height else containerHeight
            val scale = minOf(containerWidth / imgW, containerHeight / imgH)

            val offsetX = (containerWidth - imgW * scale) / 2f
            val offsetY = (containerHeight - imgH * scale) / 2f

            if (isTranslating) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFF81C784))
                }
            } else {
                // Vẽ từng hộp đen bo góc cho mỗi dòng
                translatedLines.forEach { item ->
                    val rect = item.boundingBox

                    // Quy đổi tọa độ từ ảnh gốc sang tọa độ màn hình
                    val leftPx = rect.left * scale + offsetX
                    val topPx = rect.top * scale + offsetY
                    val widthPx = rect.width() * scale
                    val heightPx = rect.height() * scale

                    val leftDp = with(density) { leftPx.toDp() }
                    val topDp = with(density) { topPx.toDp() }
                    val widthDp = with(density) { widthPx.toDp() }
                    val heightDp = with(density) { heightPx.toDp() }

                    // Tính cỡ chữ tự động dựa trên chiều cao của dòng gốc
                    val autoFontSize = with(density) { (heightPx * 0.72f).toSp() }

                    Box(
                        modifier = Modifier
                            .offset(x = leftDp - 2.dp, y = topDp - 1.dp)
                            .width(widthDp + 4.dp)
                            .height(heightDp + 2.dp)
                            .background(
                                color = Color(0xEB181818), // Nền đen đậm bo góc giống hình
                                shape = RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = item.translatedText,
                            color = Color.White,
                            fontSize = autoFontSize,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis // Hoặc dùng BasicText với TextAutoSize (Compose 1.8+)
                        )
                    }
                }

                // Nút đóng (X) nổi ở góc trên bên phải để tắt chế độ dịch
                IconButton(
                    onClick = {
                        translatedLines = emptyList()
                        showTranslationPanel = false
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .size(36.dp)
                        .background(Color(0xCC1A1A1A), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    } else {
               // ========== CHẾ ĐỘ THƯỜNG: panel nhỏ ở dưới ==========
        // Bạn nối các dòng lại để hiển thị trong panel dưới:
        // val fullText = translatedLines.joinToString("\n") { it.translatedText }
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
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Đóng",
                            tint = Color(0xFFEF5350)
                        )
                    }
                }
                HorizontalDivider(
                    color = Color(0xFF333333),
                    modifier = Modifier.padding(vertical = 6.dp)
                )

                if (isTranslating) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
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
}
        // ===== BOTTOM CONTROL BAR =====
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
                OutlinedButton(
                    onClick = {
                        if (currentPage > 0) {
                            currentPage--
                            translatedText = null
                            statusNote = null
                        }
                    },
                    modifier = Modifier.fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.NavigateBefore, contentDescription = "Trang trước", tint = Color.White)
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
