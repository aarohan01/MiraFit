package dev.mirafit

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.security.SecureRandom
import java.time.LocalDate
import java.util.Base64
import javax.crypto.*
import javax.crypto.spec.*

/**
 * The encrypted files of MiraFit, by the four letters that each one starts with. More [rounds] make every guess at the
 * passphrase slower. The number belongs to the kind, so a new number needs a new kind, and the old ones stay here: a
 * file that was ever saved must open.
 */
internal enum class FileKind(private val rounds: Int, private val headerChecked: Boolean = true) {
    // Up to 0.6.17. The header of the first one is not part of what is checked.
    MF01(210_000, headerChecked = false),
    MFR1(210_000),
    MFH1(210_000),
    /** A backup. */
    MF02(600_000),
    /** A recovery copy: a diary as it was found, which may be damaged. */
    MFR2(600_000),
    /** Health readings alone. */
    MFH2(600_000);

    private fun cipher(pass: String, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
        require(pass.length >= 10) { "Use at least 10 characters" }
        // What the key comes from doesn't stay in memory longer than it is needed.
        val chars = pass.toCharArray()
        val spec = PBEKeySpec(chars, salt, rounds, 256)
        val bytes =
            try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                chars.fill(' ')
                spec.clearPassword()
            }
        val key =
            try {
                SecretKeySpec(bytes, "AES")
            } finally {
                bytes.fill(0)
            }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, iv))
            if (headerChecked) updateAAD(name.toByteArray())
        }
    }

    fun lock(text: String, pass: String): ByteArray {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        return name.toByteArray() + salt + iv + cipher(pass, salt, iv, Cipher.ENCRYPT_MODE).doFinal(text.toByteArray())
    }

    fun unlock(bytes: ByteArray, pass: String): String {
        require(bytes.size > 48 && of(bytes) == this) { "Unsupported file" }
        return cipher(pass, bytes.copyOfRange(4, 20), bytes.copyOfRange(20, 32), Cipher.DECRYPT_MODE)
            .doFinal(bytes, 32, bytes.size - 32)
            .decodeToString()
    }

    companion object {
        private val names = Regex("MF([RH]\\d|\\d\\d)")

        /** The kind of a file, or null when it is none of MiraFit. */
        fun of(bytes: ByteArray): FileKind? {
            val name = bytes.take(4).toByteArray().decodeToString()
            return entries.firstOrNull { it.name == name } ?: if (names.matches(name)) throw NewerDiary() else null
        }
    }
}

private const val PHOTOS = "photos"
private const val SAVED_BY = "savedBy"

/** What a backup holds beside the diary. */
internal val BACKUP_EXTRAS = setOf(PHOTOS, SAVED_BY)

private class BackupExtras(
    val photos: Map<String, String>? = null,
    /** The version code of the MiraFit that saved it. Absent before 0.6.17. */
    val savedBy: Int? = null,
)

/** Puts food photos and the version of MiraFit beside the diary. Older versions of MiraFit ignore them. */
private fun withExtras(json: String, photos: Map<String, ByteArray>, version: Int): String {
    // A diary that cannot be read is still exported as it is.
    val tree = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return json
    if (photos.isNotEmpty())
        tree.add(PHOTOS, Gson().toJsonTree(photos.mapValues { Base64.getEncoder().encodeToString(it.value) }))
    tree.addProperty(SAVED_BY, version)
    return tree.toString()
}

/** An encrypted copy of the diary with its health readings and [photos]. */
fun backup(
    d: Diary,
    pass: String,
    photos: Map<String, ByteArray> = emptyMap(),
    version: Int = BuildConfig.VERSION_CODE,
): ByteArray = FileKind.MF02.lock(withExtras(encode(d), photos, version), pass)

/** A backup that was opened again, so that it is known to work before it is saved anywhere. */
internal fun provenBackup(d: Diary, pass: String, photos: Map<String, ByteArray>): ByteArray =
    backup(d, pass, photos).also { bytes ->
        val opened = openBackup(bytes, pass)
        check(!opened.repaired && opened.diary.log.size == d.log.size && opened.diary.foods.size == d.foods.size) {
            "The backup could not be opened again"
        }
    }

internal fun encryptedRecoveryCopy(
    raw: String,
    pass: String,
    photos: Map<String, ByteArray> = emptyMap(),
): ByteArray = FileKind.MFR2.lock(withExtras(raw, photos, BuildConfig.VERSION_CODE), pass)

internal val READINGS_ONLY = setOf(FileKind.MFH1, FileKind.MFH2)

/** What was in a backup file. */
internal class OpenedBackup(
    val diary: Diary,
    val photos: Map<String, ByteArray>,
    val repaired: Boolean,
    val repairs: Repairs,
    /** Parts that this version of MiraFit doesn't know, so it would leave them out. */
    val unknown: Set<String>,
)

/** Opens a backup, or the copy of a diary that was replaced. */
internal fun openBackup(bytes: ByteArray, pass: String, own: Int = BuildConfig.VERSION_CODE): OpenedBackup {
    val kind = FileKind.of(bytes)
    require(kind != null && kind !in READINGS_ONLY) { "Unsupported backup file" }
    val json = kind.unlock(bytes, pass)
    val extras = runCatching { Gson().fromJson(json, BackupExtras::class.java) }.getOrNull() ?: BackupExtras()
    val opened =
        try {
            openDiary(json)
        } catch (e: Exception) {
            throw if ((extras.savedBy ?: 0) > own) NewerDiary() else e
        }
    // One photo that can't be read must not keep the diary away.
    val photos =
        extras.photos.orEmpty()
            .mapNotNull { (id, text) -> runCatching { id to Base64.getDecoder().decode(text) }.getOrNull() }
            .toMap()
    return OpenedBackup(opened.diary, photos, opened.repaired, opened.repairs, unknownParts(json))
}

/**
 * The diary in a backup. The readings of [d] stay, and the backup fills the gaps in them. [keepPhotos] receives the
 * photos in the backup once its diary proves readable.
 */
fun restore(
    bytes: ByteArray,
    pass: String,
    d: Diary,
    keepPhotos: (Map<String, ByteArray>) -> Unit = {},
): Diary = recoverDiaryBackup(bytes, pass, d.health, keepPhotos)

internal fun recoverDiaryBackup(
    bytes: ByteArray,
    pass: String,
    localHealth: Map<String, Reading>,
    keepPhotos: (Map<String, ByteArray>) -> Unit = {},
): Diary {
    val opened = openBackup(bytes, pass)
    keepPhotos(opened.photos)
    return opened.diary.copy(health = localHealth.filledFrom(opened.diary.health))
}

/**
 * The diary for Export all data. Anyone who gets that file can read it, and it is the one that is uploaded for Mira, so
 * it leaves out health readings, what was deleted, and everything about the weight.
 */
internal fun Diary.forExport(today: LocalDate): Diary =
    copy(
        health = emptyMap(),
        complete = reportableDays(today),
        trash = null,
        plans = plans?.map { it.copy(kg = null) },
        weightGoal = null,
        weightAnswer = null,
        planSelf = null,
        planAnswer = null,
        planChange = null,
        body = null,
        rests = null,
        sources = null,
        workouts = null,
        ownFrom = null,
        ownDays = null,
    ).withoutUnusedFoods()

fun csv(d: Diary): String {
    fun quote(x: String): String {
        // A spreadsheet takes these for a formula, also behind spaces, and drops a tab or a line break at the start.
        val formula = x.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || x.firstOrNull() in listOf('\t', '\r')
        val safe = if (formula) "'" + x else x
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
    return "date,category,food,amount,unit,edible_percent,kcal,protein_g,carbs_g,fat_g,fiber_g\r\n" +
        d.log.joinToString("\r\n") { e ->
            with(e.portion) {
                listOf(
                        e.date,
                        quote(d.categories[e.category]),
                        quote(d.food(food).name),
                        amount,
                        quote(unit),
                        edible,
                        e.n.kcal,
                        e.n.knownProtein ?: "",
                        e.n.knownCarbs ?: "",
                        e.n.knownFat ?: "",
                        e.n.fiber ?: "",
                    )
                    .joinToString(",")
            }
        }
}
