package net.ramadas.aiglances.widget

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.SizeF
import android.util.TypedValue
import androidx.core.graphics.createBitmap
import net.ramadas.aiglances.R
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The light on a pane of glass: a soft sheen from above and a bright rim where light catches the edge. Android widgets
 * can't blur or bend what is behind them, so together with the translucent fill this stands in for real glass.
 *
 * Like [pieMask] it only has an alpha channel, a quarter of the memory of a full bitmap; the view tints it.
 */
fun glassOverlay(resources: Resources, size: SizeF, rim: Boolean): Bitmap {
    fun px(dp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)
    val width = px(size.width).coerceAtLeast(1f)
    val height = px(size.height).coerceAtLeast(1f)
    // An update has a limit for all its bitmaps, and it can hold one for each of four sizes.
    val scale = min(1f, sqrt(MAX_GLASS / (width * height)))
    val bitmap = createBitmap(
        (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ALPHA_8,
    )
    val canvas = Canvas(bitmap).apply { scale(bitmap.width / width, bitmap.height / height) }
    val radius = resources.getDimension(R.dimen.widget_radius)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.shader = LinearGradient(
        0f, 0f, 0f, height,
        intArrayOf(white(0.20f), white(0.04f), white(0f), white(0.07f)),
        floatArrayOf(0f, 0.35f, 0.7f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRoundRect(RectF(0f, 0f, width, height), radius, radius, paint)

    if (!rim) return bitmap

    val stroke = px(1.25f)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = stroke
    paint.shader = LinearGradient(
        0f, 0f, width, height,
        intArrayOf(white(0.90f), white(0.25f), white(0.15f), white(0.60f)),
        floatArrayOf(0f, 0.4f, 0.65f, 1f),
        Shader.TileMode.CLAMP,
    )
    val inset = stroke / 2
    canvas.drawRoundRect(RectF(inset, inset, width - inset, height - inset), radius - inset, radius - inset, paint)
    return bitmap
}

/**
 * A slice of [percent] of a circle, from 12 o'clock. A drawable could do this too, but some launchers draw small curved
 * shapes of their own in its place: Android's GPU cache mixes them up. A bitmap is safe from that.
 */
fun pieMask(resources: Resources, percent: Double, diameter: Float): Bitmap {
    val side = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, diameter, resources.displayMetrics)
        .toInt().coerceIn(1, MAX_PIE)
    val bitmap = createBitmap(side, side, Bitmap.Config.ALPHA_8)
    val circle = RectF(0f, 0f, side.toFloat(), side.toFloat())
    Canvas(bitmap).drawArc(circle, -90f, (percent * 3.6).toFloat().coerceIn(0f, 360f), true, Paint(Paint.ANTI_ALIAS_FLAG))
    return bitmap
}

/**
 * The rings around one logo, like [pieMask]. Every picture is as large as it is shown and not larger, and is kept, so that
 * rings that look the same are sent only once for all sizes of a widget.
 */
class RingMasks(private val resources: Resources) {
    private data class Key(val side: Int, val isInner: Boolean, val percent: Double?, val tracks: Int, val hasNotch: Boolean)

    private val kept = HashMap<Key, Bitmap>()

    /** The empty rings behind the used parts: the outer one, and the inner one when there are two. */
    fun tracks(diameter: Float, count: Int, hasNotch: Boolean): Bitmap =
        mask(Key(side(diameter), isInner = false, percent = null, tracks = count, hasNotch = hasNotch))

    /** The used part of one ring, from 12 o'clock. The inner ring's picture is smaller and belongs in the middle. */
    fun used(diameter: Float, percent: Double, isInner: Boolean, hasNotch: Boolean): Bitmap =
        mask(Key(side(diameter), isInner, percent.coerceIn(0.0, 100.0), tracks = 0, hasNotch = hasNotch))

    private fun side(diameter: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, diameter, resources.displayMetrics).roundToInt().coerceAtLeast(1)

    private fun mask(key: Key): Bitmap = kept.getOrPut(key) {
        val stroke = key.side * RING_STROKE
        val step = (key.side * (RING_STROKE + RING_GAP)).roundToInt()
        val offset = if (key.isInner) step else 0
        val side = key.side - 2 * offset
        val bitmap = createBitmap(side, side, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }
        fun circle(inset: Float) = RectF(inset, inset, side - inset, side - inset)
        if (key.percent == null) {
            repeat(key.tracks) { canvas.drawOval(circle(stroke / 2 + it * step), paint) }
        } else {
            val sweep = ringSweep(key.percent, stroke / (side - stroke))
            if (sweep >= 360f) canvas.drawOval(circle(stroke / 2), paint)
            else if (sweep > 0f) {
                // The round ends are part of the length: without that 97% would look full.
                val end = Math.toDegrees((stroke / (side - stroke)).toDouble()).toFloat()
                canvas.drawArc(circle(stroke / 2), -90f + end, (sweep - 2 * end).coerceAtLeast(0.1f), false, paint)
            }
        }
        if (key.hasNotch) {
            val mark = key.side * RING_MARK
            val center = key.side - mark / 2 - offset
            canvas.drawCircle(center, center, mark / 2 + stroke * 0.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR })
        }
        // In shared memory only a handle crosses to the launcher. Dozens of small pictures sent as they are could
        // be more than one message can hold.
        bitmap.asShared().apply { density = resources.displayMetrics.densityDpi }
    }
}

/** Shares of the outer ring's diameter. */
const val RING_STROKE = 0.09f
const val RING_GAP = 0.045f
const val RING_MARK = 0.3f

/**
 * How many degrees [percent] takes, with its round ends. [thickness] is the line's width as a share of its circle's
 * diameter. Something used is at least a dot, and something left at least a gap.
 */
fun ringSweep(percent: Double, thickness: Float): Float {
    if (percent <= 0) return 0f
    if (percent >= 100) return 360f
    val dot = Math.toDegrees(2.0 * thickness)
    return (percent * 3.6).coerceIn(dot, 360 - 0.6 * dot).toFloat()
}

/** In pixels, about a large widget on a phone. Larger ones are scaled up, which only softens the rim. */
private const val MAX_GLASS = 1_000_000f

/** In pixels. Larger pies are scaled up, which doesn't show at that size. */
private const val MAX_PIE = 512

private fun white(alpha: Float): Int = ((alpha * 255).toInt() shl 24) or 0xFFFFFF
