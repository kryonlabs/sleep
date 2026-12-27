package xyz.waozi.sleep

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceDetection

private const val MIN_SMILE_PROBABILITY = 0.8f

internal class SmileStreak {
    private var count = 0

    fun observe(probability: Float?): Boolean {
        count = if (probability != null && probability in MIN_SMILE_PROBABILITY..1f) count + 1 else 0
        return count >= 3
    }
}

@Composable
internal fun SmileCameraPermission(required: Boolean = true, content: @Composable () -> Unit) {
    if (!required) return content()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    LifecycleResumeEffect(context) {
        granted = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { granted = false }
    }
    if (!granted) {
        if (!denied) TextButton({ permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        else TextButton({
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }) { Text("Open app settings") }
    } else content()
}

@Composable
internal fun SmileChallenge(complete: () -> Unit) = SmileCameraPermission {
    var error by remember { mutableStateOf<String?>(null) }
    if (error != null) {
        Text(error.orEmpty())
        TextButton({ error = null }) { Text("Retry camera") }
    } else {
        SmilePreview(complete) { error = it }
    }
}

@Composable
private fun SmilePreview(complete: () -> Unit, fail: (String) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    var hint by remember { mutableStateOf("Keep your face centered in good light.") }
    Text(hint)
    val view = remember(context) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    AndroidView({ view }, Modifier.fillMaxWidth().height(220.dp))
    LifecycleResumeEffect(view, owner) {
        val executor = ContextCompat.getMainExecutor(context)
        val preview = Preview.Builder().build().apply { setSurfaceProvider(view.surfaceProvider) }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val streak = SmileStreak()
        var active = true
        var provider: ProcessCameraProvider? = null
        var detector: FaceDetector? = null
        var cameraState: LiveData<CameraState>? = null
        fun stop() {
            if (!active) return
            active = false
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            detector?.close()
        }
        fun failed(message: String) {
            if (!active) return
            stop()
            fail(message)
        }
        val unavailable = "Front camera unavailable. Check camera access and close other camera apps."
        val observer = Observer<CameraState> { if (it.error != null) failed(unavailable) }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!active) return@addListener
            try {
                val cameras = future.get()
                provider = cameras
                val faces = FaceDetection.getClient(FaceDetectorOptions.Builder()
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).build())
                detector = faces
                analysis.setAnalyzer(executor, MlKitAnalyzer(listOf(faces), ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL, executor) { result ->
                    if (!active || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@MlKitAnalyzer
                    val detected = result.getValue(faces)
                    if (detected == null) {
                        failed("Smile detection failed. Retry in good light.")
                        return@MlKitAnalyzer
                    }
                    val probability = detected.singleOrNull()?.smilingProbability
                    if (streak.observe(probability)) {
                        stop()
                        complete()
                    } else hint = when {
                        detected.size > 1 -> "Keep only your face in view."
                        probability == null -> "Face the camera in good light."
                        probability >= MIN_SMILE_PROBABILITY -> "Hold that smile…"
                        else -> "Smile at the camera."
                    }
                })
                val camera = cameras.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                cameraState = camera.cameraInfo.cameraState
                cameraState.observe(owner, observer)
            } catch (_: Exception) {
                failed(unavailable)
            }
        }, executor)
        onPauseOrDispose {
            cameraState?.removeObserver(observer)
            stop()
        }
    }
}
