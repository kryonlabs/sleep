@file:Suppress("DEPRECATION")
package xyz.waozi.sleep

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.nfc.NfcAdapter
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal fun scanKey(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun readQr(frame: ByteArray, width: Int, height: Int): String? {
    val source = PlanarYUVLuminanceSource(frame, width, height, 0, 0, width, height, false)
    return try {
        val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)))
        result.text.takeIf { it.isNotEmpty() }?.let { scanKey(it.toByteArray()) }
    } catch (_: ReaderException) { null }
}

internal fun Context.canScan(mode: String) = when (mode) {
    "Smile" -> packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)
    "QR" -> packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)
    "NFC" -> NfcAdapter.getDefaultAdapter(this) != null
    else -> true
}

@Composable
internal fun ScanChallenge(mode: String, expected: String, complete: (String) -> Unit) = Column {
    val ctx = LocalContext.current
    val activity = requireNotNull(androidx.activity.compose.LocalActivity.current)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val scanned by rememberUpdatedState(complete)
    var error by remember(mode) { mutableStateOf("") }
    val onRead: (String) -> Unit = { key ->
        if (expected.isEmpty() || key == expected) scanned(key)
        else error = "That doesn’t match. Scan the original ${if (mode == "QR") "code" else "tag"}."
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    if (state != Lifecycle.State.RESUMED) return@Column
    if (mode == "NFC") {
        val adapter = NfcAdapter.getDefaultAdapter(ctx)
        if (adapter == null) { Text("NFC is unavailable on this device."); return@Column }
        if (!adapter.isEnabled) {
            TextButton({ ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text("Turn on NFC") }
            return@Column
        }
        Text("Hold a tag with a fixed ID against the back of the phone.")
        DisposableEffect(adapter, expected) {
            val active = AtomicBoolean(true)
            adapter.enableReaderMode(activity, { tag ->
                val id = tag.id
                activity.runOnUiThread {
                    if (active.get()) {
                        if (id == null || id.isEmpty()) error = "Use a tag with a fixed ID."
                        else onRead(scanKey(id))
                    }
                }
            }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
            onDispose { active.set(false); adapter.disableReaderMode(activity) }
        }
    } else {
        var granted by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
        if (!granted) {
            TextButton({ permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera for QR scanning") }
            TextButton({ ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:${ctx.packageName}"))) }) { Text("App permissions") }
            return@Column
        }
        Text("Center the QR code in the camera view.")
        AndroidView(factory = { Preview(activity, onRead) { error = "Camera unavailable. Close other camera apps and reopen the scanner." } },
            modifier = Modifier.fillMaxWidth().height(220.dp), onRelease = { it.close() })
    }
}


// Decode the luminance plane on one worker. No frames are persisted or transmitted.
private class Preview(val host: Activity, val found: (String) -> Unit, val failed: () -> Unit) :
    TextureView(host), TextureView.SurfaceTextureListener {
    private var camera: Camera? = null
    private val busy = AtomicBoolean()
    private val worker = Executors.newSingleThreadExecutor()
    init { surfaceTextureListener = this }
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        try {
            val info = Camera.CameraInfo()
            val index = (0 until Camera.getNumberOfCameras()).first {
                Camera.getCameraInfo(it, info); info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            }
            val opened = Camera.open(index)
            camera = opened
            val params = opened.parameters
            val size = params.supportedPreviewSizes.minBy { kotlin.math.abs(it.width - 1280) }
            params.setPreviewSize(size.width, size.height)
            if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in params.supportedFocusModes)
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            opened.parameters = params
            val rotation = host.windowManager.defaultDisplay.rotation - Surface.ROTATION_0
            opened.setDisplayOrientation((info.orientation - rotation * 90 + 360) % 360)
            opened.setPreviewTexture(texture)
            opened.setPreviewCallback { data, source ->
                if (data != null && camera === source && busy.compareAndSet(false, true)) {
                    worker.execute {
                        try {
                            val key = readQr(data, size.width, size.height)
                            if (key != null) post { if (camera === source) found(key) }
                        } finally { busy.set(false) }
                    }
                }
            }
            opened.startPreview()
        } catch (_: Exception) { releaseCamera(); failed() }
    }
    private fun releaseCamera() {
        camera?.setPreviewCallback(null)
        camera?.release()
        camera = null
    }
    fun close() { releaseCamera(); worker.shutdownNow() }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { releaseCamera(); return true }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
