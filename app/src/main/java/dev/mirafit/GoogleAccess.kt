package dev.mirafit

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException

/** Google said no. The message says why, and what to do about it. */
internal class GoogleTrouble(message: String) : Exception(message)

/** An answer of a Google service that is not a yes, with what it wrote about it. */
internal class GoogleRefusal(val status: Int, val body: String) : Exception("Google answered $status")

internal const val UNKNOWN_APP = "Google doesn’t know this app yet. It has to be registered once in Google Cloud."
internal const val NO_ACCESS =
    "Google gave no access. If you didn’t close its page yourself, this app may not be registered in Google Cloud yet."
internal const val NO_GOOGLE = "Google can’t be reached. Check the connection and try again."
internal const val SIGN_IN_AGAIN = "Google wants you to allow access again."

/** Why Google said no, in words that help. What has no words of its own keeps its number. */
internal fun googleProblem(e: Throwable): String =
    when (e) {
        is GoogleTrouble -> e.message!!
        is ExecutionException -> googleProblem(e.cause ?: IOException())
        is ApiException -> {
            // An app that is not registered is told so in one of these ways, depending on the version of Play services.
            val unknown = e.message.orEmpty().let { "28444" in it || "developer console" in it.lowercase() }
            when {
                unknown || e.statusCode == CommonStatusCodes.DEVELOPER_ERROR -> UNKNOWN_APP
                e.statusCode == CommonStatusCodes.CANCELED -> NO_ACCESS
                e.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED -> SIGN_IN_AGAIN
                e.statusCode == CommonStatusCodes.NETWORK_ERROR || e.statusCode == CommonStatusCodes.TIMEOUT -> NO_GOOGLE
                else -> "Google gave no access, with error ${e.statusCode}."
            }
        }
        is GoogleRefusal ->
            when {
                "accessNotConfigured" in e.body || "SERVICE_DISABLED" in e.body ->
                    "This Google service is still off in your Google Cloud project. Turn on its API there."
                "storageQuotaExceeded" in e.body -> "Your Google storage is full."
                e.status == 401 || "insufficientPermissions" in e.body -> SIGN_IN_AGAIN
                else -> "Google refused, with error ${e.status}."
            }
        is IOException, is TimeoutException -> NO_GOOGLE
        else -> "Google didn’t answer as expected. Try again later."
    }

/** Goes on only after a yes, and otherwise keeps what Google wrote. */
internal fun HttpURLConnection.refuseUnlessGood() {
    if (responseCode !in 200..299)
        throw GoogleRefusal(responseCode, errorStream?.use { it.readNBytes(8192).decodeToString() }.orEmpty())
}

/** The key that Google's page handed over with [answer], which is null when the page was closed. */
internal fun googleAnswer(c: Context, answer: Intent?): Result<String> = runCatching {
    if (answer == null) throw GoogleTrouble(NO_ACCESS)
    Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(answer).accessToken
        ?: throw GoogleTrouble(NO_ACCESS)
}
