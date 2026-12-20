package dev.mirafit

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlinx.coroutines.*

data class LabelDraft(
    val title: FoodTitle,
    val amount: String,
    val unit: String,
    val nutrients: List<String>,
    val ambiguous: Boolean,
)

fun guessProduct(text: String): FoodTitle {
    val top =
        text
            .substringBefore("Nutrition Facts", text)
            .lines()
            .map { it.trim() }
            .filter {
                it.length in 2..80 &&
                    !it.contains(
                        Regex(
                            "(?i)serving|calories|contains|ingredients|nutrition|% daily|distributed by|per container|^net |^total |^protein |^sodium|^amount per|^dietary |^incl\\.|^vitamin|^saturated|^trans |^cholesterol|^\\d"
                        )
                    )
            }
            .take(4)
    val near = (top.joinToString(" ") + " " + text.take(280)).lowercase()
    val carb = Regex("[ck]arb\\s*master").containsMatchIn(near)
    val brand =
        when {
            carb -> "Kroger CARBmaster"
            "chobani" in near -> "Chobani"
            "fage" in near -> "FAGE"
            "fairlife" in near -> "fairlife"
            else -> ""
        }
    val name =
        when {
            "chocolate" in near && "milk" in near -> "Chocolate Milk"
            "greek" in near && ("yogurt" in near || "yoghurt" in near) -> "Greek Yogurt"
            "chicken" in near && "thigh" in near -> "Chicken Thighs"
            "milk" in near && top.any { it.contains("milk", true) } -> "Milk"
            else ->
                top.firstOrNull { !it.equals(brand, true) && it.any(Char::isLetter) }
                    ?.lowercase()
                    ?.let(::titleWords) ?: ""
        }
    val attrs =
        listOf(
                "Nonfat" to "non[- ]?fat|fat[- ]free|0% fat",
                "Lactose Free" to "lactose[- ]free",
                "Raw" to "\\braw\\b",
                "Skinless" to "skinless",
                "Boneless" to "boneless",
                "Plain" to "\\bplain\\b",
            )
            .filter { Regex(it.second).containsMatchIn(near) }
            .joinToString(", ") { it.first }
    return FoodTitle(name, brand, attrs)
}

fun parseNutrition(raw: String): LabelDraft {
    val s =
        raw.lowercase()
            .replace('’', '\'')
            .replace(Regex("(?<=\\d),(?=\\d{3}\\b)"), "")
            .replace(Regex("(?<=\\d),(?=\\d)"), ".")
            .replace(Regex("[ \\t]+"), " ")
    val servings =
        Regex("serving\\s*size\\s*:?\\s*([^\\n]{0,72})")
            .find(s)
            ?.groupValues
            ?.get(1)
            ?.substringBefore("calories")
            ?.substringBefore("amount per")
            ?.substringBefore("total fat") ?: ""
    val metric = Regex("""(\d+(?:\.\d+)?)\s*(ml|milliliters?|g|grams?)\b""")
    val basis =
        metric.find(servings)
            ?: Regex("""(?:per|serving size[^\n]{0,42}\n\s*\(?)\s*(\d+(?:\.\d+)?)\s*(ml|g)\b""")
                .find(s)
    val unit = basis?.groupValues?.get(2)?.let { if (it.startsWith("m")) "ml" else "g" } ?: ""
    val amount = basis?.groupValues?.get(1) ?: ""
    val multiple =
        Regex("""per\s+(?:container|package)\b""")
            .containsMatchIn(s.replace(Regex("""servings?\s+per\s+(container|package)"""), "")) &&
            s.contains("per serving") ||
            Regex("""\b(?:per\s+100\s*(?:g|ml))\b""").containsMatchIn(s) &&
                s.contains("per serving") ||
            Regex("""calories\s+\d+\s+\d+\b""").containsMatchIn(s)
    fun value(label: String, cal: Boolean = false): String {
        val suffix = if (cal) """(?![\d.])(?!(?:\s*%))""" else """\s*(?:g|grams?)\b"""
        val re = Regex("""(?:^|\s)(?:$label)\s*:?\s*(\d+(?:\.\d+)?)$suffix""")
        val values = re.findAll(s).map { it.groupValues[1] }.distinct().toList()
        return if (multiple || values.size != 1) "" else values.single()
    }
    val kcal =
        value("calories(?: per serving)?|energy \\(kcal\\)", true).ifEmpty {
            if (multiple) ""
            else Regex("""\b(\d+(?:\.\d+)?)\s*kcal\b""").find(s)?.groupValues?.get(1) ?: ""
        }
    return LabelDraft(
        guessProduct(raw),
        amount,
        unit,
        listOf(
            kcal,
            value("protein"),
            value("total carbohydrates?|total carbs?\\.?|carbohydrates?"),
            value("total fat"),
            value("dietary fib(?:er|re)|fib(?:er|re)"),
        ),
        multiple,
    )
}

private fun capture(c: Context): File =
    File(File(c.cacheDir, "label-capture").apply { mkdirs() }, "package.jpg")

private fun readLabel(c: Context, uri: Uri): String {
    val bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) {
            decoder,
            info,
            _ ->
            val scale = 2000.0 / maxOf(info.size.width, info.size.height)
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
        val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
        result.textBlocks
            .flatMap { it.lines }
            .filter { it.boundingBox != null }
            .sortedBy { it.boundingBox!!.centerY() }
            .forEach { line ->
                val box = line.boundingBox!!
                val before = rows.lastOrNull()?.firstOrNull()?.boundingBox
                if (
                    before != null &&
                        kotlin.math.abs(before.centerY() - box.centerY()) <
                            0.45 * minOf(before.height(), box.height())
                )
                    rows.last().add(line)
                else rows.add(mutableListOf(line))
            }
        return rows
            .joinToString("\n") { row ->
                row.sortedBy { it.boundingBox!!.left }.joinToString(" ") { it.text }
            }
            .ifBlank { result.text }
            .take(6000)
    } finally {
        client.close()
        bitmap.recycle()
    }
}

@Composable
fun LabelScanner(autoOpen: Boolean = false, apply: (LabelDraft, Boolean) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var front by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var recognized by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var paste by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf("") }
    fun use(text: String) {
        recognized = text
        val r = parseNutrition(text)
        message =
            when {
                text.isBlank() -> "No readable text. Try a closer, flatter photo."
                front && r.title.main.isBlank() ->
                    "Enter the name below. The package name was unclear."
                front -> "Check the suggested name. Nutrition values were kept."
                r.ambiguous -> "Multiple columns detected. Enter the values for one column below."
                else ->
                    "Read ${r.nutrients.count{it.isNotEmpty()}} of 5 values. Check each field and the serving amount before saving."
            }
        if (text.isNotBlank()) apply(r, front)
    }
    fun scan(uri: Uri, remove: Boolean) {
        busy = true
        message = "Reading on this phone…"
        scope.launch {
            try {
                use(withContext(Dispatchers.IO) { readLabel(c, uri) })
            } catch (e: Exception) {
                message = "Could not read this image. Try another photo or enter values manually."
            } finally {
                busy = false
                if (remove) capture(c).delete()
            }
        }
    }
    val take =
        rememberLauncherForActivityResult(TakePicture()) { ok ->
            if (ok) scan(Uri.fromFile(capture(c)), true) else capture(c).delete()
        }
    val choose =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null) scan(uri, false)
        }
    fun camera() {
        runCatching {
                take.launch(FileProvider.getUriForFile(c, c.packageName + ".labels", capture(c)))
            }
            .onFailure { message = "Open a photo instead." }
    }
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(autoOpen) {
        if (autoOpen && !launched) {
            launched = true
            camera()
        }
    }
    Panel {
        Heading("Scan a package")
        Chips(listOf("Nutrition facts", "Product name"), if (front) 1 else 0) {
            if (!busy) front = it == 1
        }
        Hint(
            if (front) "Use the front of the package for the name and brand."
            else
                "Fill the frame with the serving size and a single column of values. Partial rescans keep known values; conflicts need your review."
        )
        Liner {
            Button({ camera() }, enabled = !busy) { Text("Camera") }
            OutlinedButton({ choose.launch(arrayOf("image/*")) }, enabled = !busy) {
                Text("Choose photo")
            }
        }
        if (message.isNotEmpty()) Text(message)
        if (recognized.isNotEmpty()) {
            TextButton({ show = !show }) { Text(if (show) "Hide text" else "Review detected text") }
            if (show) Hint(recognized)
        }
        if (!front) {
            TextButton({ paste = !paste }, enabled = !busy) {
                Text(if (paste) "Close text entry" else "Paste label text")
            }
            if (paste) {
                OutlinedTextField(
                    raw,
                    { raw = it.take(6000) },
                    label = { Text("Nutrition facts text") },
                    maxLines = 6,
                )
                Action("Fill fields", raw.isNotBlank() && !busy) {
                    use(raw)
                    paste = false
                }
            }
        }
    }
}
