package com.example.screenshoteditorpro

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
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
import kotlin.math.max
import kotlin.math.min

data class OcrElement(
    val text: String,
    val androidRect: Rect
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
    val padLeft: Int = 12,
    val padRight: Int = 12,
    val padVertical: Int = 10,
    val featherRadius: Int = 8,
    val alpha: Int = 255
)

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

    var imageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var undoStack by remember { mutableStateOf<List<Pair<Bitmap, List<OcrElement>>>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Choose a screenshot to start.") }
    var ocrElements by remember { mutableStateOf<List<OcrElement>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var showBoxes by remember { mutableStateOf(true) }
    var isRemoveMode by remember { mutableStateOf(false) }

    var selectedElement by remember { mutableStateOf<OcrElement?>(null) }
    var editConfig by remember { mutableStateOf(TextEditConfig()) }
    var activeTab by remember { mutableStateOf(0) } // 0: Font, 1: Style, 2: Color, 3: Pos/BG
    var zoomLevel by remember { mutableStateOf(1f) }
    var customTypeface by remember { mutableStateOf<Typeface?>(null) }
    var customFontName by remember { mutableStateOf("Load .ttf") }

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

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            isLoading = true
            statusText = "Scanning text..."
            ocrElements = emptyList()
            selectedElement = null
            undoStack = emptyList()
            isRemoveMode = false
            zoomLevel = 1f

            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                    withContext(Dispatchers.Main) {
                        imageBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                        isLoading = false
                        runOcr(imageBitmap!!) { elements ->
                            ocrElements = elements
                            statusText = if (elements.isEmpty()) "No text found." else "Tap a box to Edit, or turn on Remove Mode."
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
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                val loadedTf = Typeface.createFromFile(tempFile)
                customTypeface = loadedTf
                customFontName = "Custom ✓"
                editConfig = editConfig.copy(fontFamily = "CUSTOM")
                Toast.makeText(context, "Custom font applied!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Please select a valid .ttf or .otf file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        // --- TOP COMPACT HEADER ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Screenshot Editor Pro",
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
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (selectedElement != null) {
                        FilledTonalButton(
                            onClick = {
                                zoomLevel = when (zoomLevel) {
                                    1f -> 2f
                                    2f -> 3f
                                    else -> 1f
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("${zoomLevel.toInt()}x", fontSize = 11.sp)
                        }
                    } else {
                        // DIRECT 1-TAP REMOVE MODE TOGGLE
                        Button(
                            onClick = {
                                isRemoveMode = !isRemoveMode
                                showBoxes = true
                                statusText = if (isRemoveMode) "REMOVE MODE: Tap any red box to erase!" else "EDIT MODE: Tap any blue box to edit."
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRemoveMode) androidx.compose.ui.graphics.Color(0xFFEF4444) else androidx.compose.ui.graphics.Color(0xFF1E293B)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(
                                if (isRemoveMode) "Remove: ON" else "Remove Mode",
                                fontSize = 11.sp,
                                color = androidx.compose.ui.graphics.Color.White
                            )
                        }
                    }

                    if (undoStack.isNotEmpty() && selectedElement == null) {
                        FilledTonalButton(
                            onClick = {
                                val lastState = undoStack.last()
                                imageBitmap = lastState.first
                                ocrElements = lastState.second
                                undoStack = undoStack.dropLast(1)
                                statusText = "Undo done."
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Undo", fontSize = 11.sp)
                        }
                    }

                    FilledTonalButton(
                        onClick = { showBoxes = !showBoxes },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(if (showBoxes) "Hide" else "Show", fontSize = 11.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (imageBitmap == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
        } else {
            val bmp = imageBitmap!!

            val zoomTranslation = remember(selectedElement, zoomLevel, canvasSize, bmp) {
                val sel = selectedElement
                if (sel != null && zoomLevel > 1f && canvasSize.width > 0f) {
                    val scaledRect = scaleRectToFit(sel.androidRect, bmp.width, bmp.height, canvasSize)
                    Offset(
                        x = (canvasSize.width / 2f - scaledRect.center.x) * zoomLevel,
                        y = (canvasSize.height / 2f - scaledRect.center.y) * zoomLevel
                    )
                } else {
                    Offset.Zero
                }
            }

            // --- TOP LIVE PREVIEW AREA ---
            Box(
                modifier = Modifier
                    .weight(if (selectedElement != null) 0.44f else 1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clipToBounds()
                    .background(androidx.compose.ui.graphics.Color.Black)
                    .onGloballyPositioned { layoutCoordinates ->
                        canvasSize = layoutCoordinates.size.toSize()
                    },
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
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Screenshot Preview",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )

                    ComposeCanvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(ocrElements, canvasSize, zoomLevel, isRemoveMode) {
                                detectTapGestures { offset ->
                                    if (zoomLevel > 1f) return@detectTapGestures
                                    val tapped = ocrElements.find { element ->
                                        val scaledRect = scaleRectToFit(
                                            element.androidRect, bmp.width, bmp.height, canvasSize
                                        )
                                        scaledRect.contains(offset)
                                    }
                                    if (tapped != null) {
                                        if (isRemoveMode) {
                                            // INSTANT 1-TAP TEXT REMOVAL
                                            undoStack = undoStack + Pair(bmp.copy(Bitmap.Config.ARGB_8888, true), ocrElements)
                                            val updated = bmp.copy(Bitmap.Config.ARGB_8888, true)
                                            val canvas = Canvas(updated)
                                            val padX = max(10, (tapped.androidRect.height() * 0.14f).toInt()).coerceAtMost(24)
                                            val padY = max(8, (tapped.androidRect.height() * 0.12f).toInt()).coerceAtMost(18)
                                            val patch = createCoonsSeamlessPatch(
                                                original = updated,
                                                bounds = tapped.androidRect,
                                                padLeft = padX,
                                                padTop = padY,
                                                padRight = padX,
                                                padBottom = padY,
                                                feather = 8
                                            )
                                            canvas.drawBitmap(patch.second, patch.first.left.toFloat(), patch.first.top.toFloat(), null)
                                            imageBitmap = updated
                                            ocrElements = ocrElements.filter { it != tapped }
                                            statusText = "Removed: ${tapped.text}"
                                        } else {
                                            val detected = detectOriginalStyle(bmp, tapped.androidRect, tapped.text)
                                            selectedElement = tapped
                                            editConfig = detected
                                            activeTab = 0
                                            zoomLevel = 1f
                                            statusText = "Editing: ${tapped.text}"
                                        }
                                    }
                                }
                            }
                    ) {
                        if (canvasSize.width > 0 && canvasSize.height > 0) {
                            val transform = getFitTransform(bmp.width, bmp.height, canvasSize)
                            val currentSel = selectedElement

                            // 1. LIVE PREVIEW
                            if (currentSel != null) {
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.save()
                                    canvas.nativeCanvas.translate(transform.offsetX, transform.offsetY)
                                    canvas.nativeCanvas.scale(transform.scale, transform.scale)
                                    drawReplacementOnCanvas(
                                        canvas = canvas.nativeCanvas,
                                        bitmapWidth = bmp.width,
                                        bitmapHeight = bmp.height,
                                        bounds = currentSel.androidRect,
                                        config = editConfig,
                                        seamlessPatch = bgPatchPair,
                                        customTypeface = customTypeface,
                                        eraseOnly = false
                                    )
                                    canvas.nativeCanvas.restore()
                                }

                                if (activeTab == 3) {
                                    val eraseRect = Rect(
                                        max(0, currentSel.androidRect.left - editConfig.padLeft),
                                        max(0, currentSel.androidRect.top - editConfig.padVertical),
                                        min(bmp.width, currentSel.androidRect.right + editConfig.padRight),
                                        min(bmp.height, currentSel.androidRect.bottom + editConfig.padVertical)
                                    )
                                    val scaledErase = scaleRectToFit(eraseRect, bmp.width, bmp.height, canvasSize)
                                    drawRect(
                                        color = androidx.compose.ui.graphics.Color(0xFF10B981).copy(alpha = 0.7f),
                                        topLeft = Offset(scaledErase.left, scaledErase.top),
                                        size = Size(scaledErase.width, scaledErase.height),
                                        style = Stroke(width = 1.5f)
                                    )
                                }
                            }

                            // 2. OCR BOXES (Red in Remove Mode, Blue in Edit Mode)
                            if (showBoxes && currentSel == null) {
                                val boxColor = if (isRemoveMode) {
                                    androidx.compose.ui.graphics.Color(0xFFEF4444)
                                } else {
                                    androidx.compose.ui.graphics.Color(0xFF38BDF8)
                                }
                                ocrElements.forEach { element ->
                                    val scaledRect = scaleRectToFit(
                                        element.androidRect, bmp.width, bmp.height, canvasSize
                                    )
                                    drawRect(
                                        color = boxColor.copy(alpha = 0.18f),
                                        topLeft = Offset(scaledRect.left, scaledRect.top),
                                        size = Size(scaledRect.width, scaledRect.height)
                                    )
                                    drawRect(
                                        color = boxColor,
                                        topLeft = Offset(scaledRect.left, scaledRect.top),
                                        size = Size(scaledRect.width, scaledRect.height),
                                        style = Stroke(width = 2f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // --- BOTTOM PRO EDITOR PANEL ---
            if (selectedElement != null) {
                Column(
                    modifier = Modifier
                        .weight(0.56f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color(0xFF141C2E))
                        .padding(10.dp)
                ) {
                    // Action Row: Remove Text | Cancel | Apply
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val sel = selectedElement
                                if (sel != null) {
                                    undoStack = undoStack + Pair(bmp.copy(Bitmap.Config.ARGB_8888, true), ocrElements)
                                    val updated = bmp.copy(Bitmap.Config.ARGB_8888, true)
                                    val canvas = Canvas(updated)
                                    drawReplacementOnCanvas(
                                        canvas = canvas,
                                        bitmapWidth = updated.width,
                                        bitmapHeight = updated.height,
                                        bounds = sel.androidRect,
                                        config = editConfig,
                                        seamlessPatch = bgPatchPair,
                                        customTypeface = customTypeface,
                                        eraseOnly = true
                                    )
                                    imageBitmap = updated
                                    ocrElements = ocrElements.filter { it != sel }
                                    selectedElement = null
                                    zoomLevel = 1f
                                    statusText = "Text removed cleanly!"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFFEF4444)),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Remove Text", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                onClick = {
                                    selectedElement = null
                                    zoomLevel = 1f
                                    statusText = "Cancelled."
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Cancel", color = androidx.compose.ui.graphics.Color.Gray, fontSize = 11.sp)
                            }
                            Button(
                                onClick = {
                                    val sel = selectedElement
                                    if (sel != null) {
                                        undoStack = undoStack + Pair(bmp.copy(Bitmap.Config.ARGB_8888, true), ocrElements)
                                        val updated = bmp.copy(Bitmap.Config.ARGB_8888, true)
                                        val canvas = Canvas(updated)
                                        drawReplacementOnCanvas(
                                            canvas = canvas,
                                            bitmapWidth = updated.width,
                                            bitmapHeight = updated.height,
                                            bounds = sel.androidRect,
                                            config = editConfig,
                                            seamlessPatch = bgPatchPair,
                                            customTypeface = customTypeface,
                                            eraseOnly = false
                                        )
                                        imageBitmap = updated
                                        ocrElements = ocrElements.map {
                                            if (it == sel) it.copy(text = editConfig.text) else it
                                        }
                                        selectedElement = null
                                        zoomLevel = 1f
                                        statusText = "Applied! Tap Save when done."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981)),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Apply", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Tab Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Font", "Style", "Color", "Pos / BG").forEachIndexed { index, title ->
                            val selected = activeTab == index
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) androidx.compose.ui.graphics.Color(0xFF38BDF8)
                                        else androidx.compose.ui.graphics.Color(0xFF1E293B)
                                    )
                                    .clickable { activeTab = index }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    color = if (selected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (activeTab) {
                            0 -> {
                                OutlinedTextField(
                                    value = editConfig.text,
                                    onValueChange = { editConfig = editConfig.copy(text = it) },
                                    label = { Text("Edit Text", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Font Family", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "SANS" to "Sans",
                                        "MONO" to "Mono",
                                        "SERIF" to "Serif",
                                        "CONDENSED" to "Condensed",
                                        "CASUAL" to "Casual",
                                        "CURSIVE" to "Cursive"
                                    ).forEach { (key, label) ->
                                        FilterChip(
                                            selected = editConfig.fontFamily == key,
                                            onClick = { editConfig = editConfig.copy(fontFamily = key) },
                                            label = { Text(label, fontSize = 11.sp) }
                                        )
                                    }
                                    FilterChip(
                                        selected = editConfig.fontFamily == "CUSTOM",
                                        onClick = { fontPickerLauncher.launch(arrayOf("*/*")) },
                                        label = { Text("+ $customFontName", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF38BDF8)) }
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("Font Weight", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        300 to "Light",
                                        400 to "Regular",
                                        500 to "Medium",
                                        600 to "SemiBold",
                                        700 to "Bold",
                                        900 to "Black"
                                    ).forEach { (wVal, label) ->
                                        FilterChip(
                                            selected = editConfig.fontWeight == wVal,
                                            onClick = { editConfig = editConfig.copy(fontWeight = wVal) },
                                            label = { Text(label, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }

                            1 -> {
                                CompactSlider(
                                    label = "Font Size: ${editConfig.textSize.toInt()} px",
                                    value = editConfig.textSize,
                                    range = 10f..220f,
                                    onChange = { editConfig = editConfig.copy(textSize = it) }
                                )
                                CompactSlider(
                                    label = "Letter Spacing: ${String.format("%.2f", editConfig.letterSpacing)}",
                                    value = editConfig.letterSpacing,
                                    range = -0.15f..0.45f,
                                    onChange = { editConfig = editConfig.copy(letterSpacing = it) }
                                )
                                CompactSlider(
                                    label = "Width Stretch: ${String.format("%.2f", editConfig.scaleX)}x",
                                    value = editConfig.scaleX,
                                    range = 0.65f..1.45f,
                                    onChange = { editConfig = editConfig.copy(scaleX = it) }
                                )
                                CompactSlider(
                                    label = "Micro-Bold Stroke: ${String.format("%.1f", editConfig.strokeWidth)} px",
                                    value = editConfig.strokeWidth,
                                    range = 0f..5f,
                                    onChange = { editConfig = editConfig.copy(strokeWidth = it) }
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = editConfig.isItalic,
                                        onClick = { editConfig = editConfig.copy(isItalic = !editConfig.isItalic) },
                                        label = { Text("Italic", fontSize = 11.sp) }
                                    )
                                    FilterChip(
                                        selected = editConfig.isUnderline,
                                        onClick = { editConfig = editConfig.copy(isUnderline = !editConfig.isUnderline) },
                                        label = { Text("Underline", fontSize = 11.sp) }
                                    )
                                    FilterChip(
                                        selected = editConfig.hasShadow,
                                        onClick = { editConfig = editConfig.copy(hasShadow = !editConfig.hasShadow) },
                                        label = { Text("Shadow", fontSize = 11.sp) }
                                    )
                                }
                            }

                            2 -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Gradient Text (Left → Right)", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                                    Switch(
                                        checked = editConfig.useGradientText,
                                        onCheckedChange = { editConfig = editConfig.copy(useGradientText = it) }
                                    )
                                }

                                ColorEditorBlock(
                                    title = if (editConfig.useGradientText) "Start Color (Left)" else "Text Color",
                                    color = editConfig.textColorStart,
                                    onColorChange = { editConfig = editConfig.copy(textColorStart = it) }
                                )

                                if (editConfig.useGradientText) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    ColorEditorBlock(
                                        title = "End Color (Right)",
                                        color = editConfig.textColorEnd,
                                        onColorChange = { editConfig = editConfig.copy(textColorEnd = it) }
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                CompactSlider(
                                    label = "Text Opacity: ${(editConfig.alpha * 100) / 255}%",
                                    value = editConfig.alpha.toFloat(),
                                    range = 50f..255f,
                                    onChange = { editConfig = editConfig.copy(alpha = it.toInt()) }
                                )
                            }

                            3 -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Zero-Seam Coons BG", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                                    Switch(
                                        checked = editConfig.useSeamlessBg,
                                        onCheckedChange = { editConfig = editConfig.copy(useSeamlessBg = it) }
                                    )
                                }

                                CompactSlider(
                                    label = "Move Left / Right (X): ${editConfig.offsetX.toInt()} px",
                                    value = editConfig.offsetX,
                                    range = -50f..50f,
                                    onChange = { editConfig = editConfig.copy(offsetX = it) }
                                )
                                CompactSlider(
                                    label = "Move Up / Down (Y): ${editConfig.offsetY.toInt()} px",
                                    value = editConfig.offsetY,
                                    range = -40f..40f,
                                    onChange = { editConfig = editConfig.copy(offsetY = it) }
                                )
                                CompactSlider(
                                    label = "Edge Softness (Feather): ${editConfig.featherRadius} px",
                                    value = editConfig.featherRadius.toFloat(),
                                    range = 0f..24f,
                                    onChange = { editConfig = editConfig.copy(featherRadius = it.toInt()) }
                                )
                                CompactSlider(
                                    label = "Erase Left Edge: ${editConfig.padLeft} px",
                                    value = editConfig.padLeft.toFloat(),
                                    range = 0f..50f,
                                    onChange = { editConfig = editConfig.copy(padLeft = it.toInt()) }
                                )
                                CompactSlider(
                                    label = "Erase Right Edge: ${editConfig.padRight} px",
                                    value = editConfig.padRight.toFloat(),
                                    range = 0f..50f,
                                    onChange = { editConfig = editConfig.copy(padRight = it.toInt()) }
                                )
                                CompactSlider(
                                    label = "Erase Top / Bottom: ${editConfig.padVertical} px",
                                    value = editConfig.padVertical.toFloat(),
                                    range = 0f..35f,
                                    onChange = { editConfig = editConfig.copy(padVertical = it.toInt()) }
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            imageBitmap = null
                            ocrElements = emptyList()
                            selectedElement = null
                            undoStack = emptyList()
                            isRemoveMode = false
                            zoomLevel = 1f
                            statusText = "Choose a screenshot to start."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Change Image")
                    }

                    Button(
                        onClick = {
                            saveImageToGallery(context, bmp)
                            statusText = "Saved to Gallery!"
                            Toast.makeText(context, "Image saved to Gallery!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF38BDF8)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save Image", color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (isLoading) {
            CircularProgressIndicator(
                color = androidx.compose.ui.graphics.Color.Cyan,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp)
            )
        }
    }
}

@Composable
fun ColorEditorBlock(title: String, color: Int, onColorChange: (Int) -> Unit) {
    val r = Color.red(color)
    val g = Color.green(color)
    val b = Color.blue(color)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(androidx.compose.ui.graphics.Color(0xFF1E293B))
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Color(color))
                    .border(1.dp, androidx.compose.ui.graphics.Color.White, CircleShape)
            )
        }

        val presets = listOf(
            Color.WHITE,
            Color.parseColor("#F5B849"),
            Color.parseColor("#E5E7EB"),
            Color.parseColor("#9CA3AF"),
            Color.BLACK,
            Color.parseColor("#22C55E"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#EF4444")
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color(preset))
                        .border(1.dp, androidx.compose.ui.graphics.Color.Gray, CircleShape)
                        .clickable { onColorChange(preset) }
                )
            }
        }

        CompactSlider("R: $r", r.toFloat(), 0f..255f) { onColorChange(Color.rgb(it.toInt(), g, b)) }
        CompactSlider("G: $g", g.toFloat(), 0f..255f) { onColorChange(Color.rgb(r, it.toInt(), b)) }
        CompactSlider("B: $b", b.toFloat(), 0f..255f) { onColorChange(Color.rgb(r, g, it.toInt())) }
    }
}

@Composable
fun CompactSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 11.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(28.dp)
        )
    }
}

/**
 * PHOTOSHOP-GRADE COONS PATCH + 1D EDGE SMOOTHING + SOFT FEATHER:
 * - Curved radial glow background ko 100% seamlessly match karta hai
 * - Outlier filter + edge blur se koi streak nahi aati
 * - Outer edge par soft alpha feathering se "patti" / seam bilkul gayab ho jata hai!
 */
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

    // 1. Compute global median of the outer ring to filter out any stray text/icon pixels
    val allR = mutableListOf<Int>()
    val allG = mutableListOf<Int>()
    val allB = mutableListOf<Int>()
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

    // 2. Clean outliers and smooth each 1D edge curve (preserves radial glow, kills streaks)
    fun cleanAndSmoothEdge(raw: IntArray): Triple<FloatArray, FloatArray, FloatArray> {
        val n = raw.size
        val cR = FloatArray(n)
        val cG = FloatArray(n)
        val cB = FloatArray(n)

        var lastValid = medColor
        for (i in 0 until n) {
            val px = raw[i]
            val diff = abs(Color.red(px) - medR) + abs(Color.green(px) - medG) + abs(Color.blue(px) - medB)
            val usePx = if (diff < 85) {
                lastValid = px
                px
            } else {
                lastValid
            }
            cR[i] = Color.red(usePx).toFloat()
            cG[i] = Color.green(usePx).toFloat()
            cB[i] = Color.blue(usePx).toFloat()
        }

        // 1D box smooth (radius 6px)
        val sR = FloatArray(n)
        val sG = FloatArray(n)
        val sB = FloatArray(n)
        val rad = 6
        for (i in 0 until n) {
            var rSum = 0f; var gSum = 0f; var bSum = 0f; var cnt = 0
            val start = max(0, i - rad)
            val end = min(n - 1, i + rad)
            for (k in start..end) {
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

    // Consistent corner values from smoothed edges
    val tlR = (tR[0] + lR[0]) * 0.5f; val tlG = (tG[0] + lG[0]) * 0.5f; val tlB = (tB[0] + lB[0]) * 0.5f
    val trR = (tR[rectW - 1] + rR[0]) * 0.5f; val trG = (tG[rectW - 1] + rG[0]) * 0.5f; val trB = (tB[rectW - 1] + rB[0]) * 0.5f
    val blR = (bR[0] + lR[rectH - 1]) * 0.5f; val blG = (bG[0] + lG[rectH - 1]) * 0.5f; val blB = (bB[0] + lB[rectH - 1]) * 0.5f
    val brR = (bR[rectW - 1] + rR[rectH - 1]) * 0.5f; val brG = (bG[rectW - 1] + rG[rectH - 1]) * 0.5f; val brB = (bB[rectW - 1] + rB[rectH - 1]) * 0.5f

    // 3. Coons Patch Surface Interpolation + Soft Feathered Alpha Edge
    val pixels = IntArray(rectW * rectH)
    for (y in 0 until rectH) {
        val v = if (rectH > 1) y.toFloat() / (rectH - 1) else 0.5f
        val oneMinusV = 1f - v
        val distY = min(y, rectH - 1 - y)

        for (x in 0 until rectW) {
            val u = if (rectW > 1) x.toFloat() / (rectW - 1) else 0.5f
            val oneMinusU = 1f - u

            val cR = oneMinusV * tR[x] + v * bR[x] + oneMinusU * lR[y] + u * rR[y] -
                    (oneMinusU * oneMinusV * tlR + u * oneMinusV * trR + oneMinusU * v * blR + u * v * brR)
            val cG = oneMinusV * tG[x] + v * bG[x] + oneMinusU * lG[y] + u * rG[y] -
                    (oneMinusU * oneMinusV * tlG + u * oneMinusV * trG + oneMinusU * v * blG + u * v * brG)
            val cB = oneMinusV * tB[x] + v * bB[x] + oneMinusU * lB[y] + u * rB[y] -
                    (oneMinusU * oneMinusV * tlB + u * oneMinusV * trB + oneMinusU * v * blB + u * v * brB)

            val minDist = min(min(x, rectW - 1 - x), distY)
            val alpha = if (feather > 0 && minDist < feather) {
                (((minDist + 1f) / (feather + 1f)) * 255f).toInt().coerceIn(0, 255)
            } else {
                255
            }

            pixels[y * rectW + x] = Color.argb(
                alpha,
                cR.toInt().coerceIn(0, 255),
                cG.toInt().coerceIn(0, 255),
                cB.toInt().coerceIn(0, 255)
            )
        }
    }
    patch.setPixels(pixels, 0, rectW, 0, 0, rectW, rectH)
    return Pair(Rect(l, t, r, b), patch)
}

fun resolveTypeface(config: TextEditConfig, customTypeface: Typeface?): Typeface {
    if (config.fontFamily == "CUSTOM" && customTypeface != null) {
        return customTypeface
    }

    val style = when {
        config.fontWeight >= 600 && config.isItalic -> Typeface.BOLD_ITALIC
        config.fontWeight >= 600 -> Typeface.BOLD
        config.isItalic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }

    return when (config.fontFamily) {
        "MONO" -> Typeface.create(Typeface.MONOSPACE, style)
        "SERIF" -> Typeface.create(Typeface.SERIF, style)
        "CONDENSED" -> Typeface.create("sans-serif-condensed", style)
        "CASUAL" -> Typeface.create("casual", style)
        "CURSIVE" -> Typeface.create("cursive", style)
        else -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(Typeface.SANS_SERIF, config.fontWeight, config.isItalic)
            } else {
                Typeface.create(Typeface.SANS_SERIF, style)
            }
        }
    }
}

fun drawReplacementOnCanvas(
    canvas: Canvas,
    bitmapWidth: Int,
    bitmapHeight: Int,
    bounds: Rect,
    config: TextEditConfig,
    seamlessPatch: Pair<Rect, Bitmap>?,
    customTypeface: Typeface?,
    eraseOnly: Boolean
) {
    if (config.useSeamlessBg && seamlessPatch != null) {
        canvas.drawBitmap(seamlessPatch.second, seamlessPatch.first.left.toFloat(), seamlessPatch.first.top.toFloat(), null)
    } else {
        val eraserPaint = Paint().apply {
            color = config.bgColor
            style = Paint.Style.FILL
        }
        val eraseRect = Rect(
            max(0, bounds.left - config.padLeft),
            max(0, bounds.top - config.padVertical),
            min(bitmapWidth, bounds.right + config.padRight),
            min(bitmapHeight, bounds.bottom + config.padVertical)
        )
        canvas.drawRect(eraseRect, eraserPaint)
    }

    if (eraseOnly || config.text.isEmpty()) return

    val tf = resolveTypeface(config, customTypeface)
    val textPaint = Paint().apply {
        isAntiAlias = true
        isSubpixelText = true
        textSize = config.textSize
        typeface = tf
        letterSpacing = config.letterSpacing
        textScaleX = config.scaleX
        isUnderlineText = config.isUnderline

        if (config.fontFamily != "SANS") {
            isFakeBoldText = config.fontWeight >= 600
            textSkewX = if (config.isItalic) -0.22f else 0f
        }

        if (config.strokeWidth > 0.05f) {
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = config.strokeWidth
        } else {
            style = Paint.Style.FILL
        }

        if (config.hasShadow) {
            setShadowLayer(4f, 1.5f, 1.5f, Color.argb(140, 0, 0, 0))
        }
    }

    val textX = bounds.left.toFloat() + config.offsetX
    val textY = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f + config.offsetY
    val measuredW = max(10f, textPaint.measureText(config.text))

    if (config.useGradientText) {
        textPaint.shader = LinearGradient(
            textX, textY,
            textX + measuredW, textY,
            config.textColorStart,
            config.textColorEnd,
            Shader.TileMode.CLAMP
        )
        textPaint.alpha = config.alpha
    } else {
        textPaint.shader = null
        textPaint.color = config.textColorStart
        textPaint.alpha = config.alpha
    }

    canvas.drawText(config.text, textX, textY, textPaint)
}

fun detectOriginalStyle(bitmap: Bitmap, bounds: Rect, originalText: String): TextEditConfig {
    val w = bitmap.width
    val h = bitmap.height

    val left = max(0, bounds.left)
    val top = max(0, bounds.top)
    val right = min(w - 1, bounds.right)
    val bottom = min(h - 1, bounds.bottom)
    val boxW = max(1, right - left)

    val edgePixels = mutableListOf<Int>()
    val stepX = max(1, boxW / 10)
    for (x in left..right step stepX) {
        if (top - 5 >= 0) edgePixels.add(bitmap.getPixel(x, top - 5))
        if (bottom + 5 < h) edgePixels.add(bitmap.getPixel(x, bottom + 5))
    }
    val bgColor = if (edgePixels.isNotEmpty()) edgePixels[edgePixels.size / 2] else Color.BLACK
    val bgR = Color.red(bgColor)
    val bgG = Color.green(bgColor)
    val bgB = Color.blue(bgColor)

    var lR = 0L; var lG = 0L; var lB = 0L; var lCount = 0
    var rR = 0L; var rG = 0L; var rB = 0L; var rCount = 0
    var totalTextPx = 0
    var totalSampled = 0

    val leftLimit = left + (boxW * 0.35f).toInt()
    val rightStart = right - (boxW * 0.35f).toInt()

    for (y in top..bottom step 2) {
        for (x in left..right step 2) {
            val px = bitmap.getPixel(x, y)
            totalSampled++
            val diff = abs(Color.red(px) - bgR) + abs(Color.green(px) - bgG) + abs(Color.blue(px) - bgB)
            if (diff > 55) {
                totalTextPx++
                if (x <= leftLimit) {
                    lR += Color.red(px); lG += Color.green(px); lB += Color.blue(px); lCount++
                }
                if (x >= rightStart) {
                    rR += Color.red(px); rG += Color.green(px); rB += Color.blue(px); rCount++
                }
            }
        }
    }

    val fallbackTextColor = if (Color.luminance(bgColor) < 0.5f) Color.WHITE else Color.BLACK
    val startColor = if (lCount > 4) Color.rgb((lR / lCount).toInt(), (lG / lCount).toInt(), (lB / lCount).toInt()) else fallbackTextColor
    val endColor = if (rCount > 4) Color.rgb((rR / rCount).toInt(), (rG / rCount).toInt(), (rB / rCount).toInt()) else startColor

    val gradDiff = abs(Color.red(startColor) - Color.red(endColor)) +
            abs(Color.green(startColor) - Color.green(endColor)) +
            abs(Color.blue(startColor) - Color.blue(endColor))
    val isGradient = gradDiff > 45

    val inkRatio = if (totalSampled > 0) totalTextPx.toFloat() / totalSampled.toFloat() else 0f
    val detectedWeight = when {
        inkRatio > 0.42f -> 700
        inkRatio > 0.34f -> 500
        else -> 400
    }

    val testPaint = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.SANS_SERIF
    }
    var bestSize = bounds.height().toFloat() * 0.80f
    val measuredBounds = Rect()
    testPaint.textSize = bestSize
    testPaint.getTextBounds(originalText, 0, originalText.length, measuredBounds)
    if (measuredBounds.height() > 0) {
        bestSize *= (bounds.height().toFloat() / measuredBounds.height().toFloat()) * 0.85f
    }

    val autoPadX = max(10, (bounds.height() * 0.14f).toInt()).coerceAtMost(24)
    val autoPadY = max(8, (bounds.height() * 0.12f).toInt()).coerceAtMost(18)

    return TextEditConfig(
        text = originalText,
        bgColor = bgColor,
        useSeamlessBg = true,
        textColorStart = startColor,
        textColorEnd = endColor,
        useGradientText = isGradient,
        textSize = bestSize.coerceIn(12f, 220f),
        fontWeight = detectedWeight,
        padLeft = autoPadX,
        padRight = autoPadX,
        padVertical = autoPadY,
        featherRadius = 8
    )
}

fun saveImageToGallery(context: android.content.Context, bitmap: Bitmap) {
    val fileName = "Edited_Screenshot_${System.currentTimeMillis()}.png"
    try {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        uri?.let {
            val outputStream: OutputStream? = context.contentResolver.openOutputStream(it)
            outputStream?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

fun runOcr(bitmap: Bitmap, onResult: (List<OcrElement>) -> Unit) {
    val recognizer = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    val image = InputImage.fromBitmap(bitmap, 0)
    recognizer.process(image)
        .addOnSuccessListener { visionText ->
            val elements = mutableListOf<OcrElement>()
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val baseBounds = line.boundingBox
                    if (line.text.isNotBlank() && baseBounds != null) {
                        val unionRect = Rect(baseBounds)
                        for (word in line.elements) {
                            word.boundingBox?.let { unionRect.union(it) }
                        }
                        val padX = max(6, (unionRect.height() * 0.14f).toInt())
                        val padY = max(4, (unionRect.height() * 0.08f).toInt())
                        val expandedRect = Rect(
                            max(0, unionRect.left - padX),
                            max(0, unionRect.top - padY),
                            min(bitmap.width, unionRect.right + padX),
                            min(bitmap.height, unionRect.bottom + padY)
                        )
                        elements.add(OcrElement(line.text, expandedRect))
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

data class FitTransform(val scale: Float, val offsetX: Float, val offsetY: Float)

fun getFitTransform(imageWidth: Int, imageHeight: Int, canvasSize: Size): FitTransform {
    val imageRatio = imageWidth.toFloat() / imageHeight.toFloat()
    val canvasRatio = canvasSize.width / canvasSize.height

    return if (canvasRatio > imageRatio) {
        val scale = canvasSize.height / imageHeight
        val offsetX = (canvasSize.width - (imageWidth * scale)) / 2f
        FitTransform(scale, offsetX, 0f)
    } else {
        val scale = canvasSize.width / imageWidth
        val offsetY = (canvasSize.height - (imageHeight * scale)) / 2f
        FitTransform(scale, 0f, offsetY)
    }
}

fun scaleRectToFit(rect: Rect, imageWidth: Int, imageHeight: Int, canvasSize: Size): androidx.compose.ui.geometry.Rect {
    val t = getFitTransform(imageWidth, imageHeight, canvasSize)
    return androidx.compose.ui.geometry.Rect(
        left = (rect.left * t.scale) + t.offsetX,
        top = (rect.top * t.scale) + t.offsetY,
        right = (rect.right * t.scale) + t.offsetX,
        bottom = (rect.bottom * t.scale) + t.offsetY
    )
}