package dev.mirafit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * What stays on the phone and what can leave it. Everything that reads new data, keeps it, or sends it somewhere belongs
 * here, in the words that the app uses for it.
 */
internal val privacy =
    listOf(
        "On this phone" to
            "Your diary, photos, goals, and readings are kept on this phone, where other apps can’t read them. MiraFit " +
                "has no account and no ads, and it collects no statistics about you. Foods are searched in a list that is " +
                "part of the app. Only the barcode of a new product is looked up online. Android’s own backup leaves MiraFit out.\n\n" +
                "MiraFit also keeps copies on this phone: a second copy of your diary, and for $COPY_DAYS days the one " +
                "from before each restore or repair. Widgets show some of your diary and readings on the home screen.",
        HEALTH to
            "With your permission, MiraFit reads steps, weight, height, body fat, active and total calories, sleep, and workouts, and older " +
                "days if you allow it. It never writes anything there. While MiraFit is closed, it reads only if you " +
                "allowed that in the settings of a widget.\n\n" +
                "Your height, birth date, sex, and body fat for the resting calories stay on this phone, typed or read, and " +
                "go nowhere but into your encrypted backups. So do the workouts you add and MiraFit’s own count of your calories.\n\n" +
                "Readings leave the phone only in encrypted files: backups, recovery copies, and the file with readings " +
                "that you can save on the $HEALTH page.",
        "Backups" to
            "Backups and recovery copies hold your diary, foods, photos, goals, Trash, and health readings. Only your " +
                "passphrase opens them. If they go to Google Drive, Google keeps the files and can see their names, " +
                "sizes, and dates, but not what is in them.\n\n" +
                "When you turn automatic backups off, MiraFit gives back its access to the folder. The files stay there " +
                "until you delete them.",
        "Files that anyone can read" to
            "Export for a spreadsheet and Export all data are not encrypted. The first holds your meals. The second also " +
                "holds your foods, recipes, fasts, and goals for calories, nutrients, steps, and sleep. Both leave out " +
                "health readings, Trash, your weight goal, and the details and workouts for your burned calories.",
        "Scanning a label" to
            "Google’s label scanner reads the photo on this phone. Google says that neither the photo nor its text is " +
                "sent to it. It does receive details about the phone, the version of MiraFit, an ID for the " +
                "installation, and how well the scanner worked.",
        "Scanning a package" to
            "While Scan package is open, MiraFit looks at the picture of the camera for a barcode or a nutrition label. " +
                "That happens on this phone, with parts made by Google, and no picture is kept or sent. Google receives " +
                "the same details as from the label scanner.\n\n" +
                "If the product isn’t in your Kitchen yet, MiraFit sends its number to $PRODUCT_SOURCE, a public list of " +
                "products. The website also sees your internet address and that the question comes from MiraFit. " +
                "It gets nothing from your diary. The answer is kept on this phone once you save or log the " +
                "product, and the next scan finds it there.",
        "Google Sheets" to
            "Only when you tap Sync with Google Sheets, MiraFit puts your foods, recipes, meals, and goals for calories " +
                "and protein in a private Sheet of your Google account, where they can be read. Health readings are left " +
                "out. Delete the Sheet to remove them.",
        "Mira inbox" to
            "The inbox is a website. It gets only the file from Export all data, and only when you upload it there. It " +
                "keeps the foods, recipes, and meals from it, and Mira reads them in ChatGPT. They stay online until you " +
                "press Delete inbox data on the website. A new upload replaces the one before.",
        "Taking it back" to
            "You can remove MiraFit’s access in Health Connect, and in the settings of your Google Account. Deleting " +
                "MiraFit or clearing its storage deletes the diary, the readings, and the copies on this phone. Files you " +
                "saved elsewhere, the Sheet, and the inbox stay. Save a backup first.",
    )

/** The page behind Privacy in Settings. */
@Composable
internal fun PrivacyPage() =
    privacy.forEach { (title, text) ->
        Panel {
            Box(Modifier.semantics(mergeDescendants = true) { heading() }) { Subheading(title) }
            text.split("\n\n").forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }

/** The same page, opened by Android from the permissions of Health Connect. */
class Privacy : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        loadCorners(this)
        setContent {
            MiraTheme {
                Column(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    PageHeader(PRIVACY, ::finish)
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PrivacyPage()
                    }
                }
            }
        }
    }
}
