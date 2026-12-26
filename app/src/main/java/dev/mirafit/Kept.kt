package dev.mirafit

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import com.google.gson.Gson

// Android can end MiraFit while another app is in front, and start it again on the way back. What was open and typed
// comes back then, because Android keeps it in between, as text. A passphrase is never in it.

/** All that Android keeps for an app has to stay under a megabyte, or the app is ended. */
private const val MOST_KEPT = 150_000

/** Another version can have other fields, so it starts anew instead of misreading them. */
private const val KEPT_BY = BuildConfig.VERSION_NAME + "/" + BuildConfig.VERSION_CODE + "\n"

/**
 * Lets Android keep something as the text of a [type], which [keep] makes from it and [open] turns back. What can't be
 * kept or read starts anew.
 */
internal fun <T : Any, K : Any> keptAs(type: Class<K>, keep: (T) -> K?, open: (K) -> T?): Saver<T, String> =
    Saver(
        save = { value ->
            runCatching { keep(value)?.let { Gson().toJson(it) } }.getOrNull()
                ?.takeIf { it.length <= MOST_KEPT }
                ?.let { KEPT_BY + it }
        },
        restore = { text ->
            if (!text.startsWith(KEPT_BY)) null
            else runCatching { Gson().fromJson(text.substring(KEPT_BY.length), type)?.let(open) }.getOrNull()
        },
    )

/** Lets Android keep a state that has nothing but numbers, texts and lists of those in it. */
internal fun <T : Any> keptState(type: Class<T>): Saver<MutableState<T>, String> =
    keptAs(type, { it.value }, { mutableStateOf(it) })

/** The same for a state that can be empty. */
internal fun <T : Any> keptOrNull(type: Class<T>): Saver<MutableState<T?>, String> =
    keptAs(type, { it.value }, { mutableStateOf<T?>(it) })
