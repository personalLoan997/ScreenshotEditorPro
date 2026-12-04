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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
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

data class OcrElement(
    val text: String,
    val androidRect: Rect
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(0xFF0B0F19)) {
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
    var editText by remember { mutableStateOf("") }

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
                            statusText = if (elements.isEmpty()) "No text found." else "✨ Tap a blue box."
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
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Screenshot Editor Pro", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp)
        Spacer(modifier = Modifier.height(8.dp))
        Text(statusText, color = androidx.compose.ui.graphics.Color.Cyan, fontSize = 14.sp)
        Spacer(modifier = Modifier.height(16.dp))

        if (imageBitmap == null) {
            Button(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.padding(top = 50.dp)
            ) {
                Text("📁 Choose Screenshot")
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
                                    selectedElement = tapped
                                    editText = tapped.text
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
                                color = androidx.compose.ui.graphics.Color(0xFF38BDF8).copy(alpha = 0.3f),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width, scaledRect.height)
                            )
                            drawRect(
                                color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width, scaledRect.height),
                                style = Stroke(width = 3f)
                            )
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { 
                        imageBitmap = null; 
                        ocrElements = emptyList();
                        selectedElement = null;
                        showEditSheet = false;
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
                            statusText = "✓ Image saved to Gallery!"
                            Toast.makeText(context, "Image saved to Gallery!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF38BDF8)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("💾 Save Image")
                }
            }
        }

        if (isLoading) {
            CircularProgressIndicator(color = androidx.compose.ui.graphics.Color.Cyan, modifier = Modifier.padding(top = 16.dp))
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
                    .padding(16.dp)
            ) {
                Text(
                    text = "Replace Text",
                    color = androidx.compose.ui.graphics.Color.White,
                    fontSize = 18.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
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
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                                val newBitmap = applyTextReplacement(
                                    original = currentBitmap,
                                    element = currentElement,
                                    newText = editText
                                )
                                imageBitmap = newBitmap
                                statusText = "✓ Text replaced smoothly!"
                            }
                            showEditSheet = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF10B981))
                    ) {
                        Text("✓ Apply")
                    }
                }
            }
        }
    }
}

// SAVE IMAGE FUNCTION
fun saveImageToGallery(context: android.content.Context, bitmap: Bitmap) {
    val fileName = "Edited_Screenshot_${System.currentTimeMillis()}.png"
    var uri: Uri? = null
    
    try {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
        }

        uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        uri?.let {
            val outputStream: OutputStream? = context.contentResolver.openOutputStream(it)
            outputStream?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
        MediaStore.Images.Media.insertImage(context.contentResolver, bitmap, fileName, "Edited Screenshot")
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

// ADVANCED INPAINTING & TEXT DRAWING FUNCTION
fun applyTextReplacement(original: Bitmap, element: OcrElement, newText: String): Bitmap {
    val mutableBitmap = original.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(mutableBitmap)
    val bounds = element.androidRect
    
    // 1. SMART BACKGROUND SAMPLING (Gradient ko bachane ke liye)
    // Hum box ke left aur right side se background utha kar beech me fill karenge
    val leftColor = original.getPixel(maxOf(bounds.left - 2, 0), bounds.centerY())
    val rightColor = original.getPixel(minOf(bounds.right + 2, original.width - 1), bounds.centerY())
    
    val paint = Paint()
    paint.isAntiAlias = true
    
    // Purana text mitao (Inpainting)
    for (x in bounds.left..bounds.right) {
        // Left se right tak color mix karo taaki gradient bana rahe
        val ratio = (x - bounds.left).toFloat() / bounds.width().toFloat()
        val interpolatedColor = android.graphics.Color.argb(
            (Color.alpha(leftColor) * (1 - ratio) + Color.alpha(rightColor) * ratio).toInt(),
            (Color.red(leftColor) * (1 - ratio) + Color.red(rightColor) * ratio).toInt(),
            (Color.green(leftColor) * (1 - ratio) + Color.green(rightColor) * ratio).toInt(),
            (Color.blue(leftColor) * (1 - ratio) + Color.blue(rightColor) * ratio).toInt()
        )
        paint.color = interpolatedColor
        canvas.drawLine(x.toFloat(), bounds.top.toFloat(), x.toFloat(), bounds.bottom.toFloat(), paint)
    }

    // 2. ORIGINAL TEXT COLOR & SIZE MATCH KARNA
    val textPaint = Paint()
    textPaint.isAntiAlias = true
    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    
    // Original text ke pixel colors se average color nikaalo (mostly text color white/yellow hota hai)
    var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
    for (x in bounds.left until bounds.right step 2) {
        for (y in bounds.top until bounds.bottom step 2) {
            val pColor = original.getPixel(x, y)
            // Agar pixel background se bahut alag hai (matlab wo text hai)
            if (Color.luminance(pColor) > 0.5f) { // Assuming text is lighter than background
                rSum += Color.red(pColor)
                gSum += Color.green(pColor)
                bSum += Color.blue(pColor)
                count++
            }
        }
    }
    if (count > 0) {
        textPaint.color = Color.rgb(rSum/count, gSum/count, bSum/count)
    } else {
        textPaint.color = Color.WHITE
    }

    // Text size auto-adjust (Height ke hisaab se)
    textPaint.textSize = bounds.height().toFloat() * 0.85f

    // 3. NAYA TEXT DRAW KARO
    val textY = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
    canvas.drawText(newText, bounds.left.toFloat(), textY, textPaint)

    return mutableBitmap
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