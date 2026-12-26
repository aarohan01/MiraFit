package dev.mirafit

import android.app.Activity
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** The last digit of a barcode follows from the others, so a misread or mistyped number is noticed. */
private fun checks(digits: String): Boolean =
    digits.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum() % 10 == 0

/** The full number of a short UPC-E code, which leaves zeros out. */
private fun longUpc(e: String): String? {
    if (e.length != 8 || e[0] !in "01") return null
    val d = e.substring(1, 7)
    val middle =
        when (d[5]) {
            '0', '1', '2' -> d.substring(0, 2) + d[5] + "0000" + d.substring(2, 5)
            '3' -> d.substring(0, 3) + "00000" + d.substring(3, 5)
            '4' -> d.substring(0, 4) + "00000" + d[4]
            else -> d.substring(0, 5) + "0000" + d[5]
        }
    return e[0] + middle + e[7]
}

/**
 * The number of a product as 13 digits, or 8 for a short European one. A number from the United States has 12 and gets
 * a zero in front, so that both ways to read it are the same product. Null when it is no product's number.
 */
fun productCode(raw: String, short: Boolean = false): String? {
    val digits = raw.filterNot { it.isWhitespace() || it == '-' }
    if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
    val full = if (short) longUpc(digits) ?: return null else digits
    return when (full.length) {
        8 -> full
        12 -> "0$full"
        13 -> full
        else -> null
    }?.takeIf { checks(it) && it.any { c -> c != '0' } }
}

/** The ingredient in Kitchen that belongs to a barcode. */
fun Diary.withBarcode(code: String): Food? = foods.lastOrNull { it.barcode == code && !it.deleted && !it.recipe }

/**
 * Opens Google's scanner, which needs no access to the camera, and returns the number of a product. Null when the
 * person closed it. Tests put something else here.
 */
internal var scanBarcode: suspend (Activity) -> String? = ::scanWithGoogle

private suspend fun scanWithGoogle(activity: Activity): String? = suspendCancellableCoroutine { waiting ->
    val options =
        GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
            .enableAutoZoom()
            .build()
    GmsBarcodeScanning.getClient(activity, options)
        .startScan()
        .addOnSuccessListener { found ->
            val raw = found.rawValue.orEmpty()
            // A number that fails its own check is passed on, so that the page can say so.
            if (waiting.isActive) waiting.resume(productCode(raw, found.format == Barcode.FORMAT_UPC_E) ?: raw)
        }
        .addOnCanceledListener { if (waiting.isActive) waiting.resume(null) }
        .addOnFailureListener { if (waiting.isActive) waiting.resumeWithException(it) }
}
