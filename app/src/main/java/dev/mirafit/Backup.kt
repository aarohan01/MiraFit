package dev.mirafit

import java.security.SecureRandom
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

fun backup(d: Diary, pass: String): ByteArray =
    encryptDiarySnapshot(encode(d.copy(health = emptyMap())), pass, MEAL_BACKUP_KIND)

internal fun encryptedRecoveryCopy(raw: String, pass: String): ByteArray =
    encryptDiarySnapshot(raw, pass, RECOVERY_COPY_KIND)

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

fun restore(bytes: ByteArray, pass: String, d: Diary): Diary =
    decode(decryptDiarySnapshot(bytes, pass, MEAL_BACKUP_KIND)).copy(health = d.health)

internal fun recoverDiaryBackup(
    bytes: ByteArray,
    pass: String,
    localHealth: Map<String, Reading>,
): Diary {
    val kind = bytes.take(4).toByteArray().decodeToString()
    return when (kind) {
        MEAL_BACKUP_KIND ->
            decode(decryptDiarySnapshot(bytes, pass, kind)).copy(health = localHealth)
        RECOVERY_COPY_KIND ->
            decode(decryptDiarySnapshot(bytes, pass, kind)).let {
                it.copy(health = localHealth + it.health)
            }
        else -> error("Unsupported backup file")
    }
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
