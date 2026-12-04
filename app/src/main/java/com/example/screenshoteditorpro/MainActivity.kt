package com.example.screenshoteditorpro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Log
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

// Naya data class jisme hum location aur text dono store karenge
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
    
    // Image ab mutable bitmap hogi taaki hum usme changes kar sakein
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
                    // Mutable bitmap banaya taaki hum isme edit kar sakein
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
                                    scaledRect.contains(offset.x, offset.y)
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
                                size = Size(scaledRect.width(), scaledRect.height())
                            )
                            drawRect(
                                color = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width(), scaledRect.height()),
                                style = Stroke(width = 3f)
                            )
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = { 
                imageBitmap = null; 
                ocrElements = emptyList();
                selectedElement = null;
                showEditSheet = false;
                statusText = "Choose an image to start."
            }) {
                Text("Change Image")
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
                                // Asli magic yaha ho raha hai: Purana text mitao aur naya likho
                                val newBitmap = applyTextReplacement(
                                    original = currentBitmap,
                                    element = currentElement,
                                    newText = editText
                                )
                                imageBitmap = newBitmap
                                statusText = "✓ Text replaced successfully!"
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

// OCR FUNCTION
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

// IMAGE MANIPULATION FUNCTION (Inpainting + Drawing)
fun applyTextReplacement(original: Bitmap, element: OcrElement, newText: String): Bitmap {
    // 1. Mutable copy banao taaki hum usme draw kar sakein
    val mutableBitmap = original.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(mutableBitmap)
    val bounds = element.androidRect

    // 2. Background ka color sample karo (text ke aas-paas ka color)
    // Hum text box ke thoda bahar se 4 pixels ka average le rahe hain
    val sampleX = if (bounds.left > 4) bounds.left - 4 else bounds.left + 4
    val sampleY = bounds.centerY()
    val bgColor = original.getPixel(sampleX, sampleY)

    // 3. Purana text mitao (Inpainting ke liye hum background color se box fill kar rahe hain)
    val eraserPaint = Paint()
    eraserPaint.color = bgColor
    eraserPaint.style = Paint.Style.FILL
    
    // Thoda padding add karte hain taaki text edge se clear ho jaye
    val eraseRect = Rect(
        bounds.left - 2,
        bounds.top - 2,
        bounds.right + 2,
        bounds.bottom + 2
    )
    canvas.drawRect(eraseRect, eraserPaint)

    // 4. Naya text draw karo
    val textPaint = Paint()
    textPaint.color = Color.BLACK // Ya agar background dark hai toh Color.WHITE
    textPaint.textSize = bounds.height().toFloat() * 0.8f // Text ki height auto set
    textPaint.isAntiAlias = true
    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    
    // Agar background dark hai (jaise black), toh text white kar do
    if (android.graphics.Color.luminance(bgColor) < 0.5f) {
        textPaint.color = Color.WHITE
    }

    // Text ko box ke center me vertically align karo
    val textY = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
    canvas.drawText(newText, bounds.left.toFloat(), textY, textPaint)

    return mutableBitmap
}

// Scale function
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