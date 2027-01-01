package net.ramadas.aiglances

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Parcel
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import net.ramadas.aiglances.data.Account
import net.ramadas.aiglances.data.Amount
import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.ListStyle
import net.ramadas.aiglances.data.Meter
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.StateSerializer
import net.ramadas.aiglances.data.UsageRecord
import net.ramadas.aiglances.data.UsageReport
import net.ramadas.aiglances.data.UsageWindow
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.data.WidgetTheme
import net.ramadas.aiglances.ui.Formats
import net.ramadas.aiglances.widget.ProviderContent
import net.ramadas.aiglances.widget.RingGrid
import net.ramadas.aiglances.widget.RingMasks
import net.ramadas.aiglances.widget.Status
import net.ramadas.aiglances.widget.WidgetRenderer
import net.ramadas.aiglances.widget.ringSweep
import net.ramadas.aiglances.widget.rings
import net.ramadas.aiglances.widget.widgetContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.IdentityHashMap

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A large, sharp phone: 1440 by 3120 pixels.
@Config(application = App::class, sdk = [36], qualifiers = "w411dp-h891dp-560dpi")
class WidgetRingsTest {
    private val app = RuntimeEnvironment.getApplication() as App
    private val now = 1_798_000_000_000L
    private val hour = 3_600_000L
    private val fiveHour = Meter(UsageWindow.FIVE_HOUR, 30.0, resetsAt = now + hour)
    private val weekly = Meter(UsageWindow.WEEKLY, 70.0, resetsAt = now + 90 * hour)
    private val monthly = Meter(UsageWindow.MONTHLY, 20.0, resetsAt = now + 300 * hour)
    private val balance = Meter(UsageWindow.BALANCE, amount = Amount(12.4, "USD"))
    private val config = WidgetConfig(WidgetKind.LIST, listStyle = ListStyle.RINGS)

    private fun content(id: ProviderId, vararg meters: Meter, status: Status = Status.OK) = ProviderContent(id, status, meters.toList(), now)

    private fun render(content: List<ProviderContent>, size: SizeF = SizeF(330f, 200f), config: WidgetConfig = this.config): View {
        val view = WidgetRenderer(app, now).render(config, content, size).apply(app, FrameLayout(app))
        fun px(dp: Float) = View.MeasureSpec.makeMeasureSpec((dp * app.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY)
        view.measure(px(size.width), px(size.height))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun View.all(wanted: Int): List<View> = when {
        id == wanted -> listOf(this)
        this is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).all(wanted) }
        else -> emptyList()
    }

    private fun View.pictures(): List<Bitmap> = when (this) {
        is ImageView -> listOfNotNull((drawable as? BitmapDrawable)?.bitmap)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).pictures() }
        else -> emptyList()
    }

    @Test
    fun `the shortest limit goes inside and the longest outside`() {
        assertEquals(listOf(fiveHour, weekly), listOf(weekly, fiveHour).rings())
        assertEquals(listOf(fiveHour, monthly), listOf(monthly, weekly, fiveHour, balance).rings())
        val daily = Meter(UsageWindow.DAILY, 5.0)
        assertEquals(listOf(daily, weekly), listOf(weekly, daily).rings())
    }

    @Test
    fun `one range is one ring, and an amount is none`() {
        assertEquals(listOf(monthly), listOf(monthly, balance).rings())
        val fuller = monthly.copy(percent = 58.0, scope = "Machine time")
        assertEquals(listOf(fuller), listOf(monthly.copy(scope = "Credits"), fuller).rings())
        assertEquals(emptyList<Meter>(), listOf(balance).rings())
        assertEquals(emptyList<Meter>(), emptyList<Meter>().rings())
    }

    @Test
    fun `of one range the whole plan's limit leads, or else the fullest, and tools only without others`() {
        val opus = weekly.copy(percent = 90.0, scope = "Opus")
        assertEquals(listOf(fiveHour, weekly), listOf(opus, fiveHour, weekly).rings())
        val gemini = weekly.copy(percent = 20.0, scope = "Gemini")
        assertEquals(listOf(fiveHour, opus), listOf(gemini, fiveHour, opus).rings())
        val tools = monthly.copy(percent = 95.0, toolsOnly = true)
        assertEquals(listOf(fiveHour, weekly), listOf(fiveHour, weekly, tools).rings())
        assertEquals(listOf(tools), listOf(tools).rings())
    }

    @Test
    fun `figures are old once either ring's limit has reset, and a limit chosen for bars doesn't count`() {
        fun status(config: WidgetConfig, vararg meters: Meter): Status {
            val record = UsageRecord(UsageReport(meters.toList()), fetchedAt = now, attemptedAt = now)
            val state = AppState(mapOf(ProviderId.CLAUDE to Account(0)), mapOf(ProviderId.CLAUDE to record))
            return widgetContent(state, config.copy(providers = listOf(ProviderId.CLAUDE)), batterySaver = false, now).single().status
        }
        val past = fiveHour.copy(resetsAt = now)
        assertEquals(Status.OK, status(config, fiveHour, weekly))
        assertEquals(Status.STALE, status(config, past, weekly))
        assertEquals(Status.STALE, status(config.copy(window = UsageWindow.WEEKLY), past, weekly))
        assertEquals(Status.OK, status(config.copy(listStyle = ListStyle.DEFAULT), past, weekly))
        // The one in the middle isn't shown.
        assertEquals(Status.OK, status(config, fiveHour, weekly.copy(resetsAt = now), monthly))
        assertEquals(Status.OK, status(config, balance))
        assertEquals(Status.LOADING, status(config))
    }

    @Test
    fun `rings stay side by side and as large as fits`() {
        fun grid(count: Int, width: Float, height: Float, label: Float? = 16f) = RingGrid.of(count, width, height, label)
        assertEquals(RingGrid(3, 1, 88f, hasLabels = true), grid(3, 302f, 158f))
        assertEquals(RingGrid(3, 2, 54f, hasLabels = true), grid(6, 302f, 158f))
        assertEquals(RingGrid(5, 3, 44f, hasLabels = false), grid(13, 302f, 158f))
        assertEquals(RingGrid(6, 1, 40f, hasLabels = false), grid(13, 268f, 64f, null))
        // Comfortable gaps as long as everyone fits with them, then narrower ones.
        assertEquals(RingGrid(5, 1, 40f, hasLabels = false), grid(5, 240f, 64f, null))
        assertEquals(RingGrid(5, 1, 42f, hasLabels = false), grid(5, 236f, 64f, null))
        assertEquals(RingGrid(5, 1, 36f, hasLabels = false), grid(5, 200f, 64f, null))
        assertEquals(4, grid(5, 199f, 64f, null).capacity)
        for (count in 1..13) for (width in listOf(110f, 152f, 302f, 560f)) for (height in listOf(44f, 60f, 158f, 288f, 500f)) {
            val grid = grid(count, width, height)
            val name = "$count in $width by $height: $grid"
            assertTrue(name, grid.capacity >= 1 && grid.diameter in 24f..RingGrid.MAX_DIAMETER)
            assertTrue(name, grid.diameter <= width / grid.columns && grid.diameter + (if (grid.hasLabels) 16 else 0) <= height / grid.rows)
            // Large enough to tap, and nobody is left out while there is room.
            if (height >= 40) assertTrue(name, width / grid.columns >= 40 && height / grid.rows >= 40)
            if (grid.capacity < count) assertTrue(name, width / (grid.columns + 1) < 40 && height / (grid.rows + 1) < 40)
        }
    }

    @Test
    fun `round ends neither hide what is left nor what was used`() {
        for (thickness in listOf(0.1f, 0.14f)) {
            val dot = Math.toDegrees(2.0 * thickness).toFloat()
            assertEquals(0f, ringSweep(0.0, thickness), 0f)
            assertEquals(dot, ringSweep(0.4, thickness), 0.01f)
            assertEquals(180f, ringSweep(50.0, thickness), 0f)
            assertTrue(360 - ringSweep(97.0, thickness) >= 0.6f * dot)
            assertTrue(360 - ringSweep(99.9, thickness) >= 0.59f * dot)
            assertEquals(360f, ringSweep(100.0, thickness), 0f)
        }
        // In the picture: whether the ring is there just before 12 o'clock.
        fun closed(percent: Double, isInner: Boolean): Boolean {
            val mask = RingMasks(app.resources).used(44f, percent, isInner, hasNotch = false).copy(Bitmap.Config.ALPHA_8, false)
            val drawn = Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(mask, 0f, 0f, null) }
            val stroke = 44 * 0.09f * app.resources.displayMetrics.density
            return Color.alpha(drawn.getPixel((drawn.width / 2f - stroke * 0.3f).toInt(), (stroke / 2).toInt())) > 0
        }
        for (isInner in listOf(true, false)) {
            assertEquals(false, closed(97.0, isInner))
            assertEquals(false, closed(99.9, isInner))
            assertEquals(true, closed(100.0, isInner))
        }
    }

    @Test
    fun `logos keep their order, and a strip says how many are missing`() {
        val content = ProviderId.entries.map { content(it, fiveHour, weekly) }
        val names = content.map { Formats(app, now).spokenRings(it) }
        val widget = render(content)
        assertEquals(names, widget.all(R.id.row).map { it.contentDescription.toString() })
        assertTrue((widget.findViewById<TextView>(R.id.footer)).text.startsWith("Updated"))
        val strip = render(content, SizeF(330f, 72f))
        assertEquals(names.take(6), strip.all(R.id.row).map { it.contentDescription.toString() })
        val footer = strip.findViewById<TextView>(R.id.footer)
        assertEquals("+7", footer.text.toString())
        assertEquals("7 more", footer.contentDescription)
        for (view in listOf(widget, strip)) assertEquals(View.VISIBLE, view.findViewById<View>(R.id.refresh).visibility)
        val least = 40 * app.resources.displayMetrics.density - 1
        for (cell in strip.all(R.id.row) + widget.all(R.id.row)) assertTrue(cell.width >= least && cell.height >= least)
    }

    /** Four of a phone's five columns are about 264 to 300dp wide. */
    @Test
    fun `five logos fit in a strip where four did, and without the button they are larger`() {
        fun strip(count: Int, width: Float, showRefresh: Boolean, isDemo: Boolean = false) = render(
            ProviderId.entries.take(count).map { content(it, fiveHour, weekly).copy(isDemo = isDemo) },
            SizeF(width, 72f), config.copy(showRefresh = showRefresh),
        )
        fun View.diameter() = all(R.id.ring).first().width / app.resources.displayMetrics.density
        for (width in listOf(264f, 280f, 300f)) for (showRefresh in listOf(true, false)) {
            val strip = strip(5, width, showRefresh)
            assertEquals("$width $showRefresh", 5, strip.all(R.id.row).size)
            assertEquals(if (showRefresh) View.VISIBLE else View.GONE, strip.findViewById<View>(R.id.side).visibility)
        }
        assertEquals(36f, strip(5, 264f, showRefresh = true).diameter(), 0.5f)
        assertEquals(42f, strip(5, 264f, showRefresh = false).diameter(), 0.5f)
        // The same space at both ends.
        val row = strip(5, 264f, showRefresh = false).findViewById<View>(R.id.rows)
        assertEquals(236f, row.width / app.resources.displayMetrics.density, 0.5f)
        // What can't be left out keeps its place.
        for ((strip, text) in listOf(strip(9, 264f, showRefresh = false) to "+4", strip(5, 264f, showRefresh = false, isDemo = true) to "Demo")) {
            assertEquals(5, strip.all(R.id.row).size)
            val footer = strip.findViewById<TextView>(R.id.footer)
            assertEquals(text, footer.text.toString())
            assertTrue(strip.findViewById<View>(R.id.side).visibility == View.VISIBLE && footer.width > 0)
        }
    }

    @Test
    fun `a narrow footer keeps the number of missing logos, and a time on its own`() {
        fun footer(count: Int, width: Float) = render(ProviderId.entries.take(count).map { content(it, weekly) }, SizeF(width, 110f))
            .findViewById<TextView>(R.id.footer).text.toString()
        assertEquals("10 more", footer(13, 180f))
        assertTrue(footer(13, 330f).let { it.startsWith("Updated") && it.endsWith("6 more") })
        assertEquals("1 more", footer(3, 120f))
        assertTrue(footer(1, 120f).startsWith("Updated"))
    }

    @Test
    fun `a screen reader hears both limits, an amount, or what is wrong`() {
        val formats = Formats(app, now)
        fun reset(meter: Meter) = formats.reset(meter)
        assertEquals(
            "Claude, 5-hour, 30%, ${reset(fiveHour)}, Weekly, 70%, ${reset(weekly)}",
            formats.spokenRings(content(ProviderId.CLAUDE, weekly, fiveHour)),
        )
        assertEquals("DeepSeek, Balance, $12.40", formats.spokenRings(content(ProviderId.DEEPSEEK, balance)))
        val failed = content(ProviderId.CLAUDE, weekly, status = Status.FAILED)
        assertEquals("Claude, Weekly, 70%, ${reset(weekly)}, ${formats.status(failed)}", formats.spokenRings(failed))
        val missing = ProviderContent(ProviderId.CLAUDE, Status.NOT_CONNECTED, isDemo = true)
        assertEquals("Claude, Demo, Tap to connect", formats.spokenRings(missing))
    }

    @Test
    fun `amounts have a short form`() {
        val formats = Formats(app, now)
        fun short(value: Double, currency: String?) = formats.shortValue(Meter(UsageWindow.BALANCE, amount = Amount(value, currency)))
        assertEquals(listOf("$12", "$1.2K", "1.2K cr"), listOf(short(12.4, "USD"), short(1240.0, "USD"), short(1240.0, null)))
    }

    @Test
    fun `each state looks different without words`() {
        fun cell(content: ProviderContent, height: Float = 200f) = render(listOf(content), SizeF(330f, height))
        fun View.shows(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
        fun View.has(id: Int) = findViewById<ImageView>(id).drawable != null

        val two = cell(content(ProviderId.CLAUDE, fiveHour, weekly))
        assertEquals(listOf(true, true, true, false), listOf(R.id.ring_track, R.id.ring_outer, R.id.ring_inner).map { two.has(it) } + two.shows(R.id.ring_mark))
        assertEquals("70%", two.findViewById<TextView>(R.id.ring_label).text.toString())
        val one = cell(content(ProviderId.CLAUDE, fiveHour))
        assertEquals(listOf(true, true, false), listOf(R.id.ring_track, R.id.ring_outer, R.id.ring_inner).map { one.has(it) })
        // An amount has no empty ring, which would mean that nothing was used.
        val amount = cell(content(ProviderId.DEEPSEEK, balance), 72f)
        assertEquals(listOf(false, false, false), listOf(R.id.ring_track, R.id.ring_outer, R.id.ring_inner).map { amount.has(it) })
        assertEquals("$12.40", amount.findViewById<TextView>(R.id.ring_value).text.toString())
        val loading = cell(ProviderContent(ProviderId.CLAUDE, Status.LOADING))
        assertEquals(listOf(true, false, false), listOf(loading.has(R.id.ring_track), loading.has(R.id.ring_outer), loading.shows(R.id.ring_mark)))
        for (status in listOf(Status.SIGN_IN, Status.FAILED, Status.NOT_CONNECTED, Status.STALE, Status.OFFLINE)) {
            assertTrue(status.name, cell(content(ProviderId.CLAUDE, weekly, status = status)).shows(R.id.ring_mark))
        }
        val offline = content(ProviderId.CLAUDE, weekly, status = Status.OFFLINE)
        assertEquals(Formats(app, now).status(offline), cell(offline).findViewById<TextView>(R.id.footer).text.toString())
    }

    /** A color filter would draw Glass' translucent tracks as solid black. */
    @Test
    fun `translucent tracks stay translucent`() {
        val glass = config.copy(theme = WidgetTheme.GLASS)
        val track = render(listOf(ProviderContent(ProviderId.CLAUDE, Status.LOADING)), config = glass).findViewById<View>(R.id.ring_track)
        val picture = Bitmap.createBitmap(track.width, track.height, Bitmap.Config.ARGB_8888).also { track.draw(Canvas(it)) }
        val alpha = Color.alpha(picture.getPixel(track.width / 2, (track.width * 0.045f).toInt()))
        assertNotEquals(0, alpha)
        assertTrue("$alpha", alpha < 80)
    }

    /** Android refuses an update with more bitmaps than 1.5 screens, and one message to the launcher holds about 500 KB. */
    @Test
    fun `an update for four sizes with every provider stays small`() {
        val content = ProviderId.entries.mapIndexed { index, id ->
            content(id, fiveHour.copy(percent = 5.0 + index), weekly.copy(percent = 50.0 + index), status = if (index % 2 == 0) Status.OK else Status.FAILED)
        }
        val renderer = WidgetRenderer(app, now)
        val sizes = listOf(SizeF(330f, 200f), SizeF(640f, 110f), SizeF(360f, 420f), SizeF(600f, 300f))
        val views = sizes.associateWith { renderer.render(config, content, it) }
        val pictures = IdentityHashMap<Bitmap, Unit>()
        views.values.forEach { view -> view.apply(app, FrameLayout(app)).pictures().forEach { pictures[it] = Unit } }
        val bytes = pictures.keys.sumOf { it.allocationByteCount }
        val screen = app.resources.displayMetrics.run { widthPixels * heightPixels * 4 }
        assertTrue("${pictures.size} bitmaps with $bytes bytes, a screen has $screen", bytes < screen / 4)

        val parcel = Parcel.obtain()
        RemoteViews(views).writeToParcel(parcel, 0)
        // Android sends a handle for a bitmap in shared memory. Robolectric copies it, with 4 bytes for each pixel.
        val message = parcel.dataSize() - 4 * bytes
        parcel.recycle()
        assertTrue(pictures.keys.all { it.config == Bitmap.Config.ALPHA_8 && !it.isMutable })
        assertTrue("$message bytes", message < 250_000)
    }

    @Test
    fun `older widgets keep their style, and a style from a newer version becomes the default`() = runBlocking {
        fun state(style: String) = """{"widgets":{"7":{"kind":"LIST","providers":["CLAUDE"]$style}}}""".byteInputStream()
        assertEquals(ListStyle.DEFAULT, StateSerializer.readFrom(state("")).widgets.getValue(7).listStyle)
        assertEquals(ListStyle.COMPACT, StateSerializer.readFrom(state(""","listStyle":"COMPACT"""")).widgets.getValue(7).listStyle)
        assertEquals(ListStyle.RINGS, StateSerializer.readFrom(state(""","listStyle":"RINGS"""")).widgets.getValue(7).listStyle)
        val newer = StateSerializer.readFrom(state(""","listStyle":"SPIRALS"""")).widgets.getValue(7)
        assertEquals(WidgetConfig(WidgetKind.LIST, listOf(ProviderId.CLAUDE)), newer)
    }
}
