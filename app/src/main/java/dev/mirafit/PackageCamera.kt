package dev.mirafit

import android.Manifest.permission.CAMERA
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.takePicture
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

/** What the camera makes out on a package. */
internal sealed interface Seen {
    data object Nothing : Seen

    /** A nutrition label is in view, but not for long enough yet. */
    data object LabelNear : Seen

    data object Label : Seen

    data class Code(val code: String) : Seen
}

/**
 * Decides from one picture to the next what the person points at. A barcode wins, because the label is often printed
 * beside it. So a label counts only after it stayed in view for a while without one.
 */
internal class PackageWatch {
    private var code: String? = null
    private var labelSince: Long? = null
    private var labelLast = 0L

    /** [now] is in milliseconds. */
    fun saw(seen: String?, text: String, now: Long): Seen {
        if (seen != null) {
            labelSince = null
            // Read twice, so that a single misread number is not looked up.
            if (seen == code) return Seen.Code(seen)
            code = seen
            return Seen.Nothing
        }
        if (looksLikeLabel(text)) {
            val since = labelSince ?: now.also { labelSince = it }
            labelLast = now
            return if (now - since >= HOLD) Seen.Label else Seen.LabelNear
        }
        // One blurred picture in between doesn't matter.
        if (now - labelLast > BLUR) labelSince = null
        return if (labelSince == null) Seen.Nothing else Seen.LabelNear
    }

    private companion object {
        const val HOLD = 1500L
        const val BLUR = 500L
    }
}

/** Android's page about MiraFit, where access that was refused can still be given. */
internal fun Context.openAppSettings() {
    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
}

internal fun Context.mayUseCamera() = checkSelfPermission(CAMERA) == PERMISSION_GRANTED

/**
 * Runs what it is given once MiraFit may use the camera, and asks for that if needed. The phone's camera app needs it
 * too: Android lets no app open it that uses the camera itself and was refused.
 */
@Composable
internal fun rememberCameraAccess(refused: () -> Unit): (() -> Unit) -> Unit {
    val c = LocalContext.current
    var next by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask =
        rememberLauncherForActivityResult(RequestPermission()) { granted ->
            if (granted) next?.invoke() else refused()
            next = null
        }
    return { ready ->
        if (c.mayUseCamera()) ready()
        else {
            next = ready
            ask.launch(CAMERA)
        }
    }
}

/** Takes a photo with the camera that is open. With [labelsOnly] a barcode beside the label isn't looked for. */
@Stable
internal class Shutter(val labelsOnly: Boolean = false) {
    /** It throws when the photo doesn't work. */
    var shoot: (suspend (File) -> Unit)? = null
}

/** Shows the camera and tells what it sees, or that it could not be opened. Tests put something else here. */
internal var packageCamera: @Composable (Modifier, Shutter, (Seen) -> Unit, () -> Unit) -> Unit = { m, shutter, seen, failed ->
    LiveCamera(m, shutter, seen, failed)
}

@Composable
private fun LiveCamera(m: Modifier, shutter: Shutter, seen: (Seen) -> Unit, failed: () -> Unit) {
    val c = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val tell by rememberUpdatedState(seen)
    val fail by rememberUpdatedState(failed)
    val view = remember { PreviewView(c) }
    LaunchedEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        val reader = PackageReader(shutter.labelsOnly) { what -> view.post { tell(what) } }
        val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
        val pictures =
            ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                        )
                        .build()
                )
                .build()
        // The photo has the full size of the camera, so that a label can also be a small part of it. It waits until the
        // camera is in focus.
        val photo = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
        var provider: ProcessCameraProvider? = null
        try {
            provider = ProcessCameraProvider.awaitInstance(c)
            pictures.setAnalyzer(worker, reader)
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, pictures, photo)
            shutter.shoot = { file ->
                view.display?.let { photo.targetRotation = it.rotation }
                photo.takePicture(ImageCapture.OutputFileOptions.Builder(file).build())
            }
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail()
        } finally {
            shutter.shoot = null
            pictures.clearAnalyzer()
            provider?.unbind(preview, pictures, photo)
            // After the picture that is being read.
            worker.execute(reader::close)
            worker.shutdown()
        }
    }
    AndroidView({ view }, m)
}

/** Reads the pictures one after the other, on this phone. */
private class PackageReader(private val labelsOnly: Boolean, private val tell: (Seen) -> Unit) : ImageAnalysis.Analyzer {
    private val watch = PackageWatch()
    private val codes =
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build()
        )
    private val words = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(picture: ImageProxy) {
        picture.use {
            val image = InputImage.fromMediaImage(it.image ?: return, it.imageInfo.rotationDegrees)
            // A picture that can't be read is skipped. The next one follows at once.
            runCatching {
                val code =
                    if (labelsOnly) null
                    else Tasks.await(codes.process(image)).firstNotNullOfOrNull { found ->
                        productCode(found.rawValue.orEmpty(), found.format == Barcode.FORMAT_UPC_E)
                    }
                val text = if (code == null) Tasks.await(words.process(image)).text else ""
                tell(watch.saw(code, text, SystemClock.elapsedRealtime()))
            }
        }
    }

    fun close() {
        codes.close()
        words.close()
    }
}
