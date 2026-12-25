package dev.mirafit

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Status
import java.net.UnknownHostException
import java.util.concurrent.ExecutionException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What MiraFit says when Google refuses, so that it can be put right. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoogleAccessTest {
    private fun problem(code: Int, message: String? = null) = googleProblem(ApiException(Status(code, message)))

    @Test
    fun anAppThatIsNotRegisteredIsNamedInEveryWayGoogleSaysIt() {
        assertEquals(UNKNOWN_APP, problem(10))
        assertEquals(UNKNOWN_APP, problem(16, "[28444] Developer console is not set up correctly."))
        assertEquals(UNKNOWN_APP, problem(8, "Developer console is not set up correctly."))
        assertEquals(UNKNOWN_APP, googleProblem(ExecutionException(ApiException(Status(10)))))
    }

    @Test
    fun theOtherReasonsAreToldApart() {
        assertEquals(NO_ACCESS, problem(16))
        assertEquals(NO_GOOGLE, problem(7))
        assertEquals(SIGN_IN_AGAIN, problem(4))
        assertEquals("Google gave no access, with error 8.", problem(8))
        assertEquals(NO_GOOGLE, googleProblem(UnknownHostException()))
        assertEquals(SIGN_IN_AGAIN, googleProblem(GoogleTrouble(SIGN_IN_AGAIN)))
    }

    @Test
    fun anAnswerOfDriveSaysWhatToDo() {
        fun refused(status: Int, body: String = "") = googleProblem(GoogleRefusal(status, body))
        assertTrue(refused(403, """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}""").endsWith("Turn on its API there."))
        assertEquals("Your Google storage is full.", refused(403, """{"reason":"storageQuotaExceeded"}"""))
        assertEquals(SIGN_IN_AGAIN, refused(401))
        assertEquals("Google refused, with error 500.", refused(500))
    }

    @Test
    fun aClosedPageIsNoYes() {
        val answer = googleAnswer(RuntimeEnvironment.getApplication(), null)
        assertEquals(NO_ACCESS, googleProblem(answer.exceptionOrNull()!!))
    }

    @Test
    fun theBackupPageShowsTheReason() {
        val today = java.time.LocalDate.of(2026, 12, 25)
        val failed = AutoBackup("Google Drive", true, failed = true, reason = SIGN_IN_AGAIN, last = today.atTime(8, 10))
        assertEquals("$SIGN_IN_AGAIN The last copy is from today.", backupStatus(failed, today, today).note)
    }
}
