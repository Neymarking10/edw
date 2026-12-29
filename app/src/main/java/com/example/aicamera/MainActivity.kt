package com.example.aicamera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.delay
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AICameraApp()
            }
        }
    }
}

@Composable
fun AICameraApp() {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCameraPermission = granted }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasCameraPermission) {
        CameraScreen()
    } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Camera permission is required to run AI Camera.")
        }
    }
}

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var guidanceText by remember { mutableStateOf("Point camera at your subject") }
    var isAligned by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf("NATURAL") }
    var subjectBox by remember { mutableStateOf<RectF?>(null) }
    var autoShutterEnabled by remember { mutableStateOf(true) }
    var countdown by remember { mutableIntStateOf(0) }
    var flashEffect by remember { mutableStateOf(false) }

    val cameraController = remember {
        LifecycleCameraController(context).apply {
            bindToLifecycle(lifecycleOwner)
        }
    }

    LaunchedEffect(isAligned, autoShutterEnabled) {
        if (isAligned && autoShutterEnabled) {
            for (i in 3 downTo 1) {
                countdown = i
                delay(500L)
            }
            countdown = 0
            flashEffect = true
            takeFilteredPhoto(context, cameraController, activeFilter)
            delay(150L)
            flashEffect = false
            delay(2000L)
        } else {
            countdown = 0
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenWidth = constraints.maxWidth.toFloat()
        val screenHeight = constraints.maxHeight.toFloat()

        LaunchedEffect(screenWidth, screenHeight) {
            setupAIAnalyzer(
                context = context,
                controller = cameraController,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                onUpdate = { text, aligned, box, filter ->
                    guidanceText = text
                    isAligned = aligned
                    subjectBox = box
                    activeFilter = filter
                }
            )
        }

        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    controller = cameraController
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val targetX = size.width * 0.66f
            val targetY = size.height * 0.50f
            val ringColor = if (isAligned) Color.Green else Color.White

            drawCircle(
                color = ringColor,
                radius = 45f,
                center = Offset(targetX, targetY),
                style = Stroke(width = 6f)
            )

            subjectBox?.let { box ->
                drawRect(
                    color = ringColor.copy(alpha = 0.7f),
                    topLeft = Offset(box.left, box.top),
                    size = Size(box.width(), box.height()),
                    style = Stroke(width = 4f)
                )
                drawLine(
                    color = ringColor,
                    start = Offset(box.centerX(), box.centerY()),
                    end = Offset(targetX, targetY),
                    strokeWidth = 4f
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text(
                    text = "AI Filter: $activeFilter",
                    color = Color.Yellow,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                color = if (isAligned) Color(0xFF1B5E20) else Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(24.dp)
            ) {
                Text(
                    text = if (countdown > 0) "Snapping in $countdown..." else guidanceText,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 40.dp, start = 24.dp, end = 24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = autoShutterEnabled,
                onClick = { autoShutterEnabled = !autoShutterEnabled },
                label = { Text(if (autoShutterEnabled) "Auto-Snap: ON" else "Auto-Snap: OFF") }
            )

            Button(
                onClick = { takeFilteredPhoto(context, cameraController, activeFilter) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                modifier = Modifier.size(72.dp)
            ) {}
        }

        if (flashEffect) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.8f))
            )
        }
    }
}

private fun setupAIAnalyzer(
    context: Context,
    controller: LifecycleCameraController,
    screenWidth: Float,
    screenHeight: Float,
    onUpdate: (String, Boolean, RectF?, String) -> Unit
) {
    val objectDetector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .build()
    )

    val sceneLabeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.70f)
            .build()
    )

    val executor = ContextCompat.getMainExecutor(context)

    val analyzer = MlKitAnalyzer(
        listOf(objectDetector, sceneLabeler),
        ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
        executor
    ) { result ->
        val labels = result.getValue(sceneLabeler)?.map { it.text.lowercase() }.orEmpty()
        val filter = when {
            labels.any { it in listOf("food", "dish", "cuisine", "drink", "meal") } -> "WARM FOOD"
            labels.any { it in listOf("person", "smile", "selfie", "face", "portrait") } -> "SOFT PORTRAIT"
            labels.any { it in listOf("sky", "mountain", "nature", "beach", "plant") } -> "VIVID LANDSCAPE"
            else -> "NATURAL"
        }

        val mainSubject = result.getValue(objectDetector)?.firstOrNull()
        if (mainSubject == null) {
            onUpdate("Point camera at a subject", false, null, filter)
        } else {
            val box = RectF(mainSubject.boundingBox)
            val idealX = screenWidth * 0.66f
            val idealY = screenHeight * 0.50f
            val tolerance = screenWidth * 0.09f

            val diffX = box.centerX() - idealX
            val diffY = box.centerY() - idealY

            val (hint, aligned) = when {
                abs(diffX) < tolerance && abs(diffY) < tolerance -> "Perfect Aim! Hold still" to true
                diffX > tolerance -> "Move camera right ➔" to false
                diffX < -tolerance -> "⬅ Move camera left" to false
                diffY > tolerance -> "Tilt camera down ⬇" to false
                else -> "Tilt camera up ⬆" to false
            }
            onUpdate(hint, aligned, box, filter)
        }
    }

    controller.setImageAnalysisAnalyzer(executor, analyzer)
}

private fun takeFilteredPhoto(
    context: Context,
    controller: LifecycleCameraController,
    filterType: String
) {
    val executor = ContextCompat.getMainExecutor(context)

    controller.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            val rawBitmap = image.toBitmap()
            val rotatedBitmap = rotateBitmap(rawBitmap, image.imageInfo.rotationDegrees.toFloat())
            val finalBitmap = applyColorFilter(rotatedBitmap, filterType)
            saveBitmapToGallery(context, finalBitmap, filterType)
            image.close()
        }

        override fun onError(exception: ImageCaptureException) {
            Toast.makeText(context, "Capture failed: ${exception.message}", Toast.LENGTH_SHORT).show()
        }
    })
}

private fun applyColorFilter(source: Bitmap, filterType: String): Bitmap {
    val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val paint = Paint()
    val matrix = ColorMatrix()

    when (filterType) {
        "WARM FOOD" -> {
            matrix.setSaturation(1.35f)
            val warm = ColorMatrix(
                floatArrayOf(
                    1.12f, 0f, 0f, 0f, 10f,
                    0f, 1.05f, 0f, 0f, 5f,
                    0f, 0f, 0.90f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            matrix.postConcat(warm)
        }
        "VIVID LANDSCAPE" -> {
            matrix.setSaturation(1.4f)
            val contrast = 1.15f
            val translate = (-0.5f * contrast + 0.5f) * 255f
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        "SOFT PORTRAIT" -> {
            matrix.set(
                floatArrayOf(
                    1.05f, 0f, 0f, 0f, 12f,
                    0f, 1.03f, 0f, 0f, 10f,
                    0f, 0f, 1.02f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        else -> { }
    }

    paint.colorFilter = ColorMatrixColorFilter(matrix)
    canvas.drawBitmap(source, 0f, 0f, paint)
    return result
}

private fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
    if (degrees == 0f) return bitmap
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private fun saveBitmapToGallery(context: Context, bitmap: Bitmap, filterName: String) {
    val cleanFilter = filterName.replace(" ", "_")
    val filename = "AI_Cam_${cleanFilter}_${System.currentTimeMillis()}.jpg"
    val contentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/AICamera")
    }

    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
    uri?.let {
        context.contentResolver.openOutputStream(it)?.use { stream ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
        }
        Toast.makeText(context, "Saved with $filterName filter!", Toast.LENGTH_SHORT).show()
    }
}
