package dev.mirafit

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.*
import javax.crypto.spec.*

internal fun cipher(pass: String, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
    require(pass.length >= 10) { "Use at least 10 characters" }
    val spec = PBEKeySpec(pass.toCharArray(), salt, 210000, 256)
    val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    spec.clearPassword()
    return Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    }
}

private const val MEAL_BACKUP_KIND = "MF01"
private const val RECOVERY_COPY_KIND = "MFR1"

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
): ByteArray = encryptDiarySnapshot(withExtras(encode(d), photos, version), pass, MEAL_BACKUP_KIND)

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
): ByteArray = encryptDiarySnapshot(withExtras(raw, photos, BuildConfig.VERSION_CODE), pass, RECOVERY_COPY_KIND)

private fun encryptDiarySnapshot(json: String, pass: String, kind: String): ByteArray {
    val rng = SecureRandom()
    val salt = ByteArray(16).also { rng.nextBytes(it) }
    val iv = ByteArray(12).also { rng.nextBytes(it) }
    val header = kind.toByteArray()
    val encrypt = cipher(pass, salt, iv, Cipher.ENCRYPT_MODE)
    // The legacy meal header was not AAD. Keep its format compatible with saved backups.
    if (kind == RECOVERY_COPY_KIND) encrypt.updateAAD(header)
    return header + salt + iv + encrypt.doFinal(json.toByteArray())
}

private fun decryptDiarySnapshot(bytes: ByteArray, pass: String, kind: String): String {
    require(bytes.size > 48 && bytes.copyOfRange(0, 4).decodeToString() == kind)
    val decrypt =
        cipher(pass, bytes.copyOfRange(4, 20), bytes.copyOfRange(20, 32), Cipher.DECRYPT_MODE)
    if (kind == RECOVERY_COPY_KIND) decrypt.updateAAD(bytes.copyOfRange(0, 4))
    return decrypt.doFinal(bytes, 32, bytes.size - 32).decodeToString()
}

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
    val kind = bytes.take(4).toByteArray().decodeToString()
    require(kind == MEAL_BACKUP_KIND || kind == RECOVERY_COPY_KIND) { "Unsupported backup file" }
    val json = decryptDiarySnapshot(bytes, pass, kind)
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

fun csv(d: Diary): String {
    fun quote(x: String): String {
        val safe = if (x.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'" + x else x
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
