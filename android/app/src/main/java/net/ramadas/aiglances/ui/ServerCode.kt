package net.ramadas.aiglances.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.nayuki.qrcodegen.QrCode
import kotlinx.coroutines.suspendCancellableCoroutine
import net.ramadas.aiglances.R
import net.ramadas.aiglances.data.Server
import net.ramadas.aiglances.data.isLocal
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The phone couldn't ask for its unlock. The message is Android's own. */
class UnlockException(message: String) : Exception(message)

/**
 * Asks for the phone's own unlock: fingerprint, face, or its PIN, pattern or password. Returns false when the user
 * cancels. A phone without a screen lock has nothing to ask for.
 */
suspend fun unlock(context: Context): Boolean {
    if (!context.getSystemService(KeyguardManager::class.java).isDeviceSecure) return true
    return suspendCancellableCoroutine { continuation ->
        val cancel = CancellationSignal()
        continuation.invokeOnCancellation { cancel.cancel() }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                if (continuation.isActive) continuation.resume(true)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                if (!continuation.isActive) return
                when (errorCode) {
                    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> continuation.resume(false)
                    else -> continuation.resumeWithException(UnlockException(errString.toString()))
                }
            }
        }
        BiometricPrompt.Builder(context)
            .setTitle(context.getString(R.string.server_share))
            .setSubtitle(context.getString(R.string.server_share_unlock))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            .build()
            .authenticate(cancel, context.mainExecutor, callback)
    }
}

/** The empty edge that the standard asks for, in modules. */
private const val QUIET_ZONE = 4

/** [text] as a QR code with one pixel for each module, quiet zone included. [ServerCode] enlarges it. */
fun qrCode(text: String): Bitmap {
    val code = QrCode.encodeText(text, QrCode.Ecc.LOW)
    val size = code.size + 2 * QUIET_ZONE
    val pixels = IntArray(size * size) {
        if (code.getModule(it % size - QUIET_ZONE, it / size - QUIET_ZONE)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** Shows [server]'s QR code for another phone, until the app goes to the background. */
@Composable
fun ColumnScope.ServerCode(server: Server, code: Bitmap, onHide: () -> Unit, onDismiss: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onHide() }
    HoldScreen()
    val window = LocalWindowInfo.current.containerDpSize
    val title = stringResource(R.string.server_share)
    val pane = Modifier.semantics { paneTitle = title }
    // The code comes as early as possible, so that it is in view on small phones and with large fonts.
    val heading = @Composable { Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
    if (window.height < 480.dp && window.width > window.height) {
        Row(pane, Arrangement.spacedBy(24.dp)) {
            QrImage(server, code, Modifier.size((window.height - 128.dp).coerceIn(160.dp, 320.dp)))
            Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
                heading()
                ShareNotes(server)
            }
        }
    } else {
        Column(pane, Arrangement.spacedBy(16.dp)) {
            heading()
            QrImage(server, code, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f))
            ShareNotes(server)
        }
    }
    Button(onDismiss, Modifier.align(Alignment.End)) { Text(stringResource(R.string.done)) }
}

@Composable
private fun ShareNotes(server: Server) {
    Text(server.url, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.server_share_steps), style = MaterialTheme.typography.bodyMedium)
    if (isLocal(server.url)) Text(stringResource(R.string.server_share_local), style = MaterialTheme.typography.bodyMedium)
    Text(
        stringResource(R.string.server_share_warning),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Dark on white in every theme, because not every camera reads the reverse. */
@Composable
private fun QrImage(server: Server, code: Bitmap, modifier: Modifier) {
    val image = remember(code) { code.asImageBitmap() }
    val description = stringResource(R.string.server_share_code, server.url)
    Canvas(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).semantics {
            contentDescription = description
            role = Role.Image
        },
    ) {
        // The same number of whole pixels for every module, so that all edges are sharp.
        val side = (size.minDimension.toInt() / image.width).coerceAtLeast(1) * image.width
        val offset = IntOffset((size.width.toInt() - side) / 2, (size.height.toInt() - side) / 2)
        drawImage(image, dstOffset = offset, dstSize = IntSize(side, side), filterQuality = FilterQuality.None)
    }
}

/** Full brightness for the other phone's camera, and no rotation, which would close the sheet while someone scans. */
@Composable
private fun HoldScreen() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val window = activity.window
        val brightness = window.attributes.screenBrightness
        val orientation = activity.requestedOrientation
        fun set(brightness: Float, orientation: Int) {
            window.attributes = window.attributes.apply { screenBrightness = brightness }
            activity.requestedOrientation = orientation
        }
        set(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL, ActivityInfo.SCREEN_ORIENTATION_LOCKED)
        onDispose { set(brightness, orientation) }
    }
}
