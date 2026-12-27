package net.ramadas.aiglances

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.runBlocking
import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.KeystoreCredentialStore
import net.ramadas.aiglances.data.Server
import net.ramadas.aiglances.data.SetupLink
import net.ramadas.aiglances.refresh.withDemo
import net.ramadas.aiglances.ui.MainActivity
import net.ramadas.aiglances.ui.qrCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import kotlin.random.Random

/** Reads a picture of a QR code with other code than the app draws it with. */
fun decode(picture: Bitmap): String {
    val pixels = IntArray(picture.width * picture.height)
    picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
    val source = RGBLuminanceSource(picture.width, picture.height, pixels)
    return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
}

/** Android's Keystore doesn't exist in these tests. */
@Implements(KeystoreCredentialStore::class)
class ShadowCredentials {
    @Implementation
    fun get(name: String): String? {
        reads++
        gate?.await()
        return token.takeIf { name == "server $ADDRESS" }
    }

    companion object {
        const val ADDRESS = "https://glances.example.com"
        var token: String? = null
        var reads = 0

        /** Keeps the token back until the test opens it. */
        var gate: CountDownLatch? = null
    }
}

/** Android's unlock, answered by the test. */
@Implements(BiometricPrompt::class)
class ShadowPrompt {
    @Implementation
    fun authenticate(cancel: CancellationSignal, executor: Executor, callback: BiometricPrompt.AuthenticationCallback) {
        asked = callback
    }

    companion object {
        var asked: BiometricPrompt.AuthenticationCallback? = null
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = App::class, sdk = [36], qualifiers = "w360dp-h640dp-xhdpi",
    shadows = [ShadowCredentials::class, ShadowPrompt::class], instrumentedPackages = ["net.ramadas.aiglances.data"],
)
class ServerCodeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication() as App
    private val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val server = Server(ShadowCredentials.ADDRESS, connectedAt = 1, attemptedAt = System.currentTimeMillis(), fetchedAt = 1)
    private val code = hasContentDescription("QR code that connects", substring = true)

    private val sheet: View get() = WindowInspector.getGlobalWindowViews().last()
    private val isSecure get() = (sheet.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Before
    fun setUp() {
        ShadowCredentials.token = "made-up & token"
        ShadowCredentials.reads = 0
        ShadowCredentials.gate = null
        ShadowPrompt.asked = null
    }

    private fun open(state: AppState): ActivityScenario<MainActivity> {
        runBlocking { app.store.updateData { state } }
        return ActivityScenario.launch(MainActivity.serverIntent(app))
    }

    private fun answer(block: BiometricPrompt.AuthenticationCallback.() -> Unit) {
        compose.waitUntil(5_000) { ShadowPrompt.asked != null }
        compose.runOnUiThread { ShadowPrompt.asked!!.block() }
        ShadowPrompt.asked = null
    }

    @Test
    fun `another decoder reads the code back`() {
        listOf(1, 20, 43, 120, 400, 1_000).forEach { length ->
            val link = SetupLink(server.url, "aZ9+& é".repeat(length).take(length), isRelay = length % 2 == 0).toText()
            val code = qrCode(link)
            assertEquals(link, decode(Bitmap.createScaledBitmap(code, code.width * 6, code.height * 6, false)))
        }
    }

    @Test
    fun `the code shows only after the unlock and hides in the background`() {
        keyguard.setIsDeviceSecure(true)
        open(AppState(server = server)).use { scenario ->
            assertEquals(false, isSecure)
            compose.onNodeWithText("Share with another phone").performClick()
            answer { onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Cancelled") }
            compose.waitForIdle()
            compose.onNode(code).assertDoesNotExist()
            compose.onNodeWithText("Cancelled").assertDoesNotExist()
            assertEquals(0, ShadowCredentials.reads)

            compose.onNodeWithText("Share with another phone").performClick()
            answer { onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE, "Try again later") }
            compose.onNodeWithText("Try again later").assertExists()
            assertEquals(0, ShadowCredentials.reads)

            compose.onNodeWithText("Share with another phone").performClick()
            answer { onAuthenticationSucceeded(null) }
            compose.waitUntil(5_000) { compose.onAllNodes(code).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(true, isSecure)
            compose.onNodeWithText("home network", substring = true).assertDoesNotExist()
            val brightness = { scenario.run { var value = 0f; onActivity { value = it.window.attributes.screenBrightness }; value } }
            assertEquals(1f, brightness())

            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText("Share with another phone").assertExists()
            compose.onNode(code).assertDoesNotExist()
            assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, brightness())
        }
    }

    @Test
    fun `without a screen lock the code shows at once`() {
        open(AppState(server = server)).use {
            compose.onNodeWithText("Share with another phone").performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(code).fetchSemanticsNodes().isNotEmpty() }
            assertNull(ShadowPrompt.asked)
        }
    }

    @Test
    fun `a code that is ready after the app was left never shows`() {
        val gate = CountDownLatch(1).also { ShadowCredentials.gate = it }
        open(AppState(server = server)).use { scenario ->
            compose.onNodeWithText("Share with another phone").performClick()
            compose.waitUntil(5_000) { ShadowCredentials.reads == 1 }
            scenario.moveToState(Lifecycle.State.CREATED)
            gate.countDown()
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitUntil(5_000) { !isSecure }
            compose.onNodeWithText("Share with another phone").assertExists()
            compose.onNode(code).assertDoesNotExist()
        }
    }

    /** Some phones ask for the PIN on a screen of their own, which stops the app. */
    @Test
    fun `after the unlock the app has to be back right away`() {
        keyguard.setIsDeviceSecure(true)
        for (isLate in listOf(false, true)) {
            ShadowCredentials.reads = 0
            open(AppState(server = server)).use { scenario ->
                compose.onNodeWithText("Share with another phone").performClick()
                compose.waitUntil(5_000) { ShadowPrompt.asked != null }
                scenario.moveToState(Lifecycle.State.CREATED)
                answer { onAuthenticationSucceeded(null) }
                if (isLate) compose.mainClock.advanceTimeBy(10_000)
                scenario.moveToState(Lifecycle.State.RESUMED)
                if (isLate) {
                    compose.waitForIdle()
                    compose.onNodeWithText("Share with another phone").assertExists()
                    compose.onNode(code).assertDoesNotExist()
                    assertEquals(0, ShadowCredentials.reads)
                } else {
                    compose.waitUntil(2_000) { compose.onAllNodes(code).fetchSemanticsNodes().isNotEmpty() }
                }
            }
        }
    }

    @Test
    fun `a code that can't be made is said`() {
        for (token in listOf(null, "x".repeat(3_000))) {
            ShadowCredentials.token = token
            open(AppState(server = server)).use {
                compose.onNodeWithText("Share with another phone").performClick()
                compose.waitUntil(5_000) { compose.onAllNodes(hasText("can't be made", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            }
        }
    }

    @Test
    fun `there is nothing to share in the demo or without a server`() {
        for (state in listOf(AppState(), AppState().withDemo(1, Random(1)), AppState(server = server).withDemo(1, Random(1)))) {
            open(state).use {
                compose.waitForIdle()
                compose.onNodeWithText("Share with another phone").assertDoesNotExist()
                assertNull(runBlocking { app.usage.setupLink() })
            }
        }
    }
}
