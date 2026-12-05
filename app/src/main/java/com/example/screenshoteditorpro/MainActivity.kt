package com.example.screenshoteditorpro

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class MainToolMode(val label: String) {
    OCR("OCR Edit"),
    DRAW("Draw"),
    PRIVACY("Blur/Erase"),
    TEXT_WM("Add Text"),
    ADJUST("Filters"),
    TRANSFORM("Crop/Frame")
}

enum class DrawSubTool(val label: String) {
    PEN("Pen"),
    HIGHLIGHTER("Marker"),
    ARROW("Arrow"),
    RECT("Box"),
    OVAL("Circle"),
    CENSOR("Censor Bar"),
    STEP_BADGE("1-2-3 Badge"),
    EYEDROPPER("Pick Color")
}

enum class PrivacySubTool(val label: String) {
    PIXELATE("Pixelate"),
    BLUR("Blur"),
    MAGIC_ERASE("Magic Erase")
}

data class OcrElement(
    val text: String,
    val androidRect: Rect,
    val inkLeft: Int = androidRect.left,
    val inkCenterY: Int = androidRect.centerY()
)

data class EditorSnapshot(
    val bitmap: Bitmap,
    val ocrElements: List<OcrElement>
)

data class TextEditConfig(
    val text: String = "",
    val bgColor: Int = Color.BLACK,
    val useSeamlessBg: Boolean = true,
    val textColorStart: Int = Color.WHITE,
    val textColorEnd: Int = Color.WHITE,
    val useGradientText: Boolean = false,
    val textSize: Float = 40f,
    val fontWeight: Int = 400,
    val strokeWidth: Float = 0f,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val hasShadow: Boolean = false,
    val fontFamily: String = "SANS",
    val letterSpacing: Float = 0f,
    val scaleX: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val padLeft: Int = 6,
    val padRight: Int = 6,
    val padVertical: Int = 6,
    val featherRadius: Int = 6,
    val alpha: Int = 255
)

/**
 * Direct /system/fonts/ loader so Font Family buttons ALWAYS work on Xiaomi/MIUI/HyperOS & all Android phones!
 */
object SystemFontCache {
    private var loaded = false
    private val cache = mutableMapOf<String, Typeface>()

    private fun loadFirstExisting(candidates: List<String>, fallback: Typeface): Typeface {
        val fontDir = File("/system/fonts")
        if (fontDir.exists() && fontDir.isDirectory) {
            for (name in candidates) {
                val f = File(fontDir, name)
                if (f.exists() && f.canRead()) {
                    try {
                        return Typeface.createFromFile(f)
                    } catch (_: Exception) { }
                }
            }
        }
        return fallback
    }

    fun getFont(familyKey: String): Typeface {
        if (!loaded) {
            loaded = true
            cache["SANS"] = loadFirstExisting(
                listOf("Roboto-Regular.ttf", "RobotoStatic-Regular.ttf", "DroidSans.ttf"),
                Typeface.SANS_SERIF
            )
            cache["MONO"] = loadFirstExisting(
                listOf("DroidSansMono.ttf", "RobotoMono-Regular.ttf", "CutiveMono.ttf", "NotoSansMono-Regular.ttf"),
                Typeface.MONOSPACE
            )
            cache["SERIF"] = loadFirstExisting(
                listOf("NotoSerif-Regular.ttf", "DroidSerif-Regular.ttf", "SourceSerifPro-Regular.ttf"),
                Typeface.SERIF
            )
            cache["CONDENSED"] = loadFirstExisting(
                listOf("RobotoCondensed-Regular.ttf", "Roboto-Condensed.ttf"),
                Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            )
            cache["CASUAL"] = loadFirstExisting(
                listOf("ComingSoon.ttf", "CarroisGothicSC-Regular.ttf", "Clockopia.ttf"),
                Typeface.create("casual", Typeface.NORMAL)
            )
            cache["CURSIVE"] = loadFirstExisting(
                listOf("DancingScript-Regular.ttf", "DancingScript-Bold.ttf"),
                Typeface.create("cursive", Typeface.NORMAL)
            )
        }
        return cache[familyKey] ?: Typeface.SANS_SERIF
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.ui.graphics.Color(0xFF0B0F19)
                ) {
                    EditorApp()
                }
            }
        }
    }
}

@Composable
fun EditorApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var originalBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var imageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var undoStack by remember { mutableStateOf<List<EditorSnapshot>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<EditorSnapshot>>(emptyList()) }
    var compareOriginal by remember { mutableStateOf(false) }

    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Choose a screenshot to start.") }
    var ocrElements by remember { mutableStateOf<List<OcrElement>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var showBoxes by remember { mutableStateOf(true) }
    var zoomLevel by remember { mutableStateOf(1f) }

    var currentMode by remember { mutableStateOf(MainToolMode.OCR) }
    var isRemoveMode by remember { mutableStateOf(false) }

    var selectedElement by remember { mutableStateOf<OcrElement?>(null) }
    var editConfig by remember { mutableStateOf(TextEditConfig()) }
    var ocrTab by remember { mutableStateOf(0) }
    var customTypeface by remember { mutableStateOf<Typeface?>(null) }
    var customFontName by remember { mutableStateOf("Load .ttf") }

    var drawTool by remember { mutableStateOf(DrawSubTool.PEN) }
    var privacyTool by remember { mutableStateOf(PrivacySubTool.PIXELATE) }
    var drawColor by remember { mutableStateOf(Color.parseColor("#EF4444")) }
    var drawStrokeWidth by remember { mutableStateOf(10f) }
    var privacyStrength by remember { mutableStateOf(18) }
    var stepCounter by remember { mutableStateOf(1) }

    var dragStartBmp by remember { mutableStateOf<Offset?>(null) }
    var dragCurrentBmp by remember { mutableStateOf<Offset?>(null) }
    var freehandPointsBmp by remember { mutableStateOf<List<Offset>>(emptyList()) }

    var newTextInput by remember { mutableStateOf("Sample Text") }
    var newTextSize by remember { mutableStateOf(52f) }
    var newTextBold by remember { mutableStateOf(true) }
    var newTextWithBg by remember { mutableStateOf(true) }
    var watermarkMode by remember { mutableStateOf(false) }
    var watermarkOpacity by remember { mutableStateOf(70) }

    var brightness by remember { mutableStateOf(0f) }
    var contrast by remember { mutableStateOf(1f) }
    var saturation by remember { mutableStateOf(1f) }
    var selectedFilter by remember { mutableStateOf("NONE") }

    var transformSubTab by remember { mutableStateOf(0) }
    var cropLeftPct by remember { mutableStateOf(0f) }
    var cropRightPct by remember { mutableStateOf(0f) }
    var cropTopPct by remember { mutableStateOf(0f) }
    var cropBottomPct by remember { mutableStateOf(0f) }
    var framePadding by remember { mutableStateOf(48) }
    var frameCornerRadius by remember { mutableStateOf(32f) }
    var frameThemeIdx by remember { mutableStateOf(0) }

    var showExportDialog by remember { mutableStateOf(false) }

    fun pushUndo(currentBmp: Bitmap) {
        val snap = EditorSnapshot(currentBmp.copy(Bitmap.Config.ARGB_8888, true), ocrElements)
        undoStack = if (undoStack.size >= 12) undoStack.drop(1) + snap else undoStack + snap
        redoStack = emptyList()
    }

    val bgPatchPair = remember(
        imageBitmap,
        selectedElement,
        editConfig.useSeamlessBg,
        editConfig.padLeft,
        editConfig.padRight,
        editConfig.padVertical,
        editConfig.featherRadius
    ) {
        val bmp = imageBitmap
        val sel = selectedElement
        if (bmp != null && sel != null && editConfig.useSeamlessBg) {
            createCoonsSeamlessPatch(
                original = bmp,
                bounds = sel.androidRect,
                padLeft = editConfig.padLeft,
                padTop = editConfig.padVertical,
                padRight = editConfig.padRight,
                padBottom = editConfig.padVertical,
                feather = editConfig.featherRadius
            )
        } else {
            null
        }
    }

    val adjustedPreviewBitmap = remember(imageBitmap, currentMode, brightness, contrast, saturation, selectedFilter) {
        val bmp = imageBitmap
        if (bmp != null && currentMode == MainToolMode.ADJUST &&
            (brightness != 0f || contrast != 1f || saturation != 1f || selectedFilter != "NONE")
        ) {
            applyColorAdjustments(bmp, brightness, contrast, saturation, selectedFilter)
        } else {
            null
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            isLoading = true
            statusText = "Scanning text..."
            ocrElements = emptyList()
            selectedElement = null
            undoStack = emptyList()
            redoStack = emptyList()
            isRemoveMode = false
            compareOriginal = false
            zoomLevel = 1f
            stepCounter = 1
            currentMode = MainToolMode.OCR

            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                    val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                    withContext(Dispatchers.Main) {
                        originalBitmap = copy.copy(Bitmap.Config.ARGB_8888, true)
                        imageBitmap = copy
                        isLoading = false
                        runOcr(copy) { elements ->
                            ocrElements = elements
                            statusText = if (elements.isEmpty()) "No text found. Use Draw/Blur/Frame tools!" else "Ready! Tap a box or pick a tool below."
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        isLoading = false
                        statusText = "Error loading image."
                    }
                }
            }
        }
    }

    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val tempFile = File(context.cacheDir, "custom_font_${System.currentTimeMillis()}.ttf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { output -> input.copyTo(output) }
                }
                customTypeface = Typeface.createFromFile(tempFile)
                customFontName = "Custom ✓"
                editConfig = editConfig.copy(fontFamily = "CUSTOM")
                Toast.makeText(context, "Custom font loaded!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Select a valid .ttf or .otf file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        // --- TOP ACTION BAR ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Screenshot Studio Pro",
                    color = androidx.compose.ui.graphics.Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    statusText,
                    color = if (isRemoveMode) androidx.compose.ui.graphics.Color(0xFFF87171) else androidx.compose.ui.graphics.Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }

            if (imageBitmap != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallHeaderBtn("Undo", enabled = undoStack.isNotEmpty() && selectedElement == null) {
                        val cur = imageBitmap!!
                        redoStack = redoStack + EditorSnapshot(cur.copy(Bitmap.Config.ARGB_8888, true), ocrElements)
                        val prev = undoStack.last()
                        imageBitmap = prev.bitmap
                        ocrElements = prev.ocrElements
                        undoStack = undoStack.dropLast(1)
                        statusText = "Undo"
                    }
                    SmallHeaderBtn("Redo", enabled = redoStack.isNotEmpty() && selectedElement == null) {
                        val cur = imageBitmap!!
                        undoStack = undoStack + EditorSnapshot(cur.copy(Bitmap.Config.ARGB_8888, true), ocrElements)
                        val next = redoStack.last()
                        imageBitmap = next.bitmap
                        ocrElements = next.ocrElements
                        redoStack = redoStack.dropLast(1)
                        statusText = "Redo"
                    }
                    SmallHeaderBtn(
                        label = if (compareOriginal) "Edited" else "Orig",
                        highlighted = compareOriginal
                    ) {
                        compareOriginal = !compareOriginal
                    }
                    Button(
                        onClick = { showExportDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF38BDF8)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Save", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (imageBitmap == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "All-in-One Screenshot Editor",
                        color = androidx.compose.ui.graphics.Color.LightGray,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Text("Choose Screenshot")
                    }
                }
            }
        } else {
            val activeBmp = when {
                compareOriginal && originalBitmap != null -> originalBitmap!!
                adjustedPreviewBitmap != null -> adjustedPreviewBitmap
                else -> imageBitmap!!
            }
            val baseBmp = imageBitmap!!

            val zoomTranslation = remember(selectedElement, zoomLevel, canvasSize, activeBmp) {
                val sel = selectedElement
                if (sel != null && zoomLevel > 1f && canvasSize.width > 0f) {
                    val scaledRect = scaleRectToFit(sel.androidRect, activeBmp.width, activeBmp.height, canvasSize)
                    Offset(
                        x = (canvasSize.width / 2f - scaledRect.center.x) * zoomLevel,
                        y = (canvasSize.height / 2f - scaledRect.center.y) * zoomLevel
                    )
                } else {
                    Offset.Zero
                }
            }

            // --- TOP LIVE PREVIEW CANVAS ---
            Box(
                modifier = Modifier
                    .weight(if (selectedElement != null) 0.44f else 0.58f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clipToBounds()
                    .background(androidx.compose.ui.graphics.Color.Black)
                    .onGloballyPositioned { canvasSize = it.size.toSize() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = zoomLevel,
                            scaleY = zoomLevel,
                            translationX = zoomTranslation.x,
                            translationY = zoomTranslation.y
                        )
                ) {
                    Image(
                        bitmap = activeBmp.asImageBitmap(),
                        contentDescription = "Preview",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )

                    val isDragMode = !compareOriginal && selectedElement == null && (
                        (currentMode == MainToolMode.DRAW && drawTool != DrawSubTool.STEP_BADGE && drawTool != DrawSubTool.EYEDROPPER) ||
                        currentMode == MainToolMode.PRIVACY
                    )

                    // Explicitly read editConfig here so Compose always redraws on any font/style change
                    val liveConfig = editConfig

                    ComposeCanvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(
                                currentMode, isRemoveMode, drawTool, drawColor, drawStrokeWidth,
                                stepCounter, newTextInput, newTextSize, newTextBold, newTextWithBg,
                                watermarkMode, ocrElements, canvasSize, zoomLevel, compareOriginal, baseBmp
                            ) {
                                detectTapGestures { offset ->
                                    if (compareOriginal || zoomLevel > 1f || isDragMode) return@detectTapGestures
                                    val t = getFitTransform(baseBmp.width, baseBmp.height, canvasSize)
                                    val bmpX = ((offset.x - t.offsetX) / t.scale).coerceIn(0f, baseBmp.width - 1f)
                                    val bmpY = ((offset.y - t.offsetY) / t.scale).coerceIn(0f, baseBmp.height - 1f)

                                    when (currentMode) {
                                        MainToolMode.OCR -> {
                                            val tapped = ocrElements.find {
                                                scaleRectToFit(it.androidRect, baseBmp.width, baseBmp.height, canvasSize).contains(offset)
                                            }
                                            if (tapped != null) {
                                                if (isRemoveMode) {
                                                    pushUndo(baseBmp)
                                                    val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                                                    val c = Canvas(updated)
                                                    val padX = max(5, (tapped.androidRect.height() * 0.06f).toInt()).coerceAtMost(12)
                                                    val padY = max(5, (tapped.androidRect.height() * 0.06f).toInt()).coerceAtMost(12)
                                                    val patch = createCoonsSeamlessPatch(updated, tapped.androidRect, padX, padY, padX, padY, 6)
                                                    c.drawBitmap(patch.second, patch.first.left.toFloat(), patch.first.top.toFloat(), null)
                                                    imageBitmap = updated
                                                    ocrElements = ocrElements.filter { it != tapped }
                                                    statusText = "Removed: ${tapped.text}"
                                                } else {
                                                    selectedElement = tapped
                                                    editConfig = detectOriginalStyle(baseBmp, tapped.androidRect, tapped.text)
                                                    ocrTab = 0
                                                    zoomLevel = 1f
                                                    statusText = "Editing: ${tapped.text}"
                                                }
                                            }
                                        }

                                        MainToolMode.DRAW -> {
                                            if (drawTool == DrawSubTool.STEP_BADGE) {
                                                pushUndo(baseBmp)
                                                val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                                                drawStepBadge(Canvas(updated), bmpX, bmpY, stepCounter, drawColor, max(26f, drawStrokeWidth * 3f))
                                                imageBitmap = updated
                                                stepCounter++
                                                statusText = "Stamped Badge #${stepCounter - 1}"
                                            } else if (drawTool == DrawSubTool.EYEDROPPER) {
                                                val picked = baseBmp.getPixel(bmpX.toInt(), bmpY.toInt())
                                                drawColor = picked
                                                statusText = "Picked color #${Integer.toHexString(picked).uppercase().takeLast(6)}"
                                                Toast.makeText(context, "Color picked!", Toast.LENGTH_SHORT).show()
                                            }
                                        }

                                        MainToolMode.TEXT_WM -> {
                                            if (!watermarkMode && newTextInput.isNotBlank()) {
                                                pushUndo(baseBmp)
                                                val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                                                drawFloatingText(
                                                    Canvas(updated), newTextInput, bmpX, bmpY,
                                                    newTextSize, drawColor, newTextBold, newTextWithBg
                                                )
                                                imageBitmap = updated
                                                statusText = "Placed text! Tap elsewhere or Undo."
                                            }
                                        }

                                        else -> {}
                                    }
                                }
                            }
                            .pointerInput(
                                isDragMode, currentMode, drawTool, privacyTool,
                                drawColor, drawStrokeWidth, privacyStrength, canvasSize, baseBmp
                            ) {
                                if (!isDragMode) return@pointerInput
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val t = getFitTransform(baseBmp.width, baseBmp.height, canvasSize)
                                        val pt = Offset(
                                            ((offset.x - t.offsetX) / t.scale).coerceIn(0f, baseBmp.width - 1f),
                                            ((offset.y - t.offsetY) / t.scale).coerceIn(0f, baseBmp.height - 1f)
                                        )
                                        dragStartBmp = pt
                                        dragCurrentBmp = pt
                                        freehandPointsBmp = listOf(pt)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val t = getFitTransform(baseBmp.width, baseBmp.height, canvasSize)
                                        val pt = Offset(
                                            ((change.position.x - t.offsetX) / t.scale).coerceIn(0f, baseBmp.width - 1f),
                                            ((change.position.y - t.offsetY) / t.scale).coerceIn(0f, baseBmp.height - 1f)
                                        )
                                        dragCurrentBmp = pt
                                        if (currentMode == MainToolMode.DRAW && (drawTool == DrawSubTool.PEN || drawTool == DrawSubTool.HIGHLIGHTER)) {
                                            freehandPointsBmp = freehandPointsBmp + pt
                                        }
                                    },
                                    onDragEnd = {
                                        val start = dragStartBmp
                                        val end = dragCurrentBmp
                                        if (start != null && end != null) {
                                            pushUndo(baseBmp)
                                            val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                                            val canvas = Canvas(updated)

                                            if (currentMode == MainToolMode.DRAW) {
                                                drawShapeOrStroke(
                                                    canvas, drawTool, start, end,
                                                    freehandPointsBmp, drawColor, drawStrokeWidth
                                                )
                                                statusText = "Applied ${drawTool.label}"
                                            } else if (currentMode == MainToolMode.PRIVACY) {
                                                val r = Rect(
                                                    min(start.x, end.x).toInt(),
                                                    min(start.y, end.y).toInt(),
                                                    max(start.x, end.x).toInt(),
                                                    max(start.y, end.y).toInt()
                                                )
                                                if (r.width() > 6 && r.height() > 6) {
                                                    when (privacyTool) {
                                                        PrivacySubTool.PIXELATE -> applyPixelateRegion(updated, r, max(6, privacyStrength))
                                                        PrivacySubTool.BLUR -> applyBlurRegion(updated, r, max(4, privacyStrength / 2))
                                                        PrivacySubTool.MAGIC_ERASE -> {
                                                            val patch = createCoonsSeamlessPatch(updated, r, 4, 4, 4, 4, 8)
                                                            canvas.drawBitmap(patch.second, patch.first.left.toFloat(), patch.first.top.toFloat(), null)
                                                        }
                                                    }
                                                    statusText = "Applied ${privacyTool.label}"
                                                }
                                            }
                                            imageBitmap = updated
                                        }
                                        dragStartBmp = null
                                        dragCurrentBmp = null
                                        freehandPointsBmp = emptyList()
                                    }
                                )
                            }
                    ) {
                        if (canvasSize.width > 0 && canvasSize.height > 0 && !compareOriginal) {
                            val t = getFitTransform(activeBmp.width, activeBmp.height, canvasSize)
                            val currentSel = selectedElement

                            if (currentSel != null) {
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.save()
                                    canvas.nativeCanvas.translate(t.offsetX, t.offsetY)
                                    canvas.nativeCanvas.scale(t.scale, t.scale)
                                    drawReplacementOnCanvas(
                                        canvas = canvas.nativeCanvas,
                                        bitmapWidth = activeBmp.width,
                                        bitmapHeight = activeBmp.height,
                                        element = currentSel,
                                        config = liveConfig,
                                        seamlessPatch = bgPatchPair,
                                        customTypeface = customTypeface,
                                        eraseOnly = false
                                    )
                                    canvas.nativeCanvas.restore()
                                }
                            }

                            val ds = dragStartBmp
                            val dc = dragCurrentBmp
                            if (ds != null && dc != null) {
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.save()
                                    canvas.nativeCanvas.translate(t.offsetX, t.offsetY)
                                    canvas.nativeCanvas.scale(t.scale, t.scale)
                                    if (currentMode == MainToolMode.DRAW) {
                                        drawShapeOrStroke(
                                            canvas.nativeCanvas, drawTool, ds, dc,
                                            freehandPointsBmp, drawColor, drawStrokeWidth
                                        )
                                    } else if (currentMode == MainToolMode.PRIVACY) {
                                        val previewPaint = Paint().apply {
                                            color = Color.argb(90, 56, 189, 248)
                                            style = Paint.Style.FILL
                                        }
                                        val borderPaint = Paint().apply {
                                            color = Color.CYAN
                                            style = Paint.Style.STROKE
                                            strokeWidth = 3f / t.scale
                                        }
                                        val rf = RectF(min(ds.x, dc.x), min(ds.y, dc.y), max(ds.x, dc.x), max(ds.y, dc.y))
                                        canvas.nativeCanvas.drawRect(rf, previewPaint)
                                        canvas.nativeCanvas.drawRect(rf, borderPaint)
                                    }
                                    canvas.nativeCanvas.restore()
                                }
                            }

                            if (currentMode == MainToolMode.TRANSFORM && transformSubTab == 1) {
                                val cl = activeBmp.width * (cropLeftPct / 100f)
                                val cr = activeBmp.width * (1f - cropRightPct / 100f)
                                val ct = activeBmp.height * (cropTopPct / 100f)
                                val cb = activeBmp.height * (1f - cropBottomPct / 100f)
                                if (cr > cl && cb > ct) {
                                    val sr = scaleRectToFit(Rect(cl.toInt(), ct.toInt(), cr.toInt(), cb.toInt()), activeBmp.width, activeBmp.height, canvasSize)
                                    drawRect(
                                        color = androidx.compose.ui.graphics.Color(0xFF10B981),
                                        topLeft = Offset(sr.left, sr.top),
                                        size = Size(sr.width, sr.height),
                                        style = Stroke(width = 3f)
                                    )
                                }
                            }

                            if (currentMode == MainToolMode.OCR && showBoxes && currentSel == null) {
                                val boxColor = if (isRemoveMode) {
                                    androidx.compose.ui.graphics.Color(0xFFEF4444)
                                } else {
                                    androidx.compose.ui.graphics.Color(0xFF38BDF8)
                                }
                                ocrElements.forEach { element ->
                                    val sr = scaleRectToFit(element.androidRect, activeBmp.width, activeBmp.height, canvasSize)
                                    drawRect(boxColor.copy(alpha = 0.16f), Offset(sr.left, sr.top), Size(sr.width, sr.height))
                                    drawRect(boxColor, Offset(sr.left, sr.top), Size(sr.width, sr.height), style = Stroke(width = 2f))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // --- BOTTOM WORKSPACE PANEL ---
            if (selectedElement != null) {
                OcrEditPanel(
                    modifier = Modifier.weight(0.56f),
                    editConfig = editConfig,
                    activeTab = ocrTab,
                    zoomLevel = zoomLevel,
                    customFontName = customFontName,
                    onTabChange = { ocrTab = it },
                    onConfigChange = { editConfig = it },
                    onZoomToggle = {
                        zoomLevel = when (zoomLevel) {
                            1f -> 2f; 2f -> 3f; else -> 1f
                        }
                    },
                    onPickFont = { fontPickerLauncher.launch(arrayOf("*/*")) },
                    onRemove = {
                        val sel = selectedElement!!
                        pushUndo(baseBmp)
                        val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                        drawReplacementOnCanvas(Canvas(updated), updated.width, updated.height, sel, editConfig, bgPatchPair, customTypeface, true)
                        imageBitmap = updated
                        ocrElements = ocrElements.filter { it != sel }
                        selectedElement = null
                        zoomLevel = 1f
                        statusText = "Text removed cleanly!"
                    },
                    onCancel = {
                        selectedElement = null
                        zoomLevel = 1f
                        statusText = "Cancelled."
                    },
                    onApply = {
                        val sel = selectedElement!!
                        pushUndo(baseBmp)
                        val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                        drawReplacementOnCanvas(Canvas(updated), updated.width, updated.height, sel, editConfig, bgPatchPair, customTypeface, false)
                        imageBitmap = updated
                        ocrElements = ocrElements.map { if (it == sel) it.copy(text = editConfig.text) else it }
                        selectedElement = null
                        zoomLevel = 1f
                        statusText = "Text updated!"
                    }
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color(0xFF141C2E))
                        .padding(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (currentMode) {
                            MainToolMode.OCR -> {
                                Text("OCR Text Studio", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            isRemoveMode = !isRemoveMode
                                            showBoxes = true
                                            statusText = if (isRemoveMode) "Tap any RED box to erase text!" else "Tap any BLUE box to edit text."
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isRemoveMode) androidx.compose.ui.graphics.Color(0xFFEF4444) else androidx.compose.ui.graphics.Color(0xFF1E293B)
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (isRemoveMode) "Remove: ON" else "1-Tap Remove", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.White)
                                    }
                                    FilledTonalButton(
                                        onClick = { showBoxes = !showBoxes },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (showBoxes) "Hide Boxes" else "Show Boxes", fontSize = 11.sp)
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    FilledTonalButton(
                                        onClick = {
                                            isLoading = true
                                            runOcr(baseBmp) { els ->
                                                ocrElements = els
                                                isLoading = false
                                                statusText = "Re-scanned: ${els.size} text lines found."
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Re-Scan OCR", fontSize = 11.sp)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            originalBitmap?.let { orig ->
                                                pushUndo(baseBmp)
                                                imageBitmap = orig.copy(Bitmap.Config.ARGB_8888, true)
                                                statusText = "Reset to original screenshot."
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Reset All", fontSize = 11.sp)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("New Image", fontSize = 11.sp)
                                    }
                                }
                            }

                            MainToolMode.DRAW -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    DrawSubTool.values().forEach { tool ->
                                        FilterChip(
                                            selected = drawTool == tool,
                                            onClick = {
                                                drawTool = tool
                                                statusText = when (tool) {
                                                    DrawSubTool.STEP_BADGE -> "Tap image to place badge #$stepCounter"
                                                    DrawSubTool.EYEDROPPER -> "Tap any pixel on image to pick its color"
                                                    else -> "Drag on image to draw ${tool.label}"
                                                }
                                            },
                                            label = { Text(tool.label, fontSize = 11.sp) }
                                        )
                                    }
                                }
                                if (drawTool == DrawSubTool.STEP_BADGE) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Next Badge: #$stepCounter", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
                                        TextButton(onClick = { stepCounter = 1 }) { Text("Reset to 1", fontSize = 11.sp) }
                                    }
                                }
                                ColorSwatchRow(selectedColor = drawColor, onSelect = { drawColor = it })
                                CompactSlider("Thickness / Size: ${drawStrokeWidth.toInt()} px", drawStrokeWidth, 3f..35f) { drawStrokeWidth = it }
                            }

                            MainToolMode.PRIVACY -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PrivacySubTool.values().forEach { pt ->
                                        FilterChip(
                                            selected = privacyTool == pt,
                                            onClick = {
                                                privacyTool = pt
                                                statusText = "Drag over any area to apply ${pt.label}"
                                            },
                                            label = { Text(pt.label, fontSize = 11.sp) }
                                        )
                                    }
                                }
                                if (privacyTool != PrivacySubTool.MAGIC_ERASE) {
                                    CompactSlider("Intensity: $privacyStrength", privacyStrength.toFloat(), 6f..40f) { privacyStrength = it.toInt() }
                                } else {
                                    Text("Drag a box over any logo, icon or text to erase it cleanly.", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
                                }
                            }

                            MainToolMode.TEXT_WM -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected = !watermarkMode, onClick = { watermarkMode = false; statusText = "Tap image to place text" }, label = { Text("Add Text", fontSize = 11.sp) })
                                    FilterChip(selected = watermarkMode, onClick = { watermarkMode = true }, label = { Text("Watermark", fontSize = 11.sp) })
                                }
                                OutlinedTextField(
                                    value = newTextInput,
                                    onValueChange = { newTextInput = it },
                                    label = { Text(if (watermarkMode) "Watermark Text" else "Text to Place (Tap on Image)", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                ColorSwatchRow(selectedColor = drawColor, onSelect = { drawColor = it })
                                CompactSlider("Size: ${newTextSize.toInt()} px", newTextSize, 18f..140f) { newTextSize = it }
                                if (!watermarkMode) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilterChip(selected = newTextBold, onClick = { newTextBold = !newTextBold }, label = { Text("Bold", fontSize = 11.sp) })
                                        FilterChip(selected = newTextWithBg, onClick = { newTextWithBg = !newTextWithBg }, label = { Text("Background Pill", fontSize = 11.sp) })
                                    }
                                } else {
                                    CompactSlider("Opacity: $watermarkOpacity", watermarkOpacity.toFloat(), 20f..180f) { watermarkOpacity = it.toInt() }
                                    Button(
                                        onClick = {
                                            if (newTextInput.isNotBlank()) {
                                                pushUndo(baseBmp)
                                                val updated = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
                                                applyTiledWatermark(Canvas(updated), updated.width, updated.height, newTextInput, drawColor, newTextSize, watermarkOpacity)
                                                imageBitmap = updated
                                                statusText = "Watermark applied!"
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Apply Tiled Watermark", fontSize = 12.sp)
                                    }
                                }
                            }

                            MainToolMode.ADJUST -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("NONE" to "Normal", "BW" to "B&W", "CONTRAST" to "Punch", "WARM" to "Warm", "COOL" to "Cool", "INVERT" to "Invert").forEach { (k, lbl) ->
                                        FilterChip(selected = selectedFilter == k, onClick = { selectedFilter = k }, label = { Text(lbl, fontSize = 11.sp) })
                                    }
                                }
                                CompactSlider("Brightness: ${brightness.toInt()}", brightness, -100f..100f) { brightness = it }
                                CompactSlider("Contrast: ${String.format("%.2f", contrast)}", contrast, 0.5f..2.0f) { contrast = it }
                                CompactSlider("Saturation: ${String.format("%.2f", saturation)}", saturation, 0f..2.0f) { saturation = it }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    TextButton(onClick = { brightness = 0f; contrast = 1f; saturation = 1f; selectedFilter = "NONE" }) {
                                        Text("Reset", fontSize = 11.sp)
                                    }
                                    Button(
                                        onClick = {
                                            adjustedPreviewBitmap?.let { adj ->
                                                pushUndo(baseBmp)
                                                imageBitmap = adj.copy(Bitmap.Config.ARGB_8888, true)
                                                brightness = 0f; contrast = 1f; saturation = 1f; selectedFilter = "NONE"
                                                statusText = "Filter applied!"
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Apply Adjustments", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            MainToolMode.TRANSFORM -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Rotate/Flip", "Crop", "Pro Frame").forEachIndexed { idx, lbl ->
                                        FilterChip(selected = transformSubTab == idx, onClick = { transformSubTab = idx }, label = { Text(lbl, fontSize = 11.sp) })
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                when (transformSubTab) {
                                    0 -> {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                            FilledTonalButton(onClick = { pushUndo(baseBmp); imageBitmap = rotateBitmap(baseBmp, -90f); ocrElements = emptyList() }, modifier = Modifier.weight(1f)) { Text("Rot -90°", fontSize = 11.sp) }
                                            FilledTonalButton(onClick = { pushUndo(baseBmp); imageBitmap = rotateBitmap(baseBmp, 90f); ocrElements = emptyList() }, modifier = Modifier.weight(1f)) { Text("Rot +90°", fontSize = 11.sp) }
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                            FilledTonalButton(onClick = { pushUndo(baseBmp); imageBitmap = flipBitmap(baseBmp, true); ocrElements = emptyList() }, modifier = Modifier.weight(1f)) { Text("Flip Horiz", fontSize = 11.sp) }
                                            FilledTonalButton(onClick = { pushUndo(baseBmp); imageBitmap = flipBitmap(baseBmp, false); ocrElements = emptyList() }, modifier = Modifier.weight(1f)) { Text("Flip Vert", fontSize = 11.sp) }
                                        }
                                    }
                                    1 -> {
                                        CompactSlider("Top Crop: ${cropTopPct.toInt()}%", cropTopPct, 0f..45f) { cropTopPct = it }
                                        CompactSlider("Bottom Crop: ${cropBottomPct.toInt()}%", cropBottomPct, 0f..45f) { cropBottomPct = it }
                                        CompactSlider("Left Crop: ${cropLeftPct.toInt()}%", cropLeftPct, 0f..45f) { cropLeftPct = it }
                                        CompactSlider("Right Crop: ${cropRightPct.toInt()}%", cropRightPct, 0f..45f) { cropRightPct = it }
                                        Button(
                                            onClick = {
                                                val l = (baseBmp.width * cropLeftPct / 100f).toInt()
                                                val t = (baseBmp.height * cropTopPct / 100f).toInt()
                                                val w = (baseBmp.width * (1f - (cropLeftPct + cropRightPct) / 100f)).toInt()
                                                val h = (baseBmp.height * (1f - (cropTopPct + cropBottomPct) / 100f)).toInt()
                                                if (w > 20 && h > 20) {
                                                    pushUndo(baseBmp)
                                                    imageBitmap = Bitmap.createBitmap(baseBmp, l, t, w, h).copy(Bitmap.Config.ARGB_8888, true)
                                                    ocrElements = emptyList()
                                                    cropLeftPct = 0f; cropRightPct = 0f; cropTopPct = 0f; cropBottomPct = 0f
                                                    statusText = "Cropped! Tap Re-Scan OCR if needed."
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Apply Crop", fontSize = 12.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    2 -> {
                                        val themeNames = listOf("Ocean", "Sunset", "Dark Pro", "Purple", "Mint", "Clean White")
                                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            themeNames.forEachIndexed { i, name ->
                                                FilterChip(selected = frameThemeIdx == i, onClick = { frameThemeIdx = i }, label = { Text(name, fontSize = 11.sp) })
                                            }
                                        }
                                        CompactSlider("Frame Padding: $framePadding px", framePadding.toFloat(), 16f..140f) { framePadding = it.toInt() }
                                        CompactSlider("Corner Radius: ${frameCornerRadius.toInt()} px", frameCornerRadius, 0f..80f) { frameCornerRadius = it }
                                        Button(
                                            onClick = {
                                                pushUndo(baseBmp)
                                                imageBitmap = applyMockupFrame(baseBmp, framePadding, frameCornerRadius, frameThemeIdx)
                                                ocrElements = emptyList()
                                                statusText = "Pro Mockup Frame applied!"
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF38BDF8)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Apply Mockup Frame", fontSize = 12.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // --- BOTTOM MULTIFUNCTIONAL MODE DOCK ---
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MainToolMode.values().forEach { mode ->
                            val isSelected = currentMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isSelected) androidx.compose.ui.graphics.Color(0xFF38BDF8)
                                        else androidx.compose.ui.graphics.Color(0xFF1E293B)
                                    )
                                    .clickable {
                                        currentMode = mode
                                        isRemoveMode = false
                                        compareOriginal = false
                                        statusText = "${mode.label} mode active"
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (isSelected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLoading) {
            CircularProgressIndicator(
                color = androidx.compose.ui.graphics.Color.Cyan,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
            )
        }
    }

    // --- EXPORT & SHARE DIALOG ---
    if (showExportDialog && imageBitmap != null) {
        val bmpToSave = imageBitmap!!
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = androidx.compose.ui.graphics.Color(0xFF141C2E),
            title = { Text("Save or Share Screenshot", color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            saveImageToGallery(context, bmpToSave, "PNG")
                            Toast.makeText(context, "Saved PNG (Lossless)!", Toast.LENGTH_SHORT).show()
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save PNG (Best Quality)") }

                    FilledTonalButton(
                        onClick = {
                            saveImageToGallery(context, bmpToSave, "JPG")
                            Toast.makeText(context, "Saved JPG (95% Quality)!", Toast.LENGTH_SHORT).show()
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save JPG (Smaller Size)") }

                    FilledTonalButton(
                        onClick = {
                            saveImageToGallery(context, bmpToSave, "WEBP")
                            Toast.makeText(context, "Saved WebP!", Toast.LENGTH_SHORT).show()
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save WebP (Ultra Light)") }

                    Button(
                        onClick = {
                            val uri = saveImageToGallery(context, bmpToSave, "PNG")
                            if (uri != null) {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Screenshot"))
                            }
                            showExportDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981)),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Share Directly (WhatsApp / etc.)", color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
fun SmallHeaderBtn(label: String, enabled: Boolean = true, highlighted: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (highlighted) androidx.compose.ui.graphics.Color(0xFF10B981) else androidx.compose.ui.graphics.Color(0xFF1E293B),
            disabledContainerColor = androidx.compose.ui.graphics.Color(0xFF111827)
        ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        modifier = Modifier.height(30.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            color = if (highlighted) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
        )
    }
}

@Composable
fun ColorSwatchRow(selectedColor: Int, onSelect: (Int) -> Unit) {
    val swatches = listOf(
        Color.parseColor("#EF4444"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#FACC15"),
        Color.parseColor("#22C55E"),
        Color.parseColor("#38BDF8"),
        Color.parseColor("#8B5CF6"),
        Color.WHITE,
        Color.BLACK
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        swatches.forEach { c ->
            val isSel = selectedColor == c
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Color(c))
                    .border(if (isSel) 2.5.dp else 1.dp, if (isSel) androidx.compose.ui.graphics.Color.Cyan else androidx.compose.ui.graphics.Color.Gray, CircleShape)
                    .clickable { onSelect(c) }
            )
        }
    }
}

@Composable
fun OcrEditPanel(
    modifier: Modifier,
    editConfig: TextEditConfig,
    activeTab: Int,
    zoomLevel: Float,
    customFontName: String,
    onTabChange: (Int) -> Unit,
    onConfigChange: (TextEditConfig) -> Unit,
    onZoomToggle: () -> Unit,
    onPickFont: () -> Unit,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(androidx.compose.ui.graphics.Color(0xFF141C2E))
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Button(
                    onClick = onRemove,
                    colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFFEF4444)),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Remove", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                }
                FilledTonalButton(
                    onClick = onZoomToggle,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Zoom ${zoomLevel.toInt()}x", fontSize = 11.sp)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(30.dp)) {
                    Text("Cancel", color = androidx.compose.ui.graphics.Color.Gray, fontSize = 11.sp)
                }
                Button(
                    onClick = onApply,
                    colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981)),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Apply", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Font", "Style", "Color", "Pos / BG").forEachIndexed { index, title ->
                val selected = activeTab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) androidx.compose.ui.graphics.Color(0xFF38BDF8) else androidx.compose.ui.graphics.Color(0xFF1E293B))
                        .clickable { onTabChange(index) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(title, color = if (selected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            when (activeTab) {
                0 -> {
                    OutlinedTextField(
                        value = editConfig.text,
                        onValueChange = { onConfigChange(editConfig.copy(text = it)) },
                        label = { Text("Edit Text", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("SANS" to "Sans", "MONO" to "Mono", "SERIF" to "Serif", "CONDENSED" to "Condensed", "CASUAL" to "Casual", "CURSIVE" to "Cursive").forEach { (k, lbl) ->
                            FilterChip(selected = editConfig.fontFamily == k, onClick = { onConfigChange(editConfig.copy(fontFamily = k)) }, label = { Text(lbl, fontSize = 11.sp) })
                        }
                        FilterChip(selected = editConfig.fontFamily == "CUSTOM", onClick = onPickFont, label = { Text("+ $customFontName", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF38BDF8)) })
                    }
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(300 to "Light", 400 to "Regular", 500 to "Medium", 600 to "SemiBold", 700 to "Bold", 900 to "Black").forEach { (wVal, lbl) ->
                            FilterChip(selected = editConfig.fontWeight == wVal, onClick = { onConfigChange(editConfig.copy(fontWeight = wVal)) }, label = { Text(lbl, fontSize = 11.sp) })
                        }
                    }
                }
                1 -> {
                    CompactSlider("Font Size: ${editConfig.textSize.toInt()} px", editConfig.textSize, 10f..220f) { onConfigChange(editConfig.copy(textSize = it)) }
                    CompactSlider("Letter Spacing: ${String.format("%.2f", editConfig.letterSpacing)}", editConfig.letterSpacing, -0.15f..0.45f) { onConfigChange(editConfig.copy(letterSpacing = it)) }
                    CompactSlider("Width Stretch: ${String.format("%.2f", editConfig.scaleX)}x", editConfig.scaleX, 0.65f..1.45f) { onConfigChange(editConfig.copy(scaleX = it)) }
                    CompactSlider("Micro-Bold Stroke: ${String.format("%.1f", editConfig.strokeWidth)} px", editConfig.strokeWidth, 0f..5f) { onConfigChange(editConfig.copy(strokeWidth = it)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = editConfig.isItalic, onClick = { onConfigChange(editConfig.copy(isItalic = !editConfig.isItalic)) }, label = { Text("Italic", fontSize = 11.sp) })
                        FilterChip(selected = editConfig.isUnderline, onClick = { onConfigChange(editConfig.copy(isUnderline = !editConfig.isUnderline)) }, label = { Text("Underline", fontSize = 11.sp) })
                        FilterChip(selected = editConfig.hasShadow, onClick = { onConfigChange(editConfig.copy(hasShadow = !editConfig.hasShadow)) }, label = { Text("Shadow", fontSize = 11.sp) })
                    }
                }
                2 -> {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Gradient Text (Left → Right)", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                        Switch(checked = editConfig.useGradientText, onCheckedChange = { onConfigChange(editConfig.copy(useGradientText = it)) })
                    }
                    ColorEditorBlock(if (editConfig.useGradientText) "Start Color" else "Text Color", editConfig.textColorStart) { onConfigChange(editConfig.copy(textColorStart = it)) }
                    if (editConfig.useGradientText) {
                        Spacer(modifier = Modifier.height(6.dp))
                        ColorEditorBlock("End Color", editConfig.textColorEnd) { onConfigChange(editConfig.copy(textColorEnd = it)) }
                    }
                    CompactSlider("Opacity: ${(editConfig.alpha * 100) / 255}%", editConfig.alpha.toFloat(), 50f..255f) { onConfigChange(editConfig.copy(alpha = it.toInt())) }
                }
                3 -> {
                    CompactSlider("Move Left / Right (X): ${editConfig.offsetX.toInt()} px", editConfig.offsetX, -200f..200f) { onConfigChange(editConfig.copy(offsetX = it)) }
                    CompactSlider("Move Up / Down (Y): ${editConfig.offsetY.toInt()} px", editConfig.offsetY, -150f..150f) { onConfigChange(editConfig.copy(offsetY = it)) }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onConfigChange(editConfig.copy(offsetX = (editConfig.offsetX - 1f).coerceIn(-200f, 200f))) },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("◀ -1", fontSize = 11.sp) }
                        FilledTonalButton(
                            onClick = { onConfigChange(editConfig.copy(offsetX = (editConfig.offsetX + 1f).coerceIn(-200f, 200f))) },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("▶ +1", fontSize = 11.sp) }
                        FilledTonalButton(
                            onClick = { onConfigChange(editConfig.copy(offsetY = (editConfig.offsetY - 1f).coerceIn(-150f, 150f))) },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("▲ -1", fontSize = 11.sp) }
                        FilledTonalButton(
                            onClick = { onConfigChange(editConfig.copy(offsetY = (editConfig.offsetY + 1f).coerceIn(-150f, 150f))) },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("▼ +1", fontSize = 11.sp) }
                        TextButton(
                            onClick = { onConfigChange(editConfig.copy(offsetX = 0f, offsetY = 0f)) },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("Reset", fontSize = 11.sp) }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Zero-Seam Coons BG", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                        Switch(checked = editConfig.useSeamlessBg, onCheckedChange = { onConfigChange(editConfig.copy(useSeamlessBg = it)) })
                    }
                    CompactSlider("Edge Softness: ${editConfig.featherRadius} px", editConfig.featherRadius.toFloat(), 0f..24f) { onConfigChange(editConfig.copy(featherRadius = it.toInt())) }
                    CompactSlider("Erase Left: ${editConfig.padLeft} px", editConfig.padLeft.toFloat(), 0f..50f) { onConfigChange(editConfig.copy(padLeft = it.toInt())) }
                    CompactSlider("Erase Right: ${editConfig.padRight} px", editConfig.padRight.toFloat(), 0f..50f) { onConfigChange(editConfig.copy(padRight = it.toInt())) }
                    CompactSlider("Erase Top/Bot: ${editConfig.padVertical} px", editConfig.padVertical.toFloat(), 0f..35f) { onConfigChange(editConfig.copy(padVertical = it.toInt())) }
                }
            }
        }
    }
}

@Composable
fun ColorEditorBlock(title: String, color: Int, onColorChange: (Int) -> Unit) {
    val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(androidx.compose.ui.graphics.Color(0xFF1E293B)).padding(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
            Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(color)).border(1.dp, androidx.compose.ui.graphics.Color.White, CircleShape))
        }
        ColorSwatchRow(selectedColor = color, onSelect = onColorChange)
        CompactSlider("R: $r", r.toFloat(), 0f..255f) { onColorChange(Color.rgb(it.toInt(), g, b)) }
        CompactSlider("G: $g", g.toFloat(), 0f..255f) { onColorChange(Color.rgb(r, it.toInt(), b)) }
        CompactSlider("B: $b", b.toFloat(), 0f..255f) { onColorChange(Color.rgb(r, g, it.toInt())) }
    }
}

@Composable
fun CompactSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.fillMaxWidth().height(26.dp))
    }
}

// ==================== GRAPHICS & IMAGE PROCESSING ENGINE ====================

fun drawShapeOrStroke(
    canvas: Canvas,
    tool: DrawSubTool,
    start: Offset,
    end: Offset,
    points: List<Offset>,
    color: Int,
    strokeW: Float
) {
    val paint = Paint().apply {
        isAntiAlias = true
        this.color = color
        strokeWidth = strokeW
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    when (tool) {
        DrawSubTool.PEN -> {
            paint.style = Paint.Style.STROKE
            if (points.size >= 2) {
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                }
                canvas.drawPath(path, paint)
            }
        }
        DrawSubTool.HIGHLIGHTER -> {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokeW * 2.5f
            paint.alpha = 95
            if (points.size >= 2) {
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                }
                canvas.drawPath(path, paint)
            }
        }
        DrawSubTool.ARROW -> {
            paint.style = Paint.Style.STROKE
            canvas.drawLine(start.x, start.y, end.x, end.y, paint)
            val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
            val headLen = max(24f, strokeW * 3.5f)
            val x1 = end.x - headLen * cos(angle - Math.PI / 6).toFloat()
            val y1 = end.y - headLen * sin(angle - Math.PI / 6).toFloat()
            val x2 = end.x - headLen * cos(angle + Math.PI / 6).toFloat()
            val y2 = end.y - headLen * sin(angle + Math.PI / 6).toFloat()
            canvas.drawLine(end.x, end.y, x1, y1, paint)
            canvas.drawLine(end.x, end.y, x2, y2, paint)
        }
        DrawSubTool.RECT -> {
            paint.style = Paint.Style.STROKE
            canvas.drawRect(min(start.x, end.x), min(start.y, end.y), max(start.x, end.x), max(start.y, end.y), paint)
        }
        DrawSubTool.OVAL -> {
            paint.style = Paint.Style.STROKE
            canvas.drawOval(RectF(min(start.x, end.x), min(start.y, end.y), max(start.x, end.x), max(start.y, end.y)), paint)
        }
        DrawSubTool.CENSOR -> {
            paint.style = Paint.Style.FILL
            canvas.drawRect(min(start.x, end.x), min(start.y, end.y), max(start.x, end.x), max(start.y, end.y), paint)
        }
        else -> {}
    }
}

fun drawStepBadge(canvas: Canvas, x: Float, y: Float, number: Int, bgColor: Int, radius: Float) {
    val bgPaint = Paint().apply { isAntiAlias = true; color = bgColor; style = Paint.Style.FILL }
    val borderPaint = Paint().apply { isAntiAlias = true; color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 3f }
    val textPaint = Paint().apply {
        isAntiAlias = true
        color = if (Color.luminance(bgColor) > 0.6f) Color.BLACK else Color.WHITE
        textSize = radius * 1.15f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    canvas.drawCircle(x, y, radius, bgPaint)
    canvas.drawCircle(x, y, radius, borderPaint)
    val textY = y - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(number.toString(), x, textY, textPaint)
}

fun drawFloatingText(canvas: Canvas, text: String, x: Float, y: Float, size: Float, color: Int, isBold: Boolean, withBg: Boolean) {
    val textPaint = Paint().apply {
        isAntiAlias = true
        this.color = color
        textSize = size
        typeface = Typeface.create(Typeface.SANS_SERIF, if (isBold) Typeface.BOLD else Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    if (withBg) {
        val w = textPaint.measureText(text)
        val fm = textPaint.fontMetrics
        val h = fm.descent - fm.ascent
        val bgPaint = Paint().apply {
            isAntiAlias = true
            this.color = if (Color.luminance(color) > 0.5f) Color.argb(190, 15, 23, 42) else Color.argb(210, 255, 255, 255)
            style = Paint.Style.FILL
        }
        val rect = RectF(x - w / 2f - 20f, y - h / 2f - 10f, x + w / 2f + 20f, y + h / 2f + 10f)
        canvas.drawRoundRect(rect, 16f, 16f, bgPaint)
    }
    val textY = y - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(text, x, textY, textPaint)
}

fun applyTiledWatermark(canvas: Canvas, w: Int, h: Int, text: String, color: Int, size: Float, opacity: Int) {
    val paint = Paint().apply {
        isAntiAlias = true
        this.color = color
        alpha = opacity
        textSize = size
        typeface = Typeface.DEFAULT_BOLD
    }
    val stepX = max(200, (paint.measureText(text) * 1.6f).toInt())
    val stepY = max(160, (size * 3.5f).toInt())
    canvas.save()
    canvas.rotate(-28f, w / 2f, h / 2f)
    for (y in -h..h * 2 step stepY) {
        for (x in -w..w * 2 step stepX) {
            canvas.drawText(text, x.toFloat(), y.toFloat(), paint)
        }
    }
    canvas.restore()
}

fun applyPixelateRegion(bitmap: Bitmap, region: Rect, blockSize: Int) {
    val l = max(0, region.left); val t = max(0, region.top)
    val r = min(bitmap.width, region.right); val b = min(bitmap.height, region.bottom)
    val w = r - l; val h = b - t
    if (w <= 2 || h <= 2) return
    val sub = Bitmap.createBitmap(bitmap, l, t, w, h)
    val smallW = max(1, w / blockSize)
    val smallH = max(1, h / blockSize)
    val tiny = Bitmap.createScaledBitmap(sub, smallW, smallH, false)
    val pixelated = Bitmap.createScaledBitmap(tiny, w, h, false)
    Canvas(bitmap).drawBitmap(pixelated, l.toFloat(), t.toFloat(), Paint().apply { isFilterBitmap = false })
}

fun applyBlurRegion(bitmap: Bitmap, region: Rect, radius: Int) {
    val l = max(0, region.left); val t = max(0, region.top)
    val r = min(bitmap.width, region.right); val b = min(bitmap.height, region.bottom)
    val w = r - l; val h = b - t
    if (w <= 4 || h <= 4) return
    val sub = Bitmap.createBitmap(bitmap, l, t, w, h)
    val factor = max(3, radius)
    val tiny = Bitmap.createScaledBitmap(sub, max(1, w / factor), max(1, h / factor), true)
    val blurred = Bitmap.createScaledBitmap(tiny, w, h, true)
    Canvas(bitmap).drawBitmap(blurred, l.toFloat(), t.toFloat(), Paint().apply { isFilterBitmap = true })
}

fun applyColorAdjustments(src: Bitmap, brightness: Float, contrast: Float, saturation: Float, filter: String): Bitmap {
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val cm = ColorMatrix()

    when (filter) {
        "BW" -> cm.setSaturation(0f)
        "CONTRAST" -> cm.set(floatArrayOf(1.3f,0f,0f,0f,-38f, 0f,1.3f,0f,0f,-38f, 0f,0f,1.3f,0f,-38f, 0f,0f,0f,1f,0f))
        "WARM" -> cm.set(floatArrayOf(1.12f,0f,0f,0f,10f, 0f,1.03f,0f,0f,0f, 0f,0f,0.88f,0f,0f, 0f,0f,0f,1f,0f))
        "COOL" -> cm.set(floatArrayOf(0.90f,0f,0f,0f,0f, 0f,1.02f,0f,0f,0f, 0f,0f,1.15f,0f,10f, 0f,0f,0f,1f,0f))
        "INVERT" -> cm.set(floatArrayOf(-1f,0f,0f,0f,255f, 0f,-1f,0f,0f,255f, 0f,0f,-1f,0f,255f, 0f,0f,0f,1f,0f))
    }

    val translate = (-.5f * contrast + .5f) * 255f + brightness
    val cbMatrix = ColorMatrix(floatArrayOf(
        contrast, 0f, 0f, 0f, translate,
        0f, contrast, 0f, 0f, translate,
        0f, 0f, contrast, 0f, translate,
        0f, 0f, 0f, 1f, 0f
    ))
    cm.postConcat(cbMatrix)

    if (saturation != 1f && filter != "BW") {
        val satMatrix = ColorMatrix().apply { setSaturation(saturation) }
        cm.postConcat(satMatrix)
    }

    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
    Canvas(out).drawBitmap(src, 0f, 0f, paint)
    return out
}

fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
    val m = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).copy(Bitmap.Config.ARGB_8888, true)
}

fun flipBitmap(src: Bitmap, horizontal: Boolean): Bitmap {
    val m = Matrix().apply {
        if (horizontal) postScale(-1f, 1f, src.width / 2f, src.height / 2f)
        else postScale(1f, -1f, src.width / 2f, src.height / 2f)
    }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).copy(Bitmap.Config.ARGB_8888, true)
}

fun applyMockupFrame(src: Bitmap, pad: Int, cornerRadius: Float, themeIdx: Int): Bitmap {
    val outW = src.width + pad * 2
    val outH = src.height + pad * 2
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    val gradients = listOf(
        intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#0284C7")),
        intArrayOf(Color.parseColor("#F97316"), Color.parseColor("#DB2777")),
        intArrayOf(Color.parseColor("#111827"), Color.parseColor("#374151")),
        intArrayOf(Color.parseColor("#4F46E5"), Color.parseColor("#9333EA")),
        intArrayOf(Color.parseColor("#059669"), Color.parseColor("#14B8A6")),
        intArrayOf(Color.parseColor("#F8FAFC"), Color.parseColor("#E2E8F0"))
    )
    val colors = gradients[themeIdx.coerceIn(0, gradients.lastIndex)]
    val bgPaint = Paint().apply {
        shader = LinearGradient(0f, 0f, outW.toFloat(), outH.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)

    val imgRect = RectF(pad.toFloat(), pad.toFloat(), (pad + src.width).toFloat(), (pad + src.height).toFloat())

    val shadowPaint = Paint().apply {
        isAntiAlias = true
        color = Color.argb(120, 0, 0, 0)
        setShadowLayer(28f, 0f, 14f, Color.argb(160, 0, 0, 0))
    }
    canvas.drawRoundRect(imgRect, cornerRadius, cornerRadius, shadowPaint)

    canvas.save()
    val clipPath = Path().apply { addRoundRect(imgRect, cornerRadius, cornerRadius, Path.Direction.CW) }
    canvas.clipPath(clipPath)
    canvas.drawBitmap(src, pad.toFloat(), pad.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG))
    canvas.restore()

    return out
}

// ==================== OCR & COONS SEAMLESS PATCH ENGINE ====================

fun createCoonsSeamlessPatch(
    original: Bitmap,
    bounds: Rect,
    padLeft: Int,
    padTop: Int,
    padRight: Int,
    padBottom: Int,
    feather: Int
): Pair<Rect, Bitmap> {
    val w = original.width
    val h = original.height
    val l = max(0, bounds.left - padLeft)
    val t = max(0, bounds.top - padTop)
    val r = min(w - 1, bounds.right + padRight)
    val b = min(h - 1, bounds.bottom + padBottom)

    val rectW = max(1, r - l)
    val rectH = max(1, b - t)
    val patch = Bitmap.createBitmap(rectW, rectH, Bitmap.Config.ARGB_8888)

    val topY = max(0, t - 2)
    val botY = min(h - 1, b + 2)
    val leftX = max(0, l - 2)
    val rightX = min(w - 1, r + 2)

    val rawTop = IntArray(rectW) { x -> original.getPixel((l + x).coerceIn(0, w - 1), topY) }
    val rawBot = IntArray(rectW) { x -> original.getPixel((l + x).coerceIn(0, w - 1), botY) }
    val rawLeft = IntArray(rectH) { y -> original.getPixel(leftX, (t + y).coerceIn(0, h - 1)) }
    val rawRight = IntArray(rectH) { y -> original.getPixel(rightX, (t + y).coerceIn(0, h - 1)) }

    val allR = mutableListOf<Int>(); val allG = mutableListOf<Int>(); val allB = mutableListOf<Int>()
    fun collect(arr: IntArray) {
        val step = max(1, arr.size / 15)
        for (i in arr.indices step step) {
            allR.add(Color.red(arr[i])); allG.add(Color.green(arr[i])); allB.add(Color.blue(arr[i]))
        }
    }
    collect(rawTop); collect(rawBot); collect(rawLeft); collect(rawRight)
    allR.sort(); allG.sort(); allB.sort()
    val medR = if (allR.isNotEmpty()) allR[allR.size / 2] else 20
    val medG = if (allG.isNotEmpty()) allG[allG.size / 2] else 20
    val medB = if (allB.isNotEmpty()) allB[allB.size / 2] else 20
    val medColor = Color.rgb(medR, medG, medB)

    fun cleanAndSmoothEdge(raw: IntArray): Triple<FloatArray, FloatArray, FloatArray> {
        val n = raw.size
        val cR = FloatArray(n); val cG = FloatArray(n); val cB = FloatArray(n)
        var lastValid = medColor
        for (i in 0 until n) {
            val px = raw[i]
            val diff = abs(Color.red(px) - medR) + abs(Color.green(px) - medG) + abs(Color.blue(px) - medB)
            val usePx = if (diff < 85) { lastValid = px; px } else lastValid
            cR[i] = Color.red(usePx).toFloat(); cG[i] = Color.green(usePx).toFloat(); cB[i] = Color.blue(usePx).toFloat()
        }
        val sR = FloatArray(n); val sG = FloatArray(n); val sB = FloatArray(n)
        val rad = 6
        for (i in 0 until n) {
            var rSum = 0f; var gSum = 0f; var bSum = 0f; var cnt = 0
            for (k in max(0, i - rad)..min(n - 1, i + rad)) {
                rSum += cR[k]; gSum += cG[k]; bSum += cB[k]; cnt++
            }
            sR[i] = rSum / cnt; sG[i] = gSum / cnt; sB[i] = bSum / cnt
        }
        return Triple(sR, sG, sB)
    }

    val (tR, tG, tB) = cleanAndSmoothEdge(rawTop)
    val (bR, bG, bB) = cleanAndSmoothEdge(rawBot)
    val (lR, lG, lB) = cleanAndSmoothEdge(rawLeft)
    val (rR, rG, rB) = cleanAndSmoothEdge(rawRight)

    val tlR = (tR[0] + lR[0]) * 0.5f; val tlG = (tG[0] + lG[0]) * 0.5f; val tlB = (tB[0] + lB[0]) * 0.5f
    val trR = (tR[rectW - 1] + rR[0]) * 0.5f; val trG = (tG[rectW - 1] + rG[0]) * 0.5f; val trB = (tB[rectW - 1] + rB[0]) * 0.5f
    val blR = (bR[0] + lR[rectH - 1]) * 0.5f; val blG = (bG[0] + lG[rectH - 1]) * 0.5f; val blB = (bB[0] + lB[rectH - 1]) * 0.5f
    val brR = (bR[rectW - 1] + rR[rectH - 1]) * 0.5f; val brG = (bG[rectW - 1] + rG[rectH - 1]) * 0.5f; val brB = (bB[rectW - 1] + rB[rectH - 1]) * 0.5f

    val pixels = IntArray(rectW * rectH)
    for (y in 0 until rectH) {
        val v = if (rectH > 1) y.toFloat() / (rectH - 1) else 0.5f
        val oneMinusV = 1f - v
        val distY = min(y, rectH - 1 - y)
        for (x in 0 until rectW) {
            val u = if (rectW > 1) x.toFloat() / (rectW - 1) else 0.5f
            val oneMinusU = 1f - u

            val cR = oneMinusV * tR[x] + v * bR[x] + oneMinusU * lR[y] + u * rR[y] - (oneMinusU * oneMinusV * tlR + u * oneMinusV * trR + oneMinusU * v * blR + u * v * brR)
            val cG = oneMinusV * tG[x] + v * bG[x] + oneMinusU * lG[y] + u * rG[y] - (oneMinusU * oneMinusV * tlG + u * oneMinusV * trG + oneMinusU * v * blG + u * v * brG)
            val cB = oneMinusV * tB[x] + v * bB[x] + oneMinusU * lB[y] + u * rB[y] - (oneMinusU * oneMinusV * tlB + u * oneMinusV * trB + oneMinusU * v * blB + u * v * brB)

            val minDist = min(min(x, rectW - 1 - x), distY)
            val alpha = if (feather > 0 && minDist < feather) (((minDist + 1f) / (feather + 1f)) * 255f).toInt().coerceIn(0, 255) else 255

            pixels[y * rectW + x] = Color.argb(alpha, cR.toInt().coerceIn(0, 255), cG.toInt().coerceIn(0, 255), cB.toInt().coerceIn(0, 255))
        }
    }
    patch.setPixels(pixels, 0, rectW, 0, 0, rectW, rectH)
    return Pair(Rect(l, t, r, b), patch)
}

fun resolveTypeface(config: TextEditConfig, customTypeface: Typeface?): Typeface {
    if (config.fontFamily == "CUSTOM" && customTypeface != null) return customTypeface
    return SystemFontCache.getFont(config.fontFamily)
}

fun drawReplacementOnCanvas(
    canvas: Canvas,
    bitmapWidth: Int,
    bitmapHeight: Int,
    element: OcrElement,
    config: TextEditConfig,
    seamlessPatch: Pair<Rect, Bitmap>?,
    customTypeface: Typeface?,
    eraseOnly: Boolean
) {
    val bounds = element.androidRect
    if (config.useSeamlessBg && seamlessPatch != null) {
        canvas.drawBitmap(seamlessPatch.second, seamlessPatch.first.left.toFloat(), seamlessPatch.first.top.toFloat(), null)
    } else {
        val eraserPaint = Paint().apply { color = config.bgColor; style = Paint.Style.FILL }
        canvas.drawRect(
            Rect(max(0, bounds.left - config.padLeft), max(0, bounds.top - config.padVertical), min(bitmapWidth, bounds.right + config.padRight), min(bitmapHeight, bounds.bottom + config.padVertical)),
            eraserPaint
        )
    }
    if (eraseOnly || config.text.isEmpty()) return

    val baseTf = resolveTypeface(config, customTypeface)
    val autoWeightStroke = when {
        config.fontWeight >= 900 -> config.textSize * 0.045f
        config.fontWeight >= 700 -> config.textSize * 0.024f
        config.fontWeight >= 600 -> config.textSize * 0.014f
        config.fontWeight >= 500 -> config.textSize * 0.007f
        else -> 0f
    }
    val totalStroke = config.strokeWidth + autoWeightStroke

    val textPaint = Paint().apply {
        isAntiAlias = true
        isSubpixelText = true
        textSize = config.textSize
        typeface = baseTf
        letterSpacing = config.letterSpacing
        textScaleX = if (config.fontFamily == "CONDENSED") config.scaleX * 0.86f else config.scaleX
        isUnderlineText = config.isUnderline
        isFakeBoldText = config.fontWeight >= 700
        textSkewX = if (config.isItalic) -0.22f else 0f

        if (totalStroke > 0.05f) {
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = totalStroke
        } else {
            style = Paint.Style.FILL
        }
        if (config.hasShadow) setShadowLayer(4f, 1.5f, 1.5f, Color.argb(140, 0, 0, 0))
    }

    val textX = element.inkLeft.toFloat() + config.offsetX
    val textY = element.inkCenterY.toFloat() - (textPaint.descent() + textPaint.ascent()) / 2f + config.offsetY
    val measuredW = max(10f, textPaint.measureText(config.text))

    if (config.useGradientText) {
        textPaint.shader = LinearGradient(textX, textY, textX + measuredW, textY, config.textColorStart, config.textColorEnd, Shader.TileMode.CLAMP)
    } else {
        textPaint.shader = null
        textPaint.color = config.textColorStart
    }
    textPaint.alpha = config.alpha
    canvas.drawText(config.text, textX, textY, textPaint)
}

fun detectOriginalStyle(bitmap: Bitmap, bounds: Rect, originalText: String): TextEditConfig {
    val w = bitmap.width; val h = bitmap.height
    val left = max(0, bounds.left); val top = max(0, bounds.top)
    val right = min(w - 1, bounds.right); val bottom = min(h - 1, bounds.bottom)
    val boxW = max(1, right - left)

    val edgePixels = mutableListOf<Int>()
    for (x in left..right step max(1, boxW / 10)) {
        if (top - 4 >= 0) edgePixels.add(bitmap.getPixel(x, top - 4))
        if (bottom + 4 < h) edgePixels.add(bitmap.getPixel(x, bottom + 4))
    }
    val bgColor = if (edgePixels.isNotEmpty()) edgePixels[edgePixels.size / 2] else Color.BLACK
    val bgR = Color.red(bgColor); val bgG = Color.green(bgColor); val bgB = Color.blue(bgColor)
    val bgBright = (bgR + bgG + bgB) / 3
    val isDarkBg = bgBright < 128

    var lR = 0L; var lG = 0L; var lB = 0L; var lCount = 0
    var rR = 0L; var rG = 0L; var rB = 0L; var rCount = 0
    var totalTextPx = 0; var totalSampled = 0
    val leftLimit = left + (boxW * 0.35f).toInt()
    val rightStart = right - (boxW * 0.35f).toInt()

    for (y in top..bottom step 2) {
        for (x in left..right step 2) {
            val px = bitmap.getPixel(x, y)
            totalSampled++
            val pR = Color.red(px); val pG = Color.green(px); val pB = Color.blue(px)
            val diff = abs(pR - bgR) + abs(pG - bgG) + abs(pB - bgB)
            val pxBright = (pR + pG + pB) / 3
            val validTextTone = if (isDarkBg) pxBright > bgBright + 25 else pxBright < bgBright - 25

            if (diff > 55 && validTextTone) {
                totalTextPx++
                if (x <= leftLimit) { lR += pR; lG += pG; lB += pB; lCount++ }
                if (x >= rightStart) { rR += pR; rG += pG; rB += pB; rCount++ }
            }
        }
    }

    val fallback = if (isDarkBg) Color.WHITE else Color.BLACK
    val startColor = if (lCount > 4) Color.rgb((lR / lCount).toInt(), (lG / lCount).toInt(), (lB / lCount).toInt()) else fallback
    val endColor = if (rCount > 4) Color.rgb((rR / rCount).toInt(), (rG / rCount).toInt(), (rB / rCount).toInt()) else startColor
    val gradDiff = abs(Color.red(startColor) - Color.red(endColor)) +
            abs(Color.green(startColor) - Color.green(endColor)) +
            abs(Color.blue(startColor) - Color.blue(endColor))
    val isGradient = gradDiff > 75

    val inkRatio = if (totalSampled > 0) totalTextPx.toFloat() / totalSampled.toFloat() else 0f
    val detectedWeight = when { inkRatio > 0.42f -> 700; inkRatio > 0.34f -> 500; else -> 400 }

    val testPaint = Paint().apply { isAntiAlias = true; typeface = SystemFontCache.getFont("SANS") }
    var bestSize = bounds.height().toFloat() * 0.78f
    val measuredBounds = Rect()
    testPaint.textSize = bestSize
    testPaint.getTextBounds(originalText, 0, originalText.length, measuredBounds)
    if (measuredBounds.height() > 0) bestSize *= (bounds.height().toFloat() / measuredBounds.height().toFloat()) * 0.82f

    return TextEditConfig(
        text = originalText, bgColor = bgColor, useSeamlessBg = true,
        textColorStart = startColor, textColorEnd = endColor, useGradientText = isGradient,
        textSize = bestSize.coerceIn(12f, 220f), fontWeight = detectedWeight,
        padLeft = max(4, (bounds.height() * 0.06f).toInt()).coerceAtMost(12),
        padRight = max(4, (bounds.height() * 0.06f).toInt()).coerceAtMost(12),
        padVertical = max(4, (bounds.height() * 0.06f).toInt()).coerceAtMost(12),
        featherRadius = 6
    )
}

fun saveImageToGallery(context: Context, bitmap: Bitmap, format: String = "PNG"): Uri? {
    val ext = when (format) { "JPG" -> "jpg"; "WEBP" -> "webp"; else -> "png" }
    val mime = when (format) { "JPG" -> "image/jpeg"; "WEBP" -> "image/webp"; else -> "image/png" }
    val compressFmt = when (format) {
        "JPG" -> Bitmap.CompressFormat.JPEG
        "WEBP" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        else -> Bitmap.CompressFormat.PNG
    }
    val quality = if (format == "PNG") 100 else 94
    val fileName = "ScreenshotPro_${System.currentTimeMillis()}.$ext"

    return try {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        uri?.let {
            val outputStream: OutputStream? = context.contentResolver.openOutputStream(it)
            outputStream?.use { stream -> bitmap.compress(compressFmt, quality, stream) }
        }
        uri
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

fun runOcr(bitmap: Bitmap, onResult: (List<OcrElement>) -> Unit) {
    val recognizer = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    recognizer.process(InputImage.fromBitmap(bitmap, 0))
        .addOnSuccessListener { visionText ->
            val elements = mutableListOf<OcrElement>()
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val baseBounds = line.boundingBox
                    if (line.text.isNotBlank() && baseBounds != null) {
                        val unionRect = Rect(baseBounds)
                        for (word in line.elements) word.boundingBox?.let { unionRect.union(it) }

                        var fixedText = line.text.trim()
                            .replace(Regex("^(र|र्|रू|¥)\\s*(?=\\d)"), "₹")
                            .replace(Regex("\\s(र|र्|¥)\\s*(?=\\d)"), " ₹")

                        if (fixedText.isNotEmpty() && fixedText.first().isDigit() && !fixedText.startsWith("₹")) {
                            val missedSymbolW = detectMissedLeftSymbolWidth(bitmap, unionRect)
                            if (missedSymbolW > 0) {
                                unionRect.left = max(0, unionRect.left - missedSymbolW - 4)
                                fixedText = "₹$fixedText"
                            }
                        }

                        val tightInkRect = expandRectToCoverInk(bitmap, unionRect)

                        val boxPadX = max(4, (tightInkRect.height() * 0.06f).toInt()).coerceAtMost(10)
                        val boxPadY = max(3, (tightInkRect.height() * 0.05f).toInt()).coerceAtMost(8)
                        val finalBoxRect = Rect(
                            max(0, tightInkRect.left - boxPadX),
                            max(0, tightInkRect.top - boxPadY),
                            min(bitmap.width, tightInkRect.right + boxPadX),
                            min(bitmap.height, tightInkRect.bottom + boxPadY)
                        )

                        elements.add(
                            OcrElement(
                                text = fixedText,
                                androidRect = finalBoxRect,
                                inkLeft = tightInkRect.left,
                                inkCenterY = tightInkRect.centerY()
                            )
                        )
                    }
                }
            }
            onResult(elements)
        }
        .addOnFailureListener { e ->
            Log.e("OCR", "Failed", e)
            onResult(emptyList())
        }
}

fun expandRectToCoverInk(bitmap: Bitmap, base: Rect): Rect {
    val w = bitmap.width
    val h = bitmap.height
    val boxH = max(10, base.height())

    val sampleX = base.centerX().coerceIn(0, w - 1)
    val bgTop = bitmap.getPixel(sampleX, max(0, base.top - 4))
    val bgBot = bitmap.getPixel(sampleX, min(h - 1, base.bottom + 4))
    val bgR = (Color.red(bgTop) + Color.red(bgBot)) / 2
    val bgG = (Color.green(bgTop) + Color.green(bgBot)) / 2
    val bgB = (Color.blue(bgTop) + Color.blue(bgBot)) / 2
    val bgBright = (bgR + bgG + bgB) / 3
    val isDarkBg = bgBright < 128

    fun isInk(x: Int, y: Int): Boolean {
        val px = bitmap.getPixel(x.coerceIn(0, w - 1), y.coerceIn(0, h - 1))
        val pR = Color.red(px); val pG = Color.green(px); val pB = Color.blue(px)
        val diff = abs(pR - bgR) + abs(pG - bgG) + abs(pB - bgB)
        val pxBright = (pR + pG + pB) / 3
        val validTone = if (isDarkBg) pxBright > bgBright + 22 else pxBright < bgBright - 22
        return diff > 45 && validTone
    }

    var l = base.left.coerceIn(0, w - 1)
    var r = base.right.coerceIn(0, w - 1)
    var t = base.top.coerceIn(0, h - 1)
    var b = base.bottom.coerceIn(0, h - 1)

    val maxExpandX = min(50, (boxH * 0.40f).toInt())
    val maxExpandY = min(30, (boxH * 0.22f).toInt())

    var step = 0
    while (l > 0 && step < maxExpandX) {
        var inkCnt = 0; var totalCnt = 0
        for (y in t..b step 2) { totalCnt++; if (isInk(l - 1, y)) inkCnt++ }
        if (inkCnt > 0 && inkCnt < (totalCnt * 0.85f)) { l--; step++ } else break
    }

    step = 0
    while (r < w - 1 && step < maxExpandX) {
        var inkCnt = 0; var totalCnt = 0
        for (y in t..b step 2) { totalCnt++; if (isInk(r + 1, y)) inkCnt++ }
        if (inkCnt > 0 && inkCnt < (totalCnt * 0.85f)) { r++; step++ } else break
    }

    step = 0
    while (t > 0 && step < maxExpandY) {
        var inkCnt = 0; var totalCnt = 0
        for (x in l..r step 2) { totalCnt++; if (isInk(x, t - 1)) inkCnt++ }
        if (inkCnt > 0 && inkCnt < (totalCnt * 0.85f)) { t--; step++ } else break
    }

    step = 0
    while (b < h - 1 && step < maxExpandY) {
        var inkCnt = 0; var totalCnt = 0
        for (x in l..r step 2) { totalCnt++; if (isInk(x, b + 1)) inkCnt++ }
        if (inkCnt > 0 && inkCnt < (totalCnt * 0.85f)) { b++; step++ } else break
    }

    return Rect(l, t, r, b)
}

fun detectMissedLeftSymbolWidth(bitmap: Bitmap, rect: Rect): Int {
    val w = bitmap.width
    val h = bitmap.height
    val boxH = rect.height()
    if (boxH < 10 || rect.left < 6) return 0

    val sampleX = rect.centerX().coerceIn(0, w - 1)
    val bgTop = bitmap.getPixel(sampleX, max(0, rect.top - 4))
    val bgR = Color.red(bgTop)
    val bgG = Color.green(bgTop)
    val bgB = Color.blue(bgTop)
    val bgBright = (bgR + bgG + bgB) / 3
    val isDarkBg = bgBright < 128

    val maxScan = min(rect.left, (boxH * 1.15f).toInt())
    var inkCols = 0
    var furthestDist = 0
    var emptyStreakAfterInk = 0

    for (dist in 2..maxScan) {
        val x = rect.left - dist
        var colInk = 0
        var totalRows = 0
        for (y in rect.top..rect.bottom step 2) {
            totalRows++
            val px = bitmap.getPixel(x, y.coerceIn(0, h - 1))
            val pR = Color.red(px); val pG = Color.green(px); val pB = Color.blue(px)
            val diff = abs(pR - bgR) + abs(pG - bgG) + abs(pB - bgB)
            val pxBright = (pR + pG + pB) / 3
            val validTone = if (isDarkBg) pxBright > bgBright + 22 else pxBright < bgBright - 22
            if (diff > 45 && validTone) colInk++
        }

        if (totalRows > 0 && colInk >= totalRows * 0.85f) break

        if (colInk >= 2) {
            inkCols++
            furthestDist = dist
            emptyStreakAfterInk = 0
        } else if (inkCols > 0) {
            emptyStreakAfterInk++
            if (emptyStreakAfterInk > max(4, (boxH * 0.18f).toInt())) break
        }
    }

    return if (inkCols >= 2) furthestDist else 0
}

data class FitTransform(val scale: Float, val offsetX: Float, val offsetY: Float)

fun getFitTransform(imageWidth: Int, imageHeight: Int, canvasSize: Size): FitTransform {
    val imageRatio = imageWidth.toFloat() / imageHeight.toFloat()
    val canvasRatio = canvasSize.width / canvasSize.height
    return if (canvasRatio > imageRatio) {
        val scale = canvasSize.height / imageHeight
        FitTransform(scale, (canvasSize.width - imageWidth * scale) / 2f, 0f)
    } else {
        val scale = canvasSize.width / imageWidth
        FitTransform(scale, 0f, (canvasSize.height - imageHeight * scale) / 2f)
    }
}

fun scaleRectToFit(rect: Rect, imageWidth: Int, imageHeight: Int, canvasSize: Size): androidx.compose.ui.geometry.Rect {
    val t = getFitTransform(imageWidth, imageHeight, canvasSize)
    return androidx.compose.ui.geometry.Rect(
        left = rect.left * t.scale + t.offsetX,
        top = rect.top * t.scale + t.offsetY,
        right = rect.right * t.scale + t.offsetX,
        bottom = rect.bottom * t.scale + t.offsetY
    )
}