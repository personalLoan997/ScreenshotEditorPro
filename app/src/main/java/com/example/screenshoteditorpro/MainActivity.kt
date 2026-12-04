package com.example.screenshoteditorpro

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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

data class OcrElement(
    val text: String,
    val boundingBox: Rect
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0F19)) {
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

    // Naye variables Editing ke liye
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
                        imageBitmap = bitmap
                        isLoading = false
                        runOcr(bitmap) { elements ->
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
        Text("Screenshot Editor Pro", color = Color.White, fontSize = 22.sp)
        Spacer(modifier = Modifier.height(8.dp))
        Text(statusText, color = Color.Cyan, fontSize = 14.sp)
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
                    .background(Color.Black)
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
                
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(ocrElements, canvasSize) {
                            detectTapGestures { offset ->
                                val tapped = ocrElements.find { element ->
                                    val scaledRect = scaleRectToFit(
                                        element.boundingBox, bmp.width, bmp.height, canvasSize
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
                                element.boundingBox, bmp.width, bmp.height, canvasSize
                            )
                            drawRect(
                                color = Color(0xFF38BDF8).copy(alpha = 0.3f),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width, scaledRect.height)
                            )
                            drawRect(
                                color = Color(0xFF38BDF8),
                                topLeft = Offset(scaledRect.left, scaledRect.top),
                                size = Size(scaledRect.width, scaledRect.height),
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
            CircularProgressIndicator(color = Color.Cyan, modifier = Modifier.padding(top = 16.dp))
        }
    }

    // Edit karne ka neeche wala popup panel
    if (showEditSheet && selectedElement != null) {
        ModalBottomSheet(
            onDismissRequest = { showEditSheet = false },
            containerColor = Color(0xFF141C2E)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    text = "Replace Text",
                    color = Color.White,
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
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.Cyan,
                        unfocusedBorderColor = Color.Gray
                    )
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showEditSheet = false }) {
                        Text("Cancel", color = Color.Gray)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            // Abhi bas panel band kar rahe hain. 
                            // Inpainting aur text draw agle step me aayega.
                            showEditSheet = false
                            statusText = "Text to be applied: $editText"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                    ) {
                        Text("✓ Apply")
                    }
                }
            }
        }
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
                        val composeRect = Rect(
                            left = bounds.left.toFloat(),
                            top = bounds.top.toFloat(),
                            right = bounds.right.toFloat(),
                            bottom = bounds.bottom.toFloat()
                        )
                        elements.add(OcrElement(line.text, composeRect))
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

fun scaleRectToFit(rect: Rect, imageWidth: Int, imageHeight: Int, canvasSize: Size): Rect {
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
    
    return Rect(
        left = (rect.left * scaleX) + offsetX,
        top = (rect.top * scaleY) + offsetY,
        right = (rect.right * scaleX) + offsetX,
        bottom = (rect.bottom * scaleY) + offsetY
    )
}