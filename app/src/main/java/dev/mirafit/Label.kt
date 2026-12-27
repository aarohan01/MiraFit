package dev.mirafit

import android.app.Activity
import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlinx.coroutines.*

private fun capture(c: Context): File =
    File(File(c.cacheDir, "label-capture").apply { mkdirs() }, "package.jpg")

private fun readLabel(c: Context, uri: Uri): String {
    val bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) {
            decoder,
            info,
            _ ->
            val scale = 3200.0 / maxOf(info.size.width, info.size.height)
            if (scale < 1)
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        val result = Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
        val pieces =
            result.textBlocks
                .flatMap { it.lines }
                .mapNotNull { line ->
                    val corners = line.cornerPoints?.map { it.x to it.y }
                    if (corners?.size == 4) labelPiece(line.text, corners) else null
                }
        return labelRows(pieces).ifBlank { result.text }.take(6000)
    } finally {
        client.close()
        bitmap.recycle()
    }
}

/** Google's scanner finds the label, crops it and straightens it before the text is read. */
private val labelScanner by lazy {
    GmsDocumentScanning.getClient(
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(false)
            .setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE_WITH_FILTER)
            .build()
    )
}

private fun describe(draft: LabelDraft, text: String): String {
    val names = listOf("calories", "protein", "carbohydrate", "fat", "fiber")
    val missing = names.filterIndexed { i, _ -> draft.nutrients[i].isEmpty() }
    val small =
        if (!Regex("(?i)<|less than").containsMatchIn(text)) emptyList()
        else names.filterIndexed { i, _ -> i in listOf(1, 2, 4) && draft.nutrients[i] == "0.5" }
    return listOfNotNull(
            "Read ${5 - missing.size} of 5 values.",
            missing.takeIf { it.isNotEmpty() }?.let { "Not found: ${it.joinToString(", ")}." },
            draft.more.count { it.isNotEmpty() }.takeIf { it > 0 }?.let { "Also read $it additional nutrient" + if (it == 1) "." else "s." },
            small
                .takeIf { it.isNotEmpty() }
                ?.let { "Less than 1 g is entered as 0.5 g for ${it.joinToString(" and ")}." },
            "The calories don't fit the other values, so one of them may be misread."
                .takeIf { !caloriesAgree(draft.nutrients) },
            "Check each field and the serving amount before saving.",
        )
        .joinToString(" ")
}

private fun describe(column: LabelColumn) =
    listOfNotNull(
            column.title,
            (column.amount + " " + column.unit).takeIf { it.isNotBlank() },
            column.nutrients[0].takeIf { it.isNotEmpty() }?.let { "$it kcal" },
        )
        .joinToString(" · ")

@Composable
internal fun LabelScanner(
    autoOpen: Boolean = false,
    close: () -> Unit = {},
    packagePhoto: (String) -> Unit = {},
    apply: (LabelDraft, Boolean) -> Unit,
) {
    val c = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var front by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var recognized by rememberSaveable { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var paste by rememberSaveable { mutableStateOf(false) }
    var raw by rememberSaveable { mutableStateOf("") }
    var choices by rememberSaveable(saver = keptOrNull(LabelDraft::class.java)) { mutableStateOf(null) }
    var opening by remember { mutableStateOf(false) }
    var plain by remember { mutableStateOf(false) }
    fun use(text: String) {
        recognized = text
        val r = parseNutrition(text)
        choices = r.takeIf { !front && it.columns.isNotEmpty() }
        message =
            when {
                text.isBlank() -> "No readable text. Try a closer, flatter photo."
                front && r.title.main.isBlank() ->
                    "Enter the name below. The package name was unclear."
                front -> "Check the suggested name. Nutrition values were kept."
                choices != null ->
                    "This label has ${r.columns.size} columns. Choose the one you want to use."
                r.ambiguous -> "Multiple columns detected. Enter the values for one column below."
                else -> describe(r, text)
            }
        if (text.isNotBlank() && choices == null) apply(r, front)
    }
    fun scan(uri: Uri, remove: Boolean) {
        busy = true
        choices = null
        message = ""
        scope.launch {
            try {
                // The front of the package can also become the ingredient's icon.
                if (front) withContext(Dispatchers.IO) { FoodPhotos.keep(c, uri) }?.let(packagePhoto)
                use(withContext(Dispatchers.IO) { readLabel(c, uri) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Could not read this image. Try another photo or enter values manually."
            } finally {
                busy = false
                if (remove) uri.path?.let { File(it).delete() }
            }
        }
    }
    val take =
        rememberLauncherForActivityResult(TakePicture()) { ok ->
            if (ok) scan(Uri.fromFile(capture(c)), true) else capture(c).delete()
        }
    val choose = rememberPhotoChoice({ message = it }) { scan(it, false) }
    val access = rememberCameraAccess { message = "MiraFit may not use the camera. Choose a photo instead." }
    fun camera() = access {
        runCatching {
                take.launch(FileProvider.getUriForFile(c, c.packageName + ".labels", capture(c)))
            }
            .onFailure { message = "Open a photo instead." }
    }
    val pages =
        rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
            val page =
                GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                    ?.pages
                    ?.firstOrNull()
                    ?.imageUri
            if (result.resultCode == Activity.RESULT_OK && page != null)
                scan(page, page.scheme == "file")
            else plain = true
        }
    /** Opens Google's scanner, or the phone's camera when the scanner is unavailable. */
    fun photograph() {
        val host = activity ?: return camera()
        opening = true
        fun fallBack() {
            opening = false
            plain = true
            camera()
        }
        runCatching {
                labelScanner
                    .getStartScanIntent(host)
                    .addOnSuccessListener { sender ->
                        opening = false
                        runCatching { pages.launch(IntentSenderRequest.Builder(sender).build()) }
                            .onFailure { fallBack() }
                    }
                    .addOnFailureListener { fallBack() }
            }
            .onFailure { fallBack() }
    }
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(autoOpen) {
        if (autoOpen && !launched) {
            launched = true
            photograph()
        }
    }
    Panel {
        Liner {
            Box(Modifier.weight(1f)) { Heading("Scan a package") }
            EdgeIcon(close, Edge.END, 6.dp) { Icon(Icons.Default.Close, "Close scan", Modifier.size(21.dp)) }
        }
        Chips(listOf("Nutrition facts", "Product name"), if (front) 1 else 0) {
            if (!busy) front = it == 1
        }
        Hint(
            if (front) "Use the front of the package."
            else
                "Fit the whole nutrition table in the frame."
        )
        ButtonPair(
            { SecondAction("Camera", !busy && !opening, ImageVector.vectorResource(R.drawable.ic_camera)) { photograph() } },
            { SecondAction("Choose photo", !busy, ImageVector.vectorResource(R.drawable.ic_image)) { choose() } },
        )
        if (plain) TextAction({ camera() }, enabled = !busy) { Text("Use the phone's camera app") }
        if (busy) Text("Reading on this phone…") else if (message.isNotEmpty()) Text(message)
        choices?.let { draft ->
            draft.columns.forEach { column ->
                SecondAction(describe(column)) {
                    val picked = draft.pick(column)
                    choices = null
                    message = column.title + ": " + describe(picked, recognized)
                    apply(picked, false)
                }
            }
        }
        if (recognized.isNotEmpty()) {
            Column {
                TextAction({ show = !show }) { Text(if (show) "Hide text" else "Review detected text") }
                Fold(show) {
                    Spacer(Modifier.height(9.dp))
                    Hint(recognized)
                }
            }
        }
        if (!front) {
            Column {
                TextAction({ paste = !paste }, enabled = !busy) {
                    Text(if (paste) "Close text entry" else "Paste label text")
                }
                Fold(paste) {
                    val field = remember { FocusRequester() }
                    OutlinedTextField(
                        raw,
                        { raw = it.take(6000) },
                        Modifier.padding(top = 9.dp).fillMaxWidth().focusRequester(field),
                        label = { Text("Nutrition facts text") },
                        maxLines = 6,
                        shape = ControlShape,
                    )
                    StartTyping(field)
                    Spacer(Modifier.height(9.dp))
                    Action("Fill fields", raw.isNotBlank() && !busy) {
                        use(raw)
                        paste = false
                    }
                }
            }
        }
    }
}
