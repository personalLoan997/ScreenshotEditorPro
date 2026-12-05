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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class OcrElement(
    val text: String,
    val androidRect: Rect
)

data class DetectedStyle(
    val bgColor: Int,
    val textColor: Int,
    val textSize: Float,
    val isBold: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var imageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Choose an image to start.") }
    var ocrElements by remember { mutableStateOf<List<OcrElement>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }

    var selectedElement by remember { mutableStateOf<OcrElement?>(null) }
    var showEditSheet by remember { mutableStateOf(false) }

    // Edit & Style States (Auto-detected + Fine-tunable)
    var editText by remember { mutableStateOf("") }
    var editBgColor by remember { mutableStateOf(Color.WHITE) }
    var editTextColor by remember { mutableStateOf(Color.BLACK) }
    var editTextSize by remember { mutableStateOf(40f) }
    var editIsBold by remember { mutableStateOf(false) }
    var editIsItalic by remember { mutableStateOf(false) }
    var editFontFamily by remember { mutableStateOf("SANS") } // SANS, SERIF, MONO
    var editOffsetY by remember { mutableStateOf(0f) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            isLoading = true
            statusText = "Loading image..."
            ocrElements = emptyList()
            selectedElement = null
            showEditSheet = false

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
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Screenshot Editor Pro", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(6.dp))
        Text(statusText, color = androidx.compose.ui.graphics.Color.Cyan, fontSize = 14.sp)
        Spacer(modifier = Modifier.height(12.dp))

        if (imageBitmap == null) {
            Button(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.padding(top = 50.dp)
            ) {
                Text("Choose Screenshot")
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Color.Black)
                    .onGloballyPositioned { layoutCoordinates ->
                        canvasSize = layoutCoordinates.size.toSize()
                    },
                contentAlignment = Alignment.Center
            ) {
                val bmp = imageBitmap!!

                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Selected Image",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )

                ComposeCanvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(ocrElements, canvasSize) {
                            detectTapGestures { offset ->
                                val tapped = ocrElements.find { element ->
                                    val scaledRect = scaleRectToFit(
                                        element.androidRect, bmp.width, bmp.height, canvasSize
                                    )
                                    scaledRect.contains(offset)
                                }
                                if (tapped != null) {
                                    // Auto-detect exact style from original pixels
                                    val detected = detectOriginalStyle(bmp, tapped.androidRect, tapped.text)
                                    selectedElement = tapped
                                    editText = tapped.text
                                    editBgColor = detected.bgColor
                                    editTextColor = detected.textColor
                                    editTextSize = detected.textSize
                                    editIsBold = detected.isBold
                                    editIsItalic = false
                                    editFontFamily = "SANS"
                                    editOffsetY = 0f
                                    showEditSheet = true
                                    statusText = "Selected: ${tapped.text}"
                                }
                            }
                        }
                ) {
                    if (canvasSize.width > 0 && canvasSize.height > 0) {
                        ocrElements.forEach { element ->
                            val scaledRect = scaleRectToFit(
                                element.androidRect, bmp.width, bmp.height, canvasSize
                            )
                            drawRect(
                                color = androidx.compose.ui.graphics.Color(0xFF38BDF8).copy(alpha = 0.25f),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width, scaledRect.height)
                            )
                            drawRect(
                                color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width, scaledRect.height),
                                style = Stroke(width = 2.5f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        imageBitmap = null
                        ocrElements = emptyList()
                        selectedElement = null
                        showEditSheet = false
                        statusText = "Choose an image to start."
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Change Image")
                }

                Button(
                    onClick = {
                        if (imageBitmap != null) {
                            saveImageToGallery(context, imageBitmap!!)
                            statusText = "Image saved to Gallery!"
                            Toast.makeText(context, "Image saved to Gallery!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF38BDF8)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save Image")
                }
            }
        }

        if (isLoading) {
            CircularProgressIndicator(
                color = androidx.compose.ui.graphics.Color.Cyan,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }

    if (showEditSheet && selectedElement != null) {
        ModalBottomSheet(
            onDismissRequest = { showEditSheet = false },
            containerColor = androidx.compose.ui.graphics.Color(0xFF141C2E)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Edit & Match Style",
                        color = androidx.compose.ui.graphics.Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    // Detected Color Preview Dots
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Auto Color:", color = androidx.compose.ui.graphics.Color.Gray, fontSize = 12.sp)
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(androidx.compose.ui.graphics.Color(editTextColor))
                                .border(1.dp, androidx.compose.ui.graphics.Color.White, CircleShape)
                        )
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(androidx.compose.ui.graphics.Color(editBgColor))
                                .border(1.dp, androidx.compose.ui.graphics.Color.Gray, CircleShape)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    label = { Text("New Text") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = androidx.compose.ui.graphics.Color.White,
                        unfocusedTextColor = androidx.compose.ui.graphics.Color.White,
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Cyan,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Gray
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Font Family Selector
                Text("Font Family", color = androidx.compose.ui.graphics.Color.LightGray, fontSize = 13.sp)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("SANS" to "Sans", "SERIF" to "Serif", "MONO" to "Mono").forEach { (key, label) ->
                        FilterChip(
                            selected = editFontFamily == key,
                            onClick = { editFontFamily = key },
                            label = { Text(label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Style Toggles (Bold / Italic)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = editIsBold,
                        onClick = { editIsBold = !editIsBold },
                        label = { Text("Bold", fontWeight = FontWeight.Bold) }
                    )
                    FilterChip(
                        selected = editIsItalic,
                        onClick = { editIsItalic = !editIsItalic },
                        label = { Text("Italic") }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Font Size Slider
                Text(
                    "Font Size: ${editTextSize.toInt()} px",
                    color = androidx.compose.ui.graphics.Color.LightGray,
                    fontSize = 13.sp
                )
                Slider(
                    value = editTextSize,
                    onValueChange = { editTextSize = it },
                    valueRange = 12f..180f,
                    modifier = Modifier.fillMaxWidth()
                )

                // Vertical Alignment Fine-Tune Slider
                Text(
                    "Up / Down Position: ${editOffsetY.toInt()} px",
                    color = androidx.compose.ui.graphics.Color.LightGray,
                    fontSize = 13.sp
                )
                Slider(
                    value = editOffsetY,
                    onValueChange = { editOffsetY = it },
                    valueRange = -20f..20f,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showEditSheet = false }) {
                        Text("Cancel", color = androidx.compose.ui.graphics.Color.Gray)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val currentBitmap = imageBitmap
                            val currentElement = selectedElement

                            if (currentBitmap != null && currentElement != null && editText.isNotBlank()) {
                                val newBitmap = applyTextReplacementPro(
                                    original = currentBitmap,
                                    element = currentElement,
                                    newText = editText,
                                    bgColor = editBgColor,
                                    textColor = editTextColor,
                                    textSize = editTextSize,
                                    isBold = editIsBold,
                                    isItalic = editIsItalic,
                                    fontFamily = editFontFamily,
                                    offsetY = editOffsetY
                                )
                                imageBitmap = newBitmap
                                statusText = "Text replaced with matched style!"
                            }
                            showEditSheet = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981))
                    ) {
                        Text("Apply")
                    }
                }
            }
        }
    }
}

/**
 * Original screenshot ke pixels analyze karke:
 * 1. Exact Background Color
 * 2. Exact Text Color
 * 3. Bold / Normal weight
 * 4. Exact Font Size
 * auto-detect karta hai.
 */
fun detectOriginalStyle(bitmap: Bitmap, bounds: Rect, originalText: String): DetectedStyle {
    val w = bitmap.width
    val h = bitmap.height

    val left = max(0, bounds.left)
    val top = max(0, bounds.top)
    val right = min(w - 1, bounds.right)
    val bottom = min(h - 1, bounds.bottom)

    // 1. Smart Background Color: Box ke bahar 4 edges se pixels sample karke median/dominant color nikalna
    val edgePixels = mutableListOf<Int>()
    val pad = 4
    val stepX = max(1, (right - left) / 10)
    val stepY = max(1, (bottom - top) / 5)

    // Top & Bottom edges
    for (x in left..right step stepX) {
        if (top - pad >= 0) edgePixels.add(bitmap.getPixel(x, top - pad))
        if (bottom + pad < h) edgePixels.add(bitmap.getPixel(x, bottom + pad))
    }
    // Left & Right edges
    for (y in top..bottom step stepY) {
        if (left - pad >= 0) edgePixels.add(bitmap.getPixel(left - pad, y))
        if (right + pad < w) edgePixels.add(bitmap.getPixel(right + pad, y))
    }

    val bgColor = if (edgePixels.isNotEmpty()) {
        // Quantize slightly to group similar shades and pick the most frequent background color
        edgePixels.groupingBy { quantizeColor(it) }.eachCount().maxByOrNull { it.value }?.key
            ?: edgePixels[0]
    } else {
        Color.WHITE
    }

    // 2. Exact Text Color & Boldness Detection: Box ke andar ke pixels scan karo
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
            // Jo pixels background se kaafi alag hain, woh text ke pixels hain
            if (diff > 65) {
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

    // Ink density se Bold/Normal ka andaaza (28% se zyada ink density matlab Bold font)
    val inkRatio = if (totalSampled > 0) textPixelCount.toFloat() / totalSampled.toFloat() else 0f
    val isBold = inkRatio > 0.28f

    // 3. Exact Font Size: Original text ko measure karke box height/width se match karo
    val testPaint = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create(Typeface.SANS_SERIF, if (isBold) Typeface.BOLD else Typeface.NORMAL)
    }
    var bestSize = bounds.height().toFloat() * 0.85f
    val measuredBounds = Rect()
    testPaint.textSize = bestSize
    testPaint.getTextBounds(originalText, 0, originalText.length, measuredBounds)

    if (measuredBounds.height() > 0) {
        val heightRatio = bounds.height().toFloat() / measuredBounds.height().toFloat()
        bestSize *= heightRatio * 0.92f
    }

    return DetectedStyle(
        bgColor = bgColor,
        textColor = textColor,
        textSize = bestSize.coerceIn(14f, 180f),
        isBold = isBold
    )
}

private fun quantizeColor(color: Int): Int {
    val r = (Color.red(color) / 8) * 8
    val g = (Color.green(color) / 8) * 8
    val b = (Color.blue(color) / 8) * 8
    return Color.rgb(r, g, b)
}

fun applyTextReplacementPro(
    original: Bitmap,
    element: OcrElement,
    newText: String,
    bgColor: Int,
    textColor: Int,
    textSize: Float,
    isBold: Boolean,
    isItalic: Boolean,
    fontFamily: String,
    offsetY: Float
): Bitmap {
    val mutableBitmap = original.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(mutableBitmap)
    val bounds = element.androidRect

    // 1. Safe Erase (Bitmap edges ke andar hi rahega)
    val eraserPaint = Paint().apply {
        color = bgColor
        style = Paint.Style.FILL
    }
    val eraseRect = Rect(
        max(0, bounds.left - 3),
        max(0, bounds.top - 3),
        min(mutableBitmap.width, bounds.right + 3),
        min(mutableBitmap.height, bounds.bottom + 3)
    )
    canvas.drawRect(eraseRect, eraserPaint)

    // 2. Font Family & Style set karo
    val baseTypeface = when (fontFamily) {
        "SERIF" -> Typeface.SERIF
        "MONO" -> Typeface.MONOSPACE
        else -> Typeface.SANS_SERIF
    }
    val style = when {
        isBold && isItalic -> Typeface.BOLD_ITALIC
        isBold -> Typeface.BOLD
        isItalic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }

    val textPaint = Paint().apply {
        isAntiAlias = true
        isSubpixelText = true
        color = textColor
        this.textSize = textSize
        typeface = Typeface.create(baseTypeface, style)
    }

    // 3. Exact baseline alignment + user's fine-tune offsetY
    val textY = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f + offsetY
    canvas.drawText(newText, bounds.left.toFloat(), textY, textPaint)

    return mutableBitmap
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

fun scaleRectToFit(rect: Rect, imageWidth: Int, imageHeight: Int, canvasSize: Size): androidx.compose.ui.geometry.Rect {
    val imageRatio = imageWidth.toFloat() / imageHeight.toFloat()
    val canvasRatio = canvasSize.width / canvasSize.height

    val scaleX: Float
    val scaleY: Float
    val offsetX: Float
    val offsetY: Float

    if (canvasRatio > imageRatio) {
        scaleY = canvasSize.height / imageHeight
        scaleX = scaleY
        offsetX = (canvasSize.width - (imageWidth * scaleX)) / 2f
        offsetY = 0f
    } else {
        scaleX = canvasSize.width / imageWidth
        scaleY = scaleX
        offsetX = 0f
        offsetY = (canvasSize.height - (imageHeight * scaleY)) / 2f
    }

    return androidx.compose.ui.geometry.Rect(
        left = (rect.left * scaleX) + offsetX,
        top = (rect.top * scaleY) + offsetY,
        right = (rect.right * scaleX) + offsetX,
        bottom = (rect.bottom * scaleY) + offsetY
    )
}