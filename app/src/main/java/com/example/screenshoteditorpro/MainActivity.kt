package com.example.screenshoteditorpro

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.foundation.gestures.detectTapGestures
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val bgColor: Int = Color.WHITE,
    val textColor: Int = Color.BLACK,
    val textSize: Float = 40f,
    val fontWeight: Int = 400, // 300=Light, 400=Regular, 500=Medium, 600=SemiBold, 700=Bold, 900=Black
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val fontFamily: String = "sans-serif",
    val letterSpacing: Float = 0f,
    val scaleX: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val erasePadding: Int = 3,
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
    var undoStack by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Choose a screenshot to start.") }
    var ocrElements by remember { mutableStateOf<List<OcrElement>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var showBoxes by remember { mutableStateOf(true) }

    var selectedElement by remember { mutableStateOf<OcrElement?>(null) }
    var editConfig by remember { mutableStateOf(TextEditConfig()) }
    var activeTab by remember { mutableStateOf(0) } // 0: Font, 1: Style, 2: Position/Color

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            isLoading = true
            statusText = "Scanning text..."
            ocrElements = emptyList()
            selectedElement = null
            undoStack = emptyList()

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
                            statusText = if (elements.isEmpty()) "No text found." else "Tap any blue box to edit."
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
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    statusText,
                    color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }

            if (imageBitmap != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (undoStack.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                imageBitmap = undoStack.last()
                                undoStack = undoStack.dropLast(1)
                                selectedElement = null
                                statusText = "Undo done."
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Undo", fontSize = 12.sp)
                        }
                    }

                    FilledTonalButton(
                        onClick = { showBoxes = !showBoxes },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(if (showBoxes) "Hide Boxes" else "Show Boxes", fontSize = 12.sp)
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

            // --- TOP PREVIEW AREA (Always visible, never covered by tools!) ---
            Box(
                modifier = Modifier
                    .weight(if (selectedElement != null) 0.48f else 1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(androidx.compose.ui.graphics.Color.Black)
                    .onGloballyPositioned { layoutCoordinates ->
                        canvasSize = layoutCoordinates.size.toSize()
                    },
                contentAlignment = Alignment.Center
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
                        .pointerInput(ocrElements, canvasSize, showBoxes) {
                            detectTapGestures { offset ->
                                val tapped = ocrElements.find { element ->
                                    val scaledRect = scaleRectToFit(
                                        element.androidRect, bmp.width, bmp.height, canvasSize
                                    )
                                    scaledRect.contains(offset)
                                }
                                if (tapped != null) {
                                    val detected = detectOriginalStyle(bmp, tapped.androidRect, tapped.text)
                                    selectedElement = tapped
                                    editConfig = detected
                                    activeTab = 0
                                    statusText = "Editing: ${tapped.text}"
                                }
                            }
                        }
                ) {
                    if (canvasSize.width > 0 && canvasSize.height > 0) {
                        val transform = getFitTransform(bmp.width, bmp.height, canvasSize)

                        // 1. LIVE PREVIEW: Draw edited text directly in exact bitmap coordinates!
                        val currentSel = selectedElement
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
                                    config = editConfig
                                )
                                canvas.nativeCanvas.restore()
                            }
                        }

                        // 2. OCR Boxes (Hide while editing selected box so you can see clean live preview)
                        if (showBoxes) {
                            ocrElements.forEach { element ->
                                val isSelected = element == currentSel
                                val scaledRect = scaleRectToFit(
                                    element.androidRect, bmp.width, bmp.height, canvasSize
                                )
                                if (!isSelected) {
                                    drawRect(
                                        color = androidx.compose.ui.graphics.Color(0xFF38BDF8).copy(alpha = 0.18f),
                                        topLeft = Offset(scaledRect.left, scaledRect.top),
                                        size = Size(scaledRect.width, scaledRect.height)
                                    )
                                    drawRect(
                                        color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                                        topLeft = Offset(scaledRect.left, scaledRect.top),
                                        size = Size(scaledRect.width, scaledRect.height),
                                        style = Stroke(width = 2f)
                                    )
                                } else {
                                    // Subtle green outline around currently edited box
                                    drawRect(
                                        color = androidx.compose.ui.graphics.Color(0xFF10B981).copy(alpha = 0.6f),
                                        topLeft = Offset(scaledRect.left - 2f, scaledRect.top - 2f),
                                        size = Size(scaledRect.width + 4f, scaledRect.height + 4f),
                                        style = Stroke(width = 2f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // --- BOTTOM AREA: EITHER PRO EDITOR PANEL OR MAIN ACTION BUTTONS ---
            if (selectedElement != null) {
                Column(
                    modifier = Modifier
                        .weight(0.52f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color(0xFF141C2E))
                        .padding(10.dp)
                ) {
                    // Tab Bar + Apply/Cancel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Font", "Style", "Pos/Color").forEachIndexed { index, title ->
                                val selected = activeTab == index
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (selected) androidx.compose.ui.graphics.Color(0xFF38BDF8)
                                            else androidx.compose.ui.graphics.Color(0xFF1E293B)
                                        )
                                        .clickable { activeTab = index }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = title,
                                        color = if (selected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                onClick = { selectedElement = null; statusText = "Cancelled." },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("Cancel", color = androidx.compose.ui.graphics.Color.Gray, fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    val sel = selectedElement
                                    if (sel != null) {
                                        undoStack = undoStack + bmp.copy(Bitmap.Config.ARGB_8888, true)
                                        val updated = bmp.copy(Bitmap.Config.ARGB_8888, true)
                                        val canvas = Canvas(updated)
                                        drawReplacementOnCanvas(
                                            canvas = canvas,
                                            bitmapWidth = updated.width,
                                            bitmapHeight = updated.height,
                                            bounds = sel.androidRect,
                                            config = editConfig
                                        )
                                        imageBitmap = updated
                                        // Update OCR element text so re-editing shows updated text
                                        ocrElements = ocrElements.map {
                                            if (it == sel) it.copy(text = editConfig.text) else it
                                        }
                                        selectedElement = null
                                        statusText = "Applied! Tap Save when done."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981)),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("Apply", fontSize = 12.sp, color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Scrollable Controls inside the active tab
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (activeTab) {
                            0 -> {
                                // TAB 0: TEXT, FONT FAMILY, FONT WEIGHT
                                OutlinedTextField(
                                    value = editConfig.text,
                                    onValueChange = { editConfig = editConfig.copy(text = it) },
                                    label = { Text("Edit Text", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Font Family", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 12.sp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val families = listOf(
                                        "sans-serif" to "Sans",
                                        "sans-serif-condensed" to "Condensed",
                                        "sans-serif-medium" to "Medium",
                                        "sans-serif-light" to "Light",
                                        "serif" to "Serif",
                                        "monospace" to "Mono",
                                        "casual" to "Casual"
                                    )
                                    families.forEach { (familyKey, label) ->
                                        FilterChip(
                                            selected = editConfig.fontFamily == familyKey,
                                            onClick = { editConfig = editConfig.copy(fontFamily = familyKey) },
                                            label = { Text(label, fontSize = 12.sp) }
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("Font Weight (Thickness)", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 12.sp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val weights = listOf(
                                        300 to "Light",
                                        400 to "Regular",
                                        500 to "Medium",
                                        600 to "SemiBold",
                                        700 to "Bold",
                                        900 to "Black"
                                    )
                                    weights.forEach { (wVal, label) ->
                                        FilterChip(
                                            selected = editConfig.fontWeight == wVal,
                                            onClick = { editConfig = editConfig.copy(fontWeight = wVal) },
                                            label = { Text(label, fontSize = 12.sp) }
                                        )
                                    }
                                }
                            }

                            1 -> {
                                // TAB 1: SIZE, LETTER SPACING, WIDTH, ITALIC, UNDERLINE
                                CompactSlider(
                                    label = "Font Size: ${editConfig.textSize.toInt()} px",
                                    value = editConfig.textSize,
                                    range = 10f..180f,
                                    onChange = { editConfig = editConfig.copy(textSize = it) }
                                )
                                CompactSlider(
                                    label = "Letter Spacing: ${String.format("%.2f", editConfig.letterSpacing)}",
                                    value = editConfig.letterSpacing,
                                    range = -0.15f..0.4f,
                                    onChange = { editConfig = editConfig.copy(letterSpacing = it) }
                                )
                                CompactSlider(
                                    label = "Text Width (Stretch): ${String.format("%.2f", editConfig.scaleX)}x",
                                    value = editConfig.scaleX,
                                    range = 0.7f..1.35f,
                                    onChange = { editConfig = editConfig.copy(scaleX = it) }
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = editConfig.isItalic,
                                        onClick = { editConfig = editConfig.copy(isItalic = !editConfig.isItalic) },
                                        label = { Text("Italic", fontSize = 12.sp) }
                                    )
                                    FilterChip(
                                        selected = editConfig.isUnderline,
                                        onClick = { editConfig = editConfig.copy(isUnderline = !editConfig.isUnderline) },
                                        label = { Text("Underline", fontSize = 12.sp) }
                                    )
                                }
                            }

                            2 -> {
                                // TAB 2: POSITION X/Y, ERASE PADDING, OPACITY, COLORS
                                CompactSlider(
                                    label = "Left / Right (X): ${editConfig.offsetX.toInt()} px",
                                    value = editConfig.offsetX,
                                    range = -40f..40f,
                                    onChange = { editConfig = editConfig.copy(offsetX = it) }
                                )
                                CompactSlider(
                                    label = "Up / Down (Y): ${editConfig.offsetY.toInt()} px",
                                    value = editConfig.offsetY,
                                    range = -30f..30f,
                                    onChange = { editConfig = editConfig.copy(offsetY = it) }
                                )
                                CompactSlider(
                                    label = "Erase Area Padding: ${editConfig.erasePadding} px",
                                    value = editConfig.erasePadding.toFloat(),
                                    range = 0f..15f,
                                    onChange = { editConfig = editConfig.copy(erasePadding = it.toInt()) }
                                )
                                CompactSlider(
                                    label = "Text Opacity: ${(editConfig.alpha * 100) / 255}%",
                                    value = editConfig.alpha.toFloat(),
                                    range = 50f..255f,
                                    onChange = { editConfig = editConfig.copy(alpha = it.toInt()) }
                                )

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("Quick Text Colors", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 12.sp)
                                val presetColors = listOf(
                                    Color.BLACK,
                                    Color.parseColor("#222222"),
                                    Color.parseColor("#555555"),
                                    Color.parseColor("#888888"),
                                    Color.WHITE,
                                    Color.parseColor("#1D4ED8"),
                                    Color.parseColor("#15803D"),
                                    Color.parseColor("#DC2626")
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    presetColors.forEach { c ->
                                        val isChosen = editConfig.textColor == c
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(androidx.compose.ui.graphics.Color(c))
                                                .border(
                                                    width = if (isChosen) 2.5.dp else 1.dp,
                                                    color = if (isChosen) androidx.compose.ui.graphics.Color.Cyan else androidx.compose.ui.graphics.Color.Gray,
                                                    shape = CircleShape
                                                )
                                                .clickable { editConfig = editConfig.copy(textColor = c) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Main bottom buttons when not editing a box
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
fun CompactSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 12.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(32.dp)
        )
    }
}

/**
 * Shared drawing function: Live preview aur final Save dono exact isi function ko use karte hain,
 * isliye jo preview mein dikhega wahi 100% same save hoga.
 */
fun drawReplacementOnCanvas(
    canvas: Canvas,
    bitmapWidth: Int,
    bitmapHeight: Int,
    bounds: Rect,
    config: TextEditConfig
) {
    // 1. Erase original text with background color
    val eraserPaint = Paint().apply {
        color = config.bgColor
        style = Paint.Style.FILL
    }
    val pad = config.erasePadding
    val eraseRect = Rect(
        max(0, bounds.left - pad),
        max(0, bounds.top - pad),
        min(bitmapWidth, bounds.right + pad),
        min(bitmapHeight, bounds.bottom + pad)
    )
    canvas.drawRect(eraseRect, eraserPaint)

    // 2. Build exact Typeface with Family + Weight + Italic
    val baseFamily = Typeface.create(config.fontFamily, Typeface.NORMAL)
    val finalTypeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(baseFamily, config.fontWeight, config.isItalic)
    } else {
        val style = when {
            config.fontWeight >= 600 && config.isItalic -> Typeface.BOLD_ITALIC
            config.fontWeight >= 600 -> Typeface.BOLD
            config.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        Typeface.create(baseFamily, style)
    }

    val textPaint = Paint().apply {
        isAntiAlias = true
        isSubpixelText = true
        color = config.textColor
        alpha = config.alpha
        textSize = config.textSize
        typeface = finalTypeface
        letterSpacing = config.letterSpacing
        textScaleX = config.scaleX
        isUnderlineText = config.isUnderline
    }

    // 3. Draw text at exact baseline + user X/Y fine-tune
    val textY = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f + config.offsetY
    val textX = bounds.left.toFloat() + config.offsetX
    canvas.drawText(config.text, textX, textY, textPaint)
}

/**
 * Improved Auto-Detector:
 * - Background color 4 edges se sample karta hai
 * - Text color exact pixels se nikalta hai
 * - Normal text ko galti se Bold nahi banata (Default Regular 400, sirf bahut mota text hone par Bold)
 */
fun detectOriginalStyle(bitmap: Bitmap, bounds: Rect, originalText: String): TextEditConfig {
    val w = bitmap.width
    val h = bitmap.height

    val left = max(0, bounds.left)
    val top = max(0, bounds.top)
    val right = min(w - 1, bounds.right)
    val bottom = min(h - 1, bounds.bottom)

    val edgePixels = mutableListOf<Int>()
    val pad = 4
    val stepX = max(1, (right - left) / 10)
    val stepY = max(1, (bottom - top) / 5)

    for (x in left..right step stepX) {
        if (top - pad >= 0) edgePixels.add(bitmap.getPixel(x, top - pad))
        if (bottom + pad < h) edgePixels.add(bitmap.getPixel(x, bottom + pad))
    }
    for (y in top..bottom step stepY) {
        if (left - pad >= 0) edgePixels.add(bitmap.getPixel(left - pad, y))
        if (right + pad < w) edgePixels.add(bitmap.getPixel(right + pad, y))
    }

    val bgColor = if (edgePixels.isNotEmpty()) {
        edgePixels.groupingBy { quantizeColor(it) }.eachCount().maxByOrNull { it.value }?.key
            ?: edgePixels[0]
    } else {
        Color.WHITE
    }

    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var textPixelCount = 0
    var totalSampled = 0

    val bgR = Color.red(bgColor)
    val bgG = Color.green(bgColor)
    val bgB = Color.blue(bgColor)

    for (y in top..bottom step 2) {
        for (x in left..right step 2) {
            val px = bitmap.getPixel(x, y)
            totalSampled++
            val diff = abs(Color.red(px) - bgR) + abs(Color.green(px) - bgG) + abs(Color.blue(px) - bgB)
            if (diff > 60) {
                rSum += Color.red(px)
                gSum += Color.green(px)
                bSum += Color.blue(px)
                textPixelCount++
            }
        }
    }

    val textColor = if (textPixelCount > 5) {
        Color.rgb(
            (rSum / textPixelCount).toInt(),
            (gSum / textPixelCount).toInt(),
            (bSum / textPixelCount).toInt()
        )
    } else {
        if (Color.luminance(bgColor) < 0.5f) Color.WHITE else Color.BLACK
    }

    // Improved Weight Detection: Normal text ab galti se Bold nahi hoga
    val inkRatio = if (totalSampled > 0) textPixelCount.toFloat() / totalSampled.toFloat() else 0f
    val detectedWeight = when {
        inkRatio > 0.42f -> 700 // Bold
        inkRatio > 0.34f -> 500 // Medium
        else -> 400             // Regular (Normal)
    }

    val testPaint = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    var bestSize = bounds.height().toFloat() * 0.82f
    val measuredBounds = Rect()
    testPaint.textSize = bestSize
    testPaint.getTextBounds(originalText, 0, originalText.length, measuredBounds)

    if (measuredBounds.height() > 0) {
        val heightRatio = bounds.height().toFloat() / measuredBounds.height().toFloat()
        bestSize *= heightRatio * 0.90f
    }

    return TextEditConfig(
        text = originalText,
        bgColor = bgColor,
        textColor = textColor,
        textSize = bestSize.coerceIn(12f, 180f),
        fontWeight = detectedWeight
    )
}

private fun quantizeColor(color: Int): Int {
    val r = (Color.red(color) / 8) * 8
    val g = (Color.green(color) / 8) * 8
    val b = (Color.blue(color) / 8) * 8
    return Color.rgb(r, g, b)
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
                    val bounds = line.boundingBox
                    if (line.text.isNotBlank() && bounds != null) {
                        elements.add(OcrElement(line.text, bounds))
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