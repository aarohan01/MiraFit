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

fun backup(d: Diary, pass: String): ByteArray {
    val rng = SecureRandom()
    val salt = ByteArray(16).also { rng.nextBytes(it) }
    val iv = ByteArray(12).also { rng.nextBytes(it) }
    return "MF01".toByteArray() +
        salt +
        iv +
        cipher(pass, salt, iv, Cipher.ENCRYPT_MODE)
            .doFinal(encode(d.copy(health = emptyMap())).toByteArray())
}

fun restore(bytes: ByteArray, pass: String, d: Diary): Diary {
    require(bytes.size > 48 && bytes.take(4).toByteArray().decodeToString() == "MF01")
    val c = cipher(pass, bytes.copyOfRange(4, 20), bytes.copyOfRange(20, 32), Cipher.DECRYPT_MODE)
    return decode(c.doFinal(bytes, 32, bytes.size - 32).decodeToString()).copy(health = d.health)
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
