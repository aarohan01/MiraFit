package dev.mirafit

import android.Manifest.permission.CAMERA
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * What a new ingredient starts with after a scan. [food] has the listed numbers. With [label] its label comes next, from
 * the [photo] that was taken of it, or else from the camera.
 */
data class Scanned(
    val code: String?,
    val title: FoodTitle,
    val food: Food? = null,
    val doubt: Doubt? = null,
    val label: Boolean = false,
    val photo: String? = null,
)

/** What there is to know about numbers from Open Food Facts before they are used, with a link to the product there. */
@Composable
internal fun SourceHint(code: String, doubt: Doubt?) {
    val c = MaterialTheme.colorScheme
    Text(
        buildAnnotatedString {
            append("From ")
            withLink(LinkAnnotation.Url(PRODUCT_PAGE + code, TextLinkStyles(SpanStyle(color = c.primary)))) { append(PRODUCT_SOURCE) }
            append(", where anyone can add and change products. Compare the numbers with the package.")
        },
        color = c.onSurfaceVariant,
        fontSize = TextSize.SMALL,
        lineHeight = TextSize.SMALL_LINE,
    )
    if (doubt == Doubt.UNEVEN) Problem("The calories don’t fit the other values, so one of them may be wrong.")
}

/** How much a serving is, as the package says it. */
internal fun Food.servingSize(): String? {
    val share = units[SERVING] ?: return null
    val (unit, amount) = units.entries.firstOrNull { it.key == "g" || it.key == "ml" } ?: return null
    return "A serving is " + (amount / share).shown() + " " + displayUnit(unit) + "."
}

/** The amount that was logged last, or else what the package calls a serving. */
private fun Diary.usualPortion(f: Food): Portion =
    if (log.any { it.portion.food == f.key || it.portion.food in f.former.orEmpty() }) suggestedPortion(f) else f.firstPortion()

private sealed interface Step {
    /** The camera is open. */
    data object Scanning : Step

    /** The number is typed instead. */
    data object Typing : Step

    data class Looking(val code: String) : Step

    /** [saved] says that it was in Kitchen already, so nothing was looked up. */
    data class Found(val food: Food, val portion: Portion, val doubt: Doubt?, val saved: Boolean) : Step

    data class Unknown(val code: String, val title: FoodTitle, val doubt: Doubt?) : Step

    /** Not looked up, so it can be tried again. */
    data class Failed(val code: String, val title: String, val text: String) : Step
}

/** A step that waits for the person. While something is looked up, the camera opens again instead. */
private class KeptStep(val typing: Boolean = false, val found: Step.Found? = null, val unknown: Step.Unknown? = null)

private val stepSaver =
    keptAs<MutableState<Step>, KeptStep>(
        KeptStep::class.java,
        {
            when (val step = it.value) {
                Step.Typing -> KeptStep(typing = true)
                is Step.Found -> KeptStep(found = step)
                is Step.Unknown -> KeptStep(unknown = step)
                else -> null
            }
        },
    ) { kept -> (if (kept.typing) Step.Typing else kept.found ?: kept.unknown)?.let { mutableStateOf(it) } }

/**
 * Points the camera at a package and sees by itself whether that is a barcode or a nutrition label. A product in
 * Kitchen is used as it is saved there. Others are looked up at Open Food Facts, which receives nothing but the number.
 * A label is photographed with the same camera and goes on to [fill]. [use] gets the food and how much of it. Without
 * it, as in Kitchen, a found product goes on to [fill] too, and one that is there already to [view].
 */
@Composable
fun ScanPage(
    d: Diary,
    back: () -> Unit,
    fill: (Scanned) -> Unit,
    action: String = "",
    view: (Food) -> Unit = {},
    backLabel: String = "Back",
    chosen: (Food) -> Portion? = { null },
    use: ((Food, Portion) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    var step by rememberSaveable(saver = stepSaver) { mutableStateOf<Step>(Step.Scanning) }
    var typed by rememberSaveable { mutableStateOf("") }

    fun look(code: String) {
        step = Step.Looking(code)
        scope.launch {
            val saved = d.withBarcode(code)
            if (saved != null) {
                if (use == null) view(saved) else step = Step.Found(saved, chosen(saved) ?: d.usualPortion(saved), null, true)
                return@launch
            }
            try {
                val product = findProduct(code)
                val food = product?.food
                if (food == null) {
                    step = Step.Unknown(code, product?.title ?: FoodTitle(""), product?.doubt)
                    haptics.play(Feel.FAILED)
                } else if (use == null) fill(Scanned(code, product.title, food, product.doubt))
                else step = Step.Found(food, food.firstPortion(), product.doubt, false)
            } catch (e: ProductsBusy) {
                step = Step.Failed(code, "$PRODUCT_SOURCE isn’t answering", "Try again in a minute, or use the nutrition label.")
                haptics.play(Feel.FAILED)
            } catch (e: IOException) {
                step = Step.Failed(code, "No connection", "New products are looked up online. The nutrition label works without internet.")
                haptics.play(Feel.FAILED)
            }
        }
    }
    val label = { code: String, title: FoodTitle -> fill(Scanned(code, title, label = true)) }

    Column(Modifier.fillMaxSize()) {
        PageHeader("Scan package", back, backLabel) {
            if (step !is Step.Scanning && step !is Step.Looking)
                TextAction({ step = Step.Scanning }, edge = Edge.END) { Text("Scan again") }
        }
        if (step == Step.Scanning)
            Viewfinder(
                Modifier.weight(1f),
                code = ::look,
                label = { fill(Scanned(null, FoodTitle(""), label = true, photo = it)) },
                photograph = "Scan label",
            ) {
                SecondAction("Type barcode") { step = Step.Typing }
            }
        else {
            val foot = remember { PageFoot() }
            CompositionLocalProvider(LocalPageFoot provides foot) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (val now = step) {
                        Step.Scanning -> {}
                        Step.Typing -> {
                            val field = remember { FocusRequester() }
                            val code = productCode(typed)
                            Panel {
                                Input("Number below the barcode", typed, true, Modifier.fillMaxWidth().focusRequester(field), enter = Enter.CLOSE) {
                                    typed = it
                                }
                                StartTyping(field)
                                if (code == null && typed.count { it.isDigit() } >= 12) Problem("One of the digits isn’t right.")
                                Action("Look up", code != null) { look(code!!) }
                            }
                        }
                        is Step.Looking ->
                            Row(
                                Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(Modifier.size(20.dp))
                                Text("Looking up " + now.code + "…")
                            }
                        is Step.Found -> {
                            Panel { PortionEditor(now.food, now.portion, action, open = true) { use?.invoke(now.food, it) } }
                            now.food.servingSize()?.let { Hint(it) }
                            if (now.saved) Hint("You already have this one, so it wasn’t looked up.")
                            else {
                                SourceHint(now.food.barcode.orEmpty(), now.doubt)
                                TextAction({ fill(Scanned(now.food.barcode, parseTitle(now.food.name), now.food, now.doubt)) }) {
                                    Text("Correct the numbers")
                                }
                            }
                        }
                        is Step.Unknown -> {
                            Panel {
                                Heading(now.title.main.ifBlank { "Not listed yet" })
                                Text(
                                    when (now.doubt) {
                                        null -> "$PRODUCT_SOURCE doesn’t know the barcode ${now.code}."
                                        Doubt.NO_NUMBERS -> "$PRODUCT_SOURCE lists this product without its calories."
                                        else -> "The numbers that $PRODUCT_SOURCE lists for this product can’t be right."
                                    } + " Add it once, and MiraFit knows the barcode from then on.",
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                                Action("Scan nutrition label") { label(now.code, now.title) }
                                SecondAction("Type the numbers") { fill(Scanned(now.code, now.title)) }
                            }
                            TextAction({ step = Step.Typing }) { Text("Type another barcode") }
                        }
                        is Step.Failed -> {
                            Panel {
                                Heading(now.title)
                                Text(now.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                Action("Try again") { look(now.code) }
                                SecondAction("Scan nutrition label") { label(now.code, FoodTitle("")) }
                            }
                            TextAction({ step = Step.Typing }) { Text("Type another barcode") }
                        }
                    }
                }
            }
            foot.Show()
        }
    }
}

private enum class CameraState { ASKING, REFUSED, READY, FAILED }

/**
 * The picture of the camera with its corners, and [other], the way to go on without it. Tells once what it found. A
 * nutrition label is photographed right here, by itself or with the button [photograph], and [label] gets the path of the
 * photo, or null without a camera. Without [code] only labels count.
 */
@Composable
private fun Viewfinder(
    m: Modifier,
    code: ((String) -> Unit)?,
    label: (String?) -> Unit,
    photograph: String,
    other: @Composable () -> Unit,
) {
    val c = LocalContext.current
    val activity = LocalActivity.current
    val haptics = LocalHaptics.current
    val frame = MaterialTheme.colorScheme.surfaceVariant
    var camera by remember { mutableStateOf(if (c.mayUseCamera()) CameraState.READY else CameraState.ASKING) }
    var near by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val shutter = remember { Shutter(labelsOnly = code == null) }
    val scope = rememberCoroutineScope()
    val access = rememberCameraAccess { camera = CameraState.REFUSED }
    LaunchedEffect(Unit) { if (camera == CameraState.ASKING) access { camera = CameraState.READY } }
    // The access can also be given in Android's settings.
    LifecycleResumeEffect(Unit) {
        if (camera == CameraState.REFUSED && c.mayUseCamera()) camera = CameraState.READY
        onPauseOrDispose {}
    }
    fun photo() {
        if (found) return
        found = true
        failed = false
        scope.launch {
            val file = labelPhoto(c)
            try {
                withTimeout(PHOTO_TIME) { checkNotNull(shutter.shoot)(file) }
                haptics.play(Feel.DONE)
                label(file.path)
            } catch (e: Exception) {
                file.delete()
                currentCoroutineContext().ensureActive()
                haptics.play(Feel.FAILED)
                failed = true
                found = false
            }
        }
    }
    Column(m.padding(top = 10.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(CardShape).background(frame)) {
            when (camera) {
                CameraState.ASKING -> {}
                CameraState.READY -> {
                    packageCamera(
                        Modifier.fillMaxSize(),
                        shutter,
                        {
                            near = it == Seen.LabelNear || it == Seen.Label
                            if (it is Seen.Code && code != null && !found) {
                                found = true
                                haptics.play(Feel.DONE)
                                code(it.code)
                            }
                            // After a photo that failed, the next one waits for the button.
                            if (it == Seen.Label && !failed) photo()
                        },
                        { camera = CameraState.FAILED },
                    )
                    FrameCorners(near || found)
                }
                CameraState.REFUSED, CameraState.FAILED ->
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val refused = camera == CameraState.REFUSED
                        Heading(if (refused) "MiraFit may not use the camera" else "The camera didn’t open")
                        Text(
                            if (refused) "It is needed to see the package. The pictures are read on this phone and not kept."
                            else "Another app may be using it."
                        )
                        Action(if (refused) "Allow the camera" else "Try again") {
                            // Android asks twice at most. After that only its settings can allow it.
                            if (refused && activity?.shouldShowRequestPermissionRationale(CAMERA) == false) c.openAppSettings()
                            else access { camera = CameraState.READY }
                        }
                    }
            }
        }
        if (camera == CameraState.READY)
            Text(
                when {
                    found -> "Hold still…"
                    failed -> "The photo didn’t work. Hold still and tap $photograph."
                    near -> "Nutrition label found. Hold still."
                    code != null -> "Point at the barcode or the nutrition label."
                    else -> "Fit the nutrition table in the frame."
                },
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = TextAlign.Center,
            )
        ButtonPair({ SecondAction(photograph, !found) { if (camera == CameraState.READY) photo() else label(null) } }, other)
    }
}

/** How long the camera may take for a photo, in milliseconds. */
private const val PHOTO_TIME = 10_000L

/** The camera over the form of an ingredient, which is open while someone waits for a photo of the label. */
@Stable
internal class LabelCamera {
    var open by mutableStateOf(false)
        private set
    private var google: () -> Unit = {}
    private var taken: (String) -> Unit = {}

    /** [taken] gets the path of the photo. [google] opens Google's scanner instead. */
    fun open(google: () -> Unit, taken: (String) -> Unit) {
        this.google = google
        this.taken = taken
        open = true
    }

    fun close() {
        open = false
    }

    fun toGoogle() {
        close()
        google()
    }

    fun take(photo: String) {
        close()
        taken(photo)
    }
}

/** A form with the [camera] over it while that is open. The form stays as it is, but can't be reached. */
@Composable
internal fun FormWithCamera(camera: LabelCamera, form: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().then(if (camera.open) Modifier.clearAndSetSemantics {} else Modifier), content = form)
        if (camera.open) {
            BackHandler(onBack = camera::close)
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) { detectTapGestures {} }) {
                PageHeader("Scan label", camera::close, "Close camera")
                Viewfinder(
                    Modifier.weight(1f),
                    code = null,
                    label = { if (it == null) camera.toGoogle() else camera.take(it) },
                    photograph = "Take photo",
                ) {
                    SecondAction("Google’s scanner", click = camera::toGoogle)
                }
            }
        }
    }

/** Four corners over the picture. They take the app's color while a label is in view. */
@Composable
private fun FrameCorners(near: Boolean) {
    val color = if (near) MaterialTheme.colorScheme.primary else Color.White
    Canvas(Modifier.fillMaxSize()) {
        val gap = 24.dp.toPx()
        val arm = 30.dp.toPx()
        fun line(x: Float, y: Float, dx: Float, dy: Float) =
            drawLine(color, Offset(x, y), Offset(x + dx, y + dy), 3.dp.toPx(), StrokeCap.Round)
        for ((x, inward) in listOf(gap to arm, size.width - gap to -arm)) {
            line(x, gap, inward, 0f)
            line(x, gap, 0f, arm)
            line(x, size.height - gap, inward, 0f)
            line(x, size.height - gap, 0f, -arm)
        }
    }
}
