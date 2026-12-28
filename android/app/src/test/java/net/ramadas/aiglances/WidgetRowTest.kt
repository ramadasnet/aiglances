package net.ramadas.aiglances

import android.content.res.Configuration
import android.graphics.Rect
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import net.ramadas.aiglances.data.ListStyle
import net.ramadas.aiglances.data.Meter
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.UsageWindow
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.widget.ProviderContent
import net.ramadas.aiglances.widget.Status
import net.ramadas.aiglances.widget.WidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = App::class, sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetRowTest {
    private val app = RuntimeEnvironment.getApplication() as App

    @Test
    fun `all texts of a row stand on one baseline, with and without its logo`() {
        val now = System.currentTimeMillis()
        val meter = Meter(UsageWindow.WEEKLY, 68.0, resetsAt = now + 60 * 3_600_000L)
        val content = listOf(ProviderContent(ProviderId.CLAUDE, Status.OK, listOf(meter), now))
        val list = WidgetConfig(WidgetKind.LIST, listOf(ProviderId.CLAUDE))
        for (scale in listOf(0.85f, 1f, 1.3f, 2f)) {
            val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply { fontScale = scale })
            for (config in listOf(list, list.copy(listStyle = ListStyle.COMPACT), list.copy(kind = WidgetKind.BAR))) {
                for (width in listOf(180f, 330f)) {
                    val size = SizeF(width, if (config.kind == WidgetKind.BAR) 72f else 160f)
                    val widget = WidgetRenderer(context, now).render(config, content, size).apply(context, FrameLayout(context))
                    fun px(dp: Float) = View.MeasureSpec.makeMeasureSpec((dp * 3).toInt(), View.MeasureSpec.EXACTLY)
                    widget.measure(px(size.width), px(size.height))
                    widget.layout(0, 0, widget.measuredWidth, widget.measuredHeight)
                    val row = widget.findViewById<ViewGroup>(R.id.rows).getChildAt(0) as ViewGroup
                    val baselines = listOf(R.id.row_name, R.id.row_detail, R.id.row_value, R.id.row_window)
                        .mapNotNull { row.findViewById<TextView>(it) }
                        .filter { it.visibility == View.VISIBLE && it.text.isNotEmpty() }
                        .associate { text ->
                            val place = Rect().also { row.offsetDescendantRectToMyCoords(text, it) }
                            text.text.toString() to place.top + text.baseline
                        }
                    assertEquals("$baselines in ${config.kind} ${config.listStyle}, $width dp, text at $scale", 1, baselines.values.distinct().size)
                }
            }
        }
    }
}
