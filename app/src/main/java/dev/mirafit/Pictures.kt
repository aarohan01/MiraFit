package dev.mirafit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A built-in icon. Foods save its [name], so names must not change. */
internal class FoodIcon(val name: String, val label: String, val image: Int)

internal val foodIcons =
    listOf(
        FoodIcon("salad", "Salad", R.drawable.ic_salad),
        FoodIcon("soup", "Bowl", R.drawable.ic_soup),
        FoodIcon("pot", "Cooking pot", R.drawable.ic_cookingpot),
        FoodIcon("drumstick", "Chicken", R.drawable.ic_drumstick),
        FoodIcon("egg", "Egg", R.drawable.ic_egg),
        FoodIcon("milk", "Milk", R.drawable.ic_milk),
        FoodIcon("coffee", "Coffee", R.drawable.ic_coffee),
        FoodIcon("apple", "Apple", R.drawable.ic_apple),
        FoodIcon("wheat", "Wheat", R.drawable.ic_wheat),
        FoodIcon("nut", "Nut", R.drawable.ic_nut),
        FoodIcon("leaf", "Leaf", R.drawable.ic_leaf),
        FoodIcon("droplet", "Oil", R.drawable.ic_droplet),
        FoodIcon("flame", "Spicy", R.drawable.ic_flame),
    )

private const val PHOTO = "photo:"
private val photoIds = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

/** The photo that [icon] names, or null for a built-in or automatic icon. */
internal fun photoId(icon: String?): String? =
    icon?.takeIf { it.startsWith(PHOTO) }?.removePrefix(PHOTO)?.takeIf(photoIds::matches)

/** Every photo a diary, a recovery copy, or a draft refers to. */
internal fun photosNamedIn(text: String): Set<String> =
    Regex(PHOTO + "(" + photoIds.pattern + ")").findAll(text).map { it.groupValues[1] }.toSet()

internal fun Diary.withIcon(key: String, icon: String?): Diary =
    copy(foods = foods.map { if (it.key == key) it.copy(icon = icon) else it })

/** Small square photos in MiraFit's private files. A food refers to its photo by id. */
internal object FoodPhotos {
    // Enough for the largest picture on a sharp screen, and small enough for a backup.
    private const val SIDE = 288
    private const val LARGEST_FILE = 1_000_000
    private const val DAY = 86_400_000L
    private val opened = LruCache<String, ImageBitmap>(120)

    private fun folder(c: Context) = File(c.filesDir, "food-photos")

    private fun file(c: Context, id: String) = File(folder(c), "$id.jpg")

    fun inMemory(id: String): ImageBitmap? = opened.get(id)

    fun open(c: Context, id: String): ImageBitmap? =
        opened.get(id)
            ?: BitmapFactory.decodeFile(file(c, id).path)?.asImageBitmap()?.also { opened.put(id, it) }

    /** Keeps the middle of a picture as a small square and returns the icon that shows it. */
    fun keep(c: Context, uri: Uri): String? =
        runCatching {
                val source =
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { decoder, info, _ ->
                        val scale = SIDE.toDouble() / minOf(info.size.width, info.size.height)
                        if (scale < 1)
                            decoder.setTargetSize(
                                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                                (info.size.height * scale).roundToInt().coerceAtLeast(1),
                            )
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                val side = minOf(source.width, source.height)
                val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                Canvas(square).apply {
                    // A picture without a background would turn black as a JPEG.
                    drawColor(android.graphics.Color.WHITE)
                    drawBitmap(source, -(source.width - side) / 2f, -(source.height - side) / 2f, null)
                }
                val id = id()
                val bytes = java.io.ByteArrayOutputStream()
                check(square.compress(Bitmap.CompressFormat.JPEG, 82, bytes))
                write(c, id, bytes.toByteArray())
                PHOTO + id
            }
            .getOrNull()

    private fun write(c: Context, id: String, bytes: ByteArray) {
        folder(c).mkdirs()
        val next = File(folder(c), "$id.new")
        next.writeBytes(bytes)
        next.takePlaceOf(file(c, id))
    }

    /** The photos to put in an encrypted copy of [diary]. */
    fun read(c: Context, diary: String): Map<String, ByteArray> =
        photosNamedIn(diary)
            .mapNotNull { id -> file(c, id).takeIf { it.isFile }?.let { id to it.readBytes() } }
            .toMap()

    /** Puts back the photos from an encrypted copy. Those already here stay as they are. */
    fun restore(c: Context, photos: Map<String, ByteArray>) =
        photos.forEach { (id, bytes) ->
            if (photoIds.matches(id) && bytes.size <= LARGEST_FILE && !file(c, id).exists()) write(c, id, bytes)
        }

    /** Deletes photos that none of [texts] name. New ones stay a day, in case they are about to be used. */
    fun clean(c: Context, texts: List<String>) {
        val used = texts.flatMapTo(mutableSetOf(), ::photosNamedIn)
        folder(c).listFiles().orEmpty()
            .filter { it.nameWithoutExtension !in used && it.lastModified() < System.currentTimeMillis() - DAY }
            .forEach { it.delete() }
    }
}

/** A food's photo or icon. [automatic] stands in until one is chosen, or when a photo is missing. */
@Composable
internal fun Picture(icon: String?, automatic: Int, size: Int, modifier: Modifier = Modifier.size(size.dp)) {
    val c = MaterialTheme.colorScheme
    val photo = photoId(icon)
    Box(
        modifier.clip(ControlShape).background(c.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (photo == null)
            Glyph(foodIcons.firstOrNull { it.name == icon }?.image ?: automatic, size = size / 2, tint = c.secondary)
        else {
            val context = LocalContext.current.applicationContext
            var missing by remember(photo) { mutableStateOf(false) }
            val image by
                produceState(FoodPhotos.inMemory(photo), photo) {
                    value = FoodPhotos.inMemory(photo)
                        ?: withContext(Dispatchers.IO) { FoodPhotos.open(context, photo) }
                    missing = value == null
                }
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: if (missing) Glyph(automatic, size = size / 2, tint = c.secondary) else Unit
        }
    }
}

/** Opens the icon choices. They stay open until one is chosen or the sheet is closed. */
@Composable
internal fun rememberIconSheet(icon: String?, automatic: Int, change: (String?) -> Unit): () -> Unit {
    var open by remember { mutableStateOf(false) }
    Passing(true.takeIf { open }) { IconSheet(icon, automatic, { open = false }, change) }
    return remember { { open = true } }
}

/** Makes a picture open the icon choices with a tap. */
internal fun Modifier.changesPicture(open: () -> Unit): Modifier =
    clip(ControlShape).clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Change icon" }

/**
 * The top of the page that fills in an ingredient or a recipe: its picture, its [name] called [label], and the lines
 * with what else can be said about it. These stay behind the words of [offer] until [more] is true, which a tap makes
 * so with [open]. [lines] are [ExtraLine]s, and the first one takes the modifier, for the cursor. [enter] and [entered]
 * are for the name while the lines are closed.
 */
@Composable
internal fun NameAndExtras(
    label: String,
    name: String,
    rename: (String) -> Unit,
    nameField: FocusRequester,
    icon: String?,
    automatic: Int,
    changeIcon: (String?) -> Unit,
    offer: String,
    more: Boolean,
    open: () -> Unit,
    enter: Enter = Enter.NEXT,
    entered: (() -> Unit)? = null,
    wrong: Boolean = false,
    packagePhoto: String? = null,
    lines: @Composable (Modifier) -> Unit,
) {
    val choosePicture = rememberIconSheet(icon, automatic, changeIcon)
    val firstLine = remember { FocusRequester() }
    var opened by remember { mutableStateOf(false) }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Picture(icon, automatic, 72, Modifier.size(72.dp).changesPicture(choosePicture))
            Column(Modifier.weight(1f)) {
                Input(
                    label,
                    name,
                    m = Modifier.fillMaxWidth().focusRequester(nameField),
                    textStyle = TextStyle(fontSize = TextSize.TITLE, fontWeight = FontWeight.Bold, letterSpacing = (-.3).sp),
                    enter = if (more) Enter.NEXT else enter,
                    entered = entered.takeIf { !more },
                    look = FieldLook.LINE,
                    wrong = wrong,
                    update = rename,
                )
                if (!more)
                    TextAction({
                        open()
                        opened = true
                    }) {
                        Text(offer)
                    }
            }
        }
        Fold(more) {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lines(Modifier.focusRequester(firstLine))
                StartTyping(firstLine, opened)
                PictureLine(icon, packagePhoto, choosePicture, changeIcon)
            }
        }
    }
}

/** Something about a food that can stay empty. It stands under the picture, and its value under the name. */
@Composable
internal fun ExtraLine(
    label: String,
    hint: String,
    value: String,
    m: Modifier = Modifier,
    enter: Enter = Enter.NEXT,
    entered: (() -> Unit)? = null,
    update: (String) -> Unit,
) {
    val scale = (LocalDensity.current.fontScale / 1.4f).coerceAtLeast(1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label.substringBefore(" (").substringBefore(","),
            Modifier.width(86.dp * scale).clearAndSetSemantics {},
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Input(label, value, m = Modifier.weight(1f).then(m), enter = enter, entered = entered, look = FieldLook.LINE, hint = hint, update = update)
    }
}

/**
 * A picture is an extra, so it stays on one quiet line. It never speaks of a photo to take, because next to a label
 * that sounds like the scan. [open] shows the icons and the photos, and [packagePhoto] is the front of the package.
 */
@Composable
internal fun PictureLine(icon: String?, packagePhoto: String?, open: () -> Unit, change: (String?) -> Unit) {
    val chosen = photoId(icon) != null
    Liner {
        Box(Modifier.weight(1f)) { Hint(if (chosen) "Food picture added" else "Food picture (optional)") }
        TextAction(open, edge = if (chosen) null else Edge.END) { Text(if (chosen) "Change" else "Add picture") }
        if (chosen)
            EdgeIcon({ change(null) }, Edge.END, 6.dp) { Cross("Remove photo") }
    }
    if (packagePhoto != null && icon != packagePhoto)
        TextAction({ change(packagePhoto) }) { Text("Use the photo of the package") }
}

private fun shot(c: Context): File =
    File(File(c.cacheDir, "label-capture").apply { mkdirs() }, "food.jpg")

internal class PhotoSource(val take: () -> Unit, val choose: () -> Unit)

/** The camera and the photos of the phone. [done] receives the icon that shows the new photo. */
@Composable
internal fun rememberPhotoSource(problem: (String) -> Unit, done: (String) -> Unit): PhotoSource {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val finish by rememberUpdatedState(done)
    fun keep(uri: Uri, temporary: File? = null) {
        scope.launch {
            val icon = withContext(Dispatchers.IO) { FoodPhotos.keep(c, uri).also { temporary?.delete() } }
            if (icon == null) problem("Could not open this photo. Try another one.") else finish(icon)
        }
    }
    val camera =
        rememberLauncherForActivityResult(TakePicture()) { ok ->
            if (ok) keep(Uri.fromFile(shot(c)), shot(c)) else shot(c).delete()
        }
    val choose = rememberPhotoChoice(problem) { keep(it) }
    val access = rememberCameraAccess { problem("MiraFit may not use the camera. Choose a photo instead.") }
    return PhotoSource(
        take = {
            access {
                runCatching { camera.launch(FileProvider.getUriForFile(c, c.packageName + ".labels", shot(c))) }
                    .onFailure { problem("The camera could not be opened. Choose a photo instead.") }
            }
        },
        choose = choose,
    )
}

/** The built-in icons, and a photo from the camera or the phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconSheet(current: String?, automatic: Int, close: () -> Unit, change: (String?) -> Unit) {
    var problem by remember { mutableStateOf("") }
    fun pick(icon: String?) {
        change(icon)
        close()
    }
    val photo = rememberPhotoSource({ problem = it }, ::pick)
    val c = MaterialTheme.colorScheme
    AskSheet("Icon or photo", close) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            foodIcons.forEach { icon ->
                val chosen = icon.name == current
                Box(
                    Modifier.size(46.dp)
                        .clip(ControlShape)
                        .background(if (chosen) c.primaryContainer else c.surfaceVariant)
                        .then(if (chosen) Modifier.border(1.5.dp, c.primary, ControlShape) else Modifier)
                        .clickable(role = Role.Button) { pick(icon.name) }
                        .semantics { selected = chosen },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(icon.image, icon.label, 23, if (chosen) c.onPrimaryContainer else c.secondary)
                }
            }
        }
        ButtonPair(
            { SecondAction("Take photo", icon = ImageVector.vectorResource(R.drawable.ic_camera), click = photo.take) },
            { SecondAction("Choose photo", icon = ImageVector.vectorResource(R.drawable.ic_image), click = photo.choose) },
        )
        if (problem.isNotEmpty()) Problem(problem)
        if (current != null) TextAction({ pick(null) }) { Text("Use the automatic icon") }
    }
}
