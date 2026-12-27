package dev.mirafit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp

/** Where **Choose photo** leads, for a label as well as for the picture of a food. */
internal enum class PhotosFrom(val label: String, val note: String) {
    ASK("Ask each time", "Gallery or Files"),
    GALLERY("Gallery", "Your photos and albums"),
    FILES("Files", "Folders, downloads, and cloud storage"),
}

private const val PHOTOS_FROM = "photosFrom"

private fun saved(c: Context) = c.getSharedPreferences("appearance", 0)

internal fun photosFrom(c: Context): PhotosFrom =
    saved(c).getString(PHOTOS_FROM, null).let { name -> PhotosFrom.entries.firstOrNull { it.name == name } ?: PhotosFrom.ASK }

internal fun choosePhotosFrom(c: Context, from: PhotosFrom) = saved(c).edit().putString(PHOTOS_FROM, from.name).apply()

/** Android's file picker opens the folder used last, which can be the one for backups. So it is told to start at the images. */
internal class OpenImage : OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input)
            .putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildRootUri("com.android.providers.media.documents", "images_root"),
            )
}

/** Opens the place that was chosen for photos, or asks for it. [done] receives the photo. */
@Composable
internal fun rememberPhotoChoice(problem: (String) -> Unit, done: (Uri) -> Unit): () -> Unit {
    val c = LocalContext.current
    var asking by rememberSaveable { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) done(uri) }
    val files = rememberLauncherForActivityResult(OpenImage()) { uri -> if (uri != null) done(uri) }
    fun open(from: PhotosFrom) {
        runCatching {
                if (from == PhotosFrom.FILES) files.launch(arrayOf("image/*"))
                else gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
            .onFailure { problem("Your photos could not be opened.") }
    }
    Passing(true.takeIf { asking }) {
        PhotoPlaceSheet({ asking = false }) { from, always ->
            if (always) choosePhotosFrom(c, from)
            asking = false
            open(from)
        }
    }
    return {
        val from = photosFrom(c)
        if (from == PhotosFrom.ASK) asking = true else open(from)
    }
}

@Composable
private fun PhotoPlaceSheet(close: () -> Unit, choose: (PhotosFrom, Boolean) -> Unit) {
    var always by rememberSaveable { mutableStateOf(false) }
    BottomCard(close) {
        Column(Modifier.padding(bottom = 20.dp)) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) { Heading("Choose photo from") }
            SettingRow(PhotosFrom.GALLERY.label, PhotosFrom.GALLERY.note, R.drawable.ic_image) { choose(PhotosFrom.GALLERY, always) }
            HorizontalDivider(Modifier.padding(start = BesideIcon, end = 16.dp))
            SettingRow(PhotosFrom.FILES.label, PhotosFrom.FILES.note, R.drawable.ic_folder) { choose(PhotosFrom.FILES, always) }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SwitchRow("Always use this", "Change it in Settings, under Appearance", always) { always = it }
        }
    }
}

/** The same choice in Settings. */
@Composable
internal fun PhotoSettings() {
    val c = LocalContext.current
    var from by remember { mutableStateOf(photosFrom(c)) }
    Surface(
        Modifier.fillMaxWidth().semantics { testTag = "Photo place setting" },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(top = 16.dp)) {
            Box(Modifier.padding(horizontal = 16.dp)) { Subheading("Choose photo from") }
            PhotosFrom.entries.forEachIndexed { i, x ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = BesideIcon, end = 16.dp))
                ChoiceRow(x.label, x.note, x == from) {
                    choosePhotosFrom(c, x)
                    from = x
                }
            }
        }
    }
}
