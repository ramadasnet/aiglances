package net.ramadas.aiglances.widget

import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextPaint
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import net.ramadas.aiglances.R
import net.ramadas.aiglances.data.AvatarStyle
import net.ramadas.aiglances.data.BarColorMode
import net.ramadas.aiglances.data.BorderStyle
import net.ramadas.aiglances.data.ListStyle
import net.ramadas.aiglances.data.LogoColorMode
import net.ramadas.aiglances.data.Meter
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.SquareStyle
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.data.WidgetTheme
import net.ramadas.aiglances.providers.Providers
import net.ramadas.aiglances.ui.Formats
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** What taps do. The preview in the app has none. */
class WidgetActions(val open: PendingIntent, val refresh: PendingIntent, val openProvider: (ProviderId) -> PendingIntent)

/**
 * Draws a widget for one exact size as native views. The app's previews apply the same views, so what the editor shows
 * is what the launcher gets.
 */
class WidgetRenderer(private val context: Context, now: Long = System.currentTimeMillis()) {
    private val formats = Formats(context, now)
    private val paint = TextPaint()
    private val mediumFont = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val ringMasks = RingMasks(context.resources)

    fun render(
        config: WidgetConfig,
        content: List<ProviderContent>,
        size: SizeF,
        refreshing: Boolean = false,
        actions: WidgetActions? = null,
        /** False when the launcher may stretch the result, as in its dialog for a new widget. */
        exactSize: Boolean = true,
    ): RemoteViews {
        val palette = WidgetPalette.of(config)
        val layout = when (config.kind) {
            WidgetKind.SQUARE -> R.layout.widget_square
            WidgetKind.BAR -> R.layout.widget_bar
            WidgetKind.LIST -> if (isStrip(config, size)) R.layout.widget_list_strip else R.layout.widget_list
        }
        val views = RemoteViews(context.packageName, layout)
        views.background(config, palette, size, exactSize)
        val hasButton = config.showRefresh && content.isNotEmpty() && !(config.kind == WidgetKind.SQUARE && isSmall(size))
        views.refreshButton(palette, refreshing, hasButton, hidden = if (layout == R.layout.widget_list) View.INVISIBLE else View.GONE)
        // Without the button to turn, the rings and bars say that the widget is being refreshed.
        val loading = refreshing && !hasButton
        val moves = when (config.kind) {
            WidgetKind.SQUARE -> {
                views.square(config, content.firstOrNull(), palette, size)
                false
            }
            WidgetKind.BAR -> views.bar(config, content.firstOrNull(), palette, size, loading)
            WidgetKind.LIST ->
                if (config.showsRings && content.isNotEmpty()) views.rings(config, content, palette, size, actions, loading)
                else views.list(config, content, palette, size, actions, loading)
        }
        views.show(R.id.refreshing, loading && !moves)
        actions?.let {
            views.setOnClickPendingIntent(android.R.id.background, it.open)
            views.setOnClickPendingIntent(R.id.refresh, it.refresh)
        }
        return views
    }

    private fun RemoteViews.background(config: WidgetConfig, palette: WidgetPalette, size: SizeF, exactSize: Boolean) {
        palette.fill.set(this, R.id.fill, "setColorFilter")
        setInt(R.id.fill, "setImageAlpha", 255 * (100 - config.effectiveTransparency) / 100)
        if (config.theme == WidgetTheme.GLASS) {
            val rim = config.borderStyle == BorderStyle.DEFAULT
            if (exactSize) {
                setImageViewBitmap(R.id.glass, glassOverlay(context.resources, size, rim))
                setInt(R.id.glass, "setColorFilter", Color.WHITE)
            } else {
                setImageViewResource(R.id.glass, if (rim) R.drawable.widget_glass else R.drawable.widget_glass_sheen)
            }
        }
        show(R.id.glass, config.theme == WidgetTheme.GLASS)
        show(R.id.border, config.borderStyle == BorderStyle.BLACK)
    }

    private fun RemoteViews.refreshButton(palette: WidgetPalette, refreshing: Boolean, visible: Boolean, hidden: Int) {
        setViewVisibility(R.id.refresh, if (visible) View.VISIBLE else hidden)
        show(R.id.refresh_icon, !refreshing)
        show(R.id.refresh_spinner, refreshing)
        palette.textSecondary.set(this, R.id.refresh_icon, "setColorFilter")
        for (id in listOf(R.id.refresh_spinner, R.id.refreshing)) palette.textSecondary.setList(this, id, "setIndeterminateTintList")
    }

    private fun isSmall(size: SizeF) = size.height < SMALL_SQUARE || size.width < SMALL_SQUARE

    private fun RemoteViews.square(config: WidgetConfig, item: ProviderContent?, palette: WidgetPalette, size: SizeF) {
        val meter = item?.main
        val status = item?.let(formats::status)
        val small = isSmall(size)
        show(R.id.header, item != null && !small)
        if (item != null) {
            badge(item, palette, config)
            text(R.id.name, Providers[item.provider].name, palette.text)
            // Give the full name priority on narrow widgets.
            val room = size.width - 2 * PADDING - 19
            show(R.id.badge, BADGE + textWidth(Providers[item.provider].name, 14f, bold = true) <= room)
        }

        // Only a percentage can be drawn as a pie; a balance is always a number.
        val percent = meter?.percent
        val pie = percent != null && config.style == SquareStyle.PIE
        show(R.id.pie, pie)
        show(R.id.pie_track, pie)
        show(R.id.value, pie && !small)
        show(R.id.number, !pie)
        if (pie) {
            // What is left after the padding, the header with its margins, and the lines of text below the pie.
            val scale = context.resources.configuration.fontScale
            val used = 2 * PADDING + 8 + if (small) 18 * scale else 24 + (26 + 2 * 17) * scale
            val diameter = min(size.width - 2 * PADDING, size.height - used).coerceIn(24f, 220f)
            for (id in listOf(R.id.pie_track, R.id.pie)) {
                setViewLayoutWidth(id, diameter, TypedValue.COMPLEX_UNIT_DIP)
                setViewLayoutHeight(id, diameter, TypedValue.COMPLEX_UNIT_DIP)
            }
            setImageViewBitmap(R.id.pie, pieMask(context.resources, percent, diameter))
            palette.barColor(percent, item!!.provider, config).set(this, R.id.pie, "setColorFilter")
            palette.track.setList(this, R.id.pie_track, "setImageTintList")
            text(R.id.value, formats.value(meter), palette.text)
        } else {
            val number = meter?.let(formats::value) ?: if (item == null) "+" else "–"
            text(R.id.number, number, if (percent != null) palette.barColor(percent, item!!.provider, config) else palette.text)
        }

        val detail = when {
            item == null -> context.getString(R.string.choose_provider)
            status != null -> if (item.isDemo) context.getString(R.string.demo_and, status) else status
            pie && small -> label(item, meter, size.width - 2 * PADDING - 4, before = "${formats.value(meter)} ")
            else -> listOfNotNull(
                label(item, meter!!, size.width - 2 * PADDING - 4),
                listOfNotNull(formats.reset(meter), formats.resetDay(meter)).takeIf { config.showReset && !small }
                    ?.let { fitting(it, size.width - 2 * PADDING - 4) },
            ).joinToString("\n")
        }
        text(R.id.detail, detail, if (item?.needsAttention == true) palette.high else palette.textSecondary)
        setContentDescription(android.R.id.background, describe(item, detail))
    }

    /** Returns whether anything moves while it is [loading], like [list] and [rings]. */
    private fun RemoteViews.bar(config: WidgetConfig, item: ProviderContent?, palette: WidgetPalette, size: SizeF, loading: Boolean): Boolean {
        removeAllViews(R.id.rows)
        if (item == null) {
            addView(R.id.rows, messageRow(context.getString(R.string.choose_provider), palette))
            return false
        }
        val end = if (config.showRefresh) TOUCH_TARGET else PADDING
        setViewLayoutMargin(R.id.content, RemoteViews.MARGIN_END, if (config.showRefresh) 0f else PADDING, TypedValue.COMPLEX_UNIT_DIP)
        val width = size.width - PADDING - end
        // Room for a header and at least two limits; otherwise only the main one.
        val fits = ((size.height - 2 * BAR_PADDING - HEADER_HEIGHT) / rowHeight(hasBar = true)).toInt()
        val expanded = fits >= 2 && item.meters.size >= 2
        show(R.id.header, expanded)
        val meters = if (expanded) item.meters.take(fits).sortedBy { it.window } else listOfNotNull(item.main)
        if (expanded) {
            badge(item, palette, config)
            val name = Providers[item.provider].name
            val title = if (item.isDemo) context.getString(R.string.name_demo, name) else name
            text(R.id.name, if (textWidth(title, 14f, bold = true) <= width - BADGE) title else name, palette.text)
            meters.forEach { addView(R.id.rows, meterRow(config, item, it, palette, width, Row.LIMIT, loading)) }
        } else {
            val tall = size.height >= TALL_BAR * context.resources.configuration.fontScale
            addView(R.id.rows, meterRow(config, item, item.main, palette, width, if (tall) Row.TALL else Row.PROVIDER, loading))
        }
        setContentDescription(android.R.id.background, describe(item, null))
        return loading && item.canLoad && meters.any { it.percent != null }
    }

    private fun RemoteViews.list(
        config: WidgetConfig,
        content: List<ProviderContent>,
        palette: WidgetPalette,
        size: SizeF,
        actions: WidgetActions?,
        loading: Boolean,
    ): Boolean {
        removeAllViews(R.id.rows)
        val strip = isStrip(config, size)
        // With large text even one default row can be too high for a strip.
        val compact = config.listStyle == ListStyle.COMPACT || strip && rowHeight(hasBar = true) > size.height - 2 * BAR_PADDING
        var height = if (strip) 2 * BAR_PADDING else PADDING + FOOTER_HEIGHT
        val fits = content.takeWhile {
            height += if (compact) maxOf(COMPACT_BADGE_SIZE, 18f * context.resources.configuration.fontScale) + 4
                else rowHeight(hasBar = it.main?.percent != null)
            height <= size.height
        }.size.coerceAtLeast(1)
        val side = strip && hasSide(config, content, hidden = content.size - fits)
        if (strip) side(config, side)
        val width = size.width - PADDING - if (side) TOUCH_TARGET else PADDING
        content.take(fits).forEach {
            val row = if (compact) compactRow(config, it, palette, width, loading)
                else meterRow(config, it, it.main, palette, width, Row.PROVIDER, loading)
            actions?.let { taps -> row.setOnClickPendingIntent(R.id.row, taps.openProvider(it.provider)) }
            addView(R.id.rows, row)
        }
        if (content.isEmpty()) addView(R.id.rows, messageRow(context.getString(R.string.choose_providers), palette))

        footer(content, content.size - fits, palette, size, strip)
        return loading && content.take(fits).any { if (compact) it.movesInCompactRow(width) else it.canLoad && it.main?.percent != null }
    }

    /** A list too low for a row above its footer. It keeps the refresh button beside the row, and leaves out the time. */
    private fun isStrip(config: WidgetConfig, size: SizeF): Boolean =
        size.height < if (config.showsRings) RING_STRIP else LIST_STRIP

    /** Whether a strip needs the column at its end, for the button or for what [footer] says there. */
    private fun hasSide(config: WidgetConfig, content: List<ProviderContent>, hidden: Int) =
        config.showRefresh || hidden > 0 || content.any { it.isDemo }

    /** Without its column, a strip ends with the same padding as it starts with. Without the button, the footer is on its own. */
    private fun RemoteViews.side(config: WidgetConfig, visible: Boolean) {
        show(R.id.side, visible)
        fun margin(id: Int, type: Int, value: Float) = setViewLayoutMargin(id, type, value, TypedValue.COMPLEX_UNIT_DIP)
        margin(R.id.rows, RemoteViews.MARGIN_END, if (visible) 0f else PADDING)
        margin(R.id.footer, RemoteViews.MARGIN_TOP, if (config.showRefresh) BELOW_BUTTON else 0f)
        margin(R.id.footer, RemoteViews.MARGIN_END, if (config.showRefresh) 0f else PADDING)
    }

    private fun RemoteViews.footer(content: List<ProviderContent>, hidden: Int, palette: WidgetPalette, size: SizeF, strip: Boolean, status: String? = null) {
        // The oldest reading, so that the time holds for every row.
        val updated = content.filter { it.status == Status.OK }.minOfOrNull { it.fetchedAt }?.let(formats::updated) ?: status
        val demo = when {
            content.none { it.isDemo } -> null
            content.all { it.isDemo } -> R.string.demo
            else -> R.string.demo_partly
        }?.let(context::getString)
        val more = hidden.takeIf { it > 0 }?.let { context.getString(R.string.more_providers, it) }
        if (strip) {
            // Only one of them fits below the button. A screen reader gets both.
            show(R.id.footer, demo != null || more != null)
            text(R.id.footer, demo ?: context.getString(R.string.more_short, hidden), palette.textSecondary)
            setContentDescription(R.id.footer, listOfNotNull(demo, more).joinToString(", "))
        } else {
            // What isn't there matters more than the time. A time on its own may be cut: that is better than nothing.
            val texts = listOf(listOfNotNull(demo, updated, more), listOfNotNull(demo, more)).filter { it.isNotEmpty() }.map { it.joinToString(" · ") }
            val room = size.width - 2 * PADDING - (TOUCH_TARGET - PADDING)
            text(R.id.footer, fitting(texts, room).orEmpty(), palette.textSecondary)
        }
    }

    private fun RemoteViews.rings(
        config: WidgetConfig,
        content: List<ProviderContent>,
        palette: WidgetPalette,
        size: SizeF,
        actions: WidgetActions?,
        loading: Boolean,
    ): Boolean {
        removeAllViews(R.id.rows)
        val strip = isStrip(config, size)
        val height = size.height - if (strip) 2 * BAR_PADDING else PADDING + FOOTER_HEIGHT
        val label = (RING_LABEL_HEIGHT * context.resources.configuration.fontScale).takeUnless { strip }
        fun width(side: Boolean) = size.width - PADDING - if (side) TOUCH_TARGET else PADDING
        fun grid(side: Boolean) = RingGrid.of(content.size, width(side), height, label)
        // A strip that can't show all needs room to say so.
        val side = strip && (hasSide(config, content, hidden = 0) || grid(side = false).capacity < content.size)
        if (strip) side(config, side)
        val width = width(side)
        val grid = grid(side)
        content.take(grid.capacity).chunked(grid.columns).forEach { items ->
            val row = RemoteViews(context.packageName, R.layout.widget_ring_row)
            // A last row with fewer keeps to the columns above it.
            row.setFloat(R.id.ring_row, "setWeightSum", grid.columns.toFloat())
            for (item in items) {
                val cell = ring(config, item, palette, grid, width / grid.columns, loading && item.canLoad)
                actions?.let { cell.setOnClickPendingIntent(R.id.row, it.openProvider(item.provider)) }
                row.addView(R.id.ring_row, cell)
            }
            addView(R.id.rows, row)
        }
        // No ring has room for words. When none is up to date, the footer says why.
        val status = (content.filter { it.meters.isNotEmpty() }.ifEmpty { content }).minByOrNull { it.fetchedAt }?.let(formats::status)
        footer(content, content.size - grid.capacity, palette, size, strip, status)
        return loading && content.take(grid.capacity).any { it.canLoad }
    }

    private fun ring(
        config: WidgetConfig,
        item: ProviderContent,
        palette: WidgetPalette,
        grid: RingGrid,
        width: Float,
        loading: Boolean,
    ) =
        RemoteViews(context.packageName, R.layout.widget_ring).apply {
            val diameter = grid.diameter
            val rings = item.rings
            val amount = item.main?.takeIf { rings.isEmpty() }
            size(R.id.ring, diameter)

            val mark = when {
                loading -> null
                item.needsAttention -> R.drawable.ic_ring_alert
                item.status == Status.STALE || item.status == Status.OFFLINE -> R.drawable.ic_ring_old
                else -> null
            }
            if (mark != null) {
                show(R.id.ring_mark, true)
                size(R.id.ring_mark, diameter * RING_MARK)
                setImageViewResource(R.id.ring_mark, mark)
                (if (item.needsAttention) palette.high else palette.textSecondary).setList(this, R.id.ring_mark, "setImageTintList")
            }

            // Without a ring to sit on, the mark goes beside the logo.
            if (mark != null && amount != null) {
                val bottom = if (grid.hasLabels) 0.16f else 0.4f
                setViewLayoutMargin(R.id.ring_mark, RemoteViews.MARGIN_BOTTOM, diameter * bottom, TypedValue.COMPLEX_UNIT_DIP)
                setViewLayoutMargin(R.id.ring_mark, RemoteViews.MARGIN_RIGHT, diameter * 0.03f, TypedValue.COMPLEX_UNIT_DIP)
            }

            // An amount has no limit, so it gets no ring: an empty one would say that nothing was used.
            // One that moves says nothing about an amount, though.
            if (amount == null || loading) {
                setImageViewBitmap(R.id.ring_track, ringMasks.tracks(diameter, rings.size.coerceAtLeast(1), mark != null))
                // A tint, because a color filter would show a translucent color over black.
                palette.track.setList(this, R.id.ring_track, "setImageTintList")
            }
            if (loading) {
                addView(R.id.ring, RemoteViews(context.packageName, R.layout.widget_ring_loading))
                loadingColor(config, item, rings.lastOrNull(), palette).setList(this, R.id.ring_outer_loading, "setIndeterminateTintList")
                if (rings.size == 2) {
                    show(R.id.ring_inner_loading, true)
                    loadingColor(config, item, rings.first(), palette).setList(this, R.id.ring_inner_loading, "setIndeterminateTintList")
                }
            } else {
                rings.forEachIndexed { index, meter ->
                    val isInner = rings.size == 2 && index == 0
                    val id = if (isInner) R.id.ring_inner else R.id.ring_outer
                    val percent = meter.percent!!
                    if (percent > 0) {
                        setImageViewBitmap(id, ringMasks.used(diameter, percent, isInner, mark != null))
                        palette.barColor(percent, item.provider, config).setList(this, id, "setImageTintList")
                    }
                }
            }

            ringLogo(config, item, palette, diameter)

            val values = amount?.let { listOf(formats.value(it), formats.shortValue(it)) }
                ?: listOfNotNull(rings.maxByOrNull { it.percent!! }?.let(formats::value))
            show(R.id.ring_label, grid.hasLabels)
            if (grid.hasLabels) {
                text(R.id.ring_label, values.firstOrNull { textWidth(it, 11f, bold = true) <= width - 6 }.orEmpty(), palette.text)
            } else if (amount != null && !loading) {
                val textSize = diameter * RING_VALUE
                val value = values.firstOrNull { textWidth(it, textSize / context.resources.configuration.fontScale, bold = true) <= diameter }
                if (value != null) {
                    show(R.id.ring_value, true)
                    text(R.id.ring_value, value, palette.text)
                    // In dp, because the text has to fit where the ring would be.
                    setTextViewTextSize(R.id.ring_value, TypedValue.COMPLEX_UNIT_DIP, textSize)
                    setViewLayoutMargin(R.id.badge, RemoteViews.MARGIN_BOTTOM, diameter * RING_VALUE, TypedValue.COMPLEX_UNIT_DIP)
                    setViewLayoutMargin(R.id.ring_value, RemoteViews.MARGIN_BOTTOM, diameter * 0.12f, TypedValue.COMPLEX_UNIT_DIP)
                }
            }
            setContentDescription(R.id.row, formats.spokenRings(item))
        }

    /** The logo or the initials in the middle. Without its disc, which would look like one more ring, unless its color needs one. */
    private fun RemoteViews.ringLogo(config: WidgetConfig, item: ProviderContent, palette: WidgetPalette, diameter: Float) {
        badge(item, palette, config)
        val side = diameter * RING_CENTER
        size(R.id.badge, side)
        if (config.avatarStyle == AvatarStyle.INITIALS) {
            setTextViewTextSize(R.id.badge_monogram, TypedValue.COMPLEX_UNIT_DIP, side * 0.5f)
        } else {
            val onDisc = config.logoColorMode == LogoColorMode.COLORED
            val padding = (side * (if (onDisc) 0.16f else 0.09f) * context.resources.displayMetrics.density).roundToInt()
            setViewPadding(R.id.badge_logo, padding, padding, padding, padding)
            if (onDisc) return
        }
        WidgetColor.Fixed(Color.TRANSPARENT).setList(this, R.id.badge, "setBackgroundTintList")
    }

    private fun RemoteViews.size(id: Int, side: Float) {
        setViewLayoutWidth(id, side, TypedValue.COMPLEX_UNIT_DIP)
        setViewLayoutHeight(id, side, TypedValue.COMPLEX_UNIT_DIP)
    }

    private enum class Row {
        /** The provider and its limit on one line over the bar. */
        PROVIDER,

        /** The provider over the bar, the limit below it. */
        TALL,

        /** Only the limit, for a widget that names the provider in its header. */
        LIMIT,
    }

    private fun meterRow(
        config: WidgetConfig,
        item: ProviderContent,
        meter: Meter?,
        palette: WidgetPalette,
        width: Float,
        style: Row,
        loading: Boolean,
    ) = RemoteViews(context.packageName, R.layout.widget_row).apply {
        val label = meter?.let(formats::label)
        val value = meter?.let(formats::value).orEmpty()
        val percent = meter?.percent
        val named = style != Row.LIMIT
        val below = style == Row.TALL && percent != null
        val title = if (named) Providers[item.provider].name else label.orEmpty()
        // What the line has left for the detail, next to the title, the value and the gaps.
        val space = width - textWidth(title, 14f, bold = true) - textWidth(value, 14f, bold = true) - GAPS
        val showBadge = named && space >= BADGE
        show(R.id.badge, showBadge)
        if (space < 0) {
            setViewLayoutWidth(
                R.id.row_name,
                (width - textWidth(value, 14f, bold = true) - GAPS).coerceAtLeast(0f),
                TypedValue.COMPLEX_UNIT_DIP,
            )
        }
        if (showBadge) badge(item, palette, config)
        text(R.id.row_name, title, palette.text)

        // A list says it once, in its footer.
        val demo = if (named && item.isDemo && config.kind == WidgetKind.BAR) context.getString(R.string.demo) else null
        val prefix = listOfNotNull(demo, label.takeIf { named }).joinToString(" · ").ifEmpty { null }
        val resets = if (config.showReset && meter != null) listOf(formats.reset(meter), formats.resetDay(meter)) else listOf()
        val details = formats.status(item)?.let { listOf(listOfNotNull(demo, it).joinToString(" · ")) }
            ?: ((resets + null).map { listOfNotNull(prefix, it).joinToString(" · ") } + listOfNotNull(demo))
        // The longest text that fits, so that nothing ends in dots halfway through a time.
        val room = if (below) width else space - if (showBadge) BADGE else 0f
        val detail = if (room > MIN_DETAIL) fitting(details, room).orEmpty() else ""
        val color = if (item.needsAttention) palette.high else palette.textSecondary
        text(R.id.row_detail, if (below) "" else detail, color)
        text(R.id.row_detail_below, detail, color)
        show(R.id.row_detail_below, below)
        text(R.id.row_value, value, palette.text)
        show(R.id.row_bar_box, percent != null)
        if (percent != null) {
            val color = palette.barColor(percent, item.provider, config)
            if (loading && item.canLoad) loadingBar(color, palette.track, width) else progress(percent, color, palette.track)
        }
        setContentDescription(R.id.row, describe(item, details.first(), meter))
    }

    private fun compactRow(config: WidgetConfig, item: ProviderContent, palette: WidgetPalette, width: Float, loading: Boolean) =
        RemoteViews(context.packageName, R.layout.widget_row_compact).apply {
            badge(item, palette, config)
            val meter = item.main
            val percent = meter?.percent
            val status = formats.status(item)
            val statusOrValue = statusOrValue(item)
            val resetSlot = percent != null && statusOrValue == null && config.showReset
            val detail = if (resetSlot) meter?.let(formats::resetDuration) else statusOrValue
            if (resetSlot) {
                setViewLayoutWidth(R.id.row_detail, COMPACT_RESET_WIDTH, TypedValue.COMPLEX_UNIT_DIP)
                setViewVisibility(R.id.row_detail, if (detail == null) View.INVISIBLE else View.VISIBLE)
            } else {
                show(R.id.row_detail, detail != null)
                val barSpace = if (percent != null) COMPACT_WINDOW_WIDTH + 8f + 44f else 0f
                val room = (width - COMPACT_BADGE_SIZE - 16f - barSpace).coerceAtLeast(0f)
                if (detail != null && textWidth(detail, 12f) > room) {
                    setViewLayoutWidth(R.id.row_detail, room, TypedValue.COMPLEX_UNIT_DIP)
                }
            }
            if (detail != null) {
                text(R.id.row_detail, detail, if (item.needsAttention) palette.high else palette.textSecondary)
            }
            show(R.id.row_window, percent != null)
            if (meter != null && percent != null) text(R.id.row_window, formats.windowShort(meter.window), palette.textSecondary)
            val moves = loading && item.movesInCompactRow(width)
            setViewVisibility(R.id.row_bar_box, if (percent == null && !moves) View.INVISIBLE else View.VISIBLE)
            if (moves) loadingBar(loadingColor(config, item, meter, palette), palette.track, width)
            else if (percent != null) progress(percent, palette.barColor(percent, item.provider, config), palette.track)
            setContentDescription(R.id.row, describe(item, status, meter))
        }

    private fun statusOrValue(item: ProviderContent): String? {
        val value = item.main?.takeIf { it.percent == null }?.let(formats::value)
        return listOfNotNull(value, formats.status(item)).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** An amount has no bar, but leaves room for one that moves, unless its text is long. */
    private fun ProviderContent.movesInCompactRow(width: Float): Boolean {
        val text = statusOrValue(this)?.let { textWidth(it, 12f) } ?: 0f
        return canLoad && (main?.percent != null || width - COMPACT_BADGE_SIZE - 16f - text >= MIN_LOADING)
    }

    /** The name of the limit. In the demo it also says so, if need be without what the limit covers. */
    private fun label(item: ProviderContent, meter: Meter, room: Float, before: String = ""): String {
        val label = formats.label(meter)
        if (!item.isDemo) return before + label
        val texts = listOf(label, formats.window(meter.window)).map { before + context.getString(R.string.demo_and, it) }
        return fitting(texts, room, fallback = before + context.getString(R.string.demo))!!
    }

    /** The first of [texts], from long to short, that fits in [width]. */
    private fun fitting(texts: List<String>, width: Float, fallback: String? = texts.lastOrNull()): String? =
        texts.firstOrNull { textWidth(it, 12f) <= width } ?: fallback

    /** In dp, for text of [sp] in the system font. */
    private fun textWidth(text: String, sp: Float, bold: Boolean = false): Float {
        val metrics = context.resources.displayMetrics
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
        paint.typeface = if (bold) mediumFont else Typeface.DEFAULT
        return paint.measureText(text) / metrics.density
    }

    private fun messageRow(message: String, palette: WidgetPalette) =
        RemoteViews(context.packageName, R.layout.widget_row).apply {
            show(R.id.badge, false)
            show(R.id.row_bar_box, false)
            text(R.id.row_name, message, palette.text)
            text(R.id.row_detail, "", palette.textSecondary)
            text(R.id.row_value, "", palette.text)
        }

    private fun RemoteViews.badge(item: ProviderContent, palette: WidgetPalette, config: WidgetConfig) {
        val info = Providers[item.provider]
        val logo = info.logo.takeIf { config.avatarStyle == AvatarStyle.LOGO }
        show(R.id.badge_logo, logo != null)
        show(R.id.badge_monogram, logo == null)
        if (logo != null) {
            val colors = palette.logoColors(item.provider, config)
            setImageViewResource(R.id.badge_logo, logo)
            colors.tint.set(this, R.id.badge_logo, "setColorFilter")
            colors.background.setList(this, R.id.badge, "setBackgroundTintList")
        } else {
            text(R.id.badge_monogram, info.monogram, palette.onTrack)
            palette.track.setList(this, R.id.badge, "setBackgroundTintList")
        }
    }

    private fun RemoteViews.progress(percent: Double, color: WidgetColor, track: WidgetColor) {
        setProgressBar(R.id.row_bar, SCALE, (percent * SCALE / 100).roundToInt().coerceIn(0, SCALE), false)
        color.setList(this, R.id.row_bar, "setProgressTintList")
        track.setList(this, R.id.row_bar, "setProgressBackgroundTintList")
    }

    /** Pieces that move along an empty bar, which is [width] wide at most. */
    private fun RemoteViews.loadingBar(color: WidgetColor, track: WidgetColor, width: Float) {
        progress(0.0, color, track)
        val bar = RemoteViews(context.packageName, R.layout.widget_bar_loading)
        repeat(ceil(width / LOADING_TILE).toInt().coerceAtLeast(1)) {
            val tile = RemoteViews(context.packageName, R.layout.widget_bar_tile)
            color.setList(tile, R.id.bar_tile, "setIndeterminateTintList")
            bar.addView(R.id.bar_loading, tile)
        }
        addView(R.id.row_bar_box, bar)
    }

    /** The color [meter] has anyway. An amount has none of its own. */
    private fun loadingColor(config: WidgetConfig, item: ProviderContent, meter: Meter?, palette: WidgetPalette): WidgetColor {
        val percent = meter?.percent
        return if (percent == null && config.barColorMode != BarColorMode.PROVIDER) palette.textSecondary
            else palette.barColor(percent ?: 0.0, item.provider, config)
    }

    private fun RemoteViews.text(id: Int, value: String, color: WidgetColor) {
        setTextViewText(id, value)
        color.set(this, id, "setTextColor")
    }

    private fun RemoteViews.show(id: Int, visible: Boolean) =
        setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

    private fun describe(item: ProviderContent?, detail: String?, meter: Meter? = item?.main): String = listOfNotNull(
        item?.let { Providers[it.provider].name },
        // Otherwise the detail says it.
        if (item?.isDemo == true && detail == null) context.getString(R.string.demo) else null,
        meter?.let(formats::label),
        meter?.let(formats::value),
        detail ?: item?.let(formats::status) ?: meter?.let(formats::reset),
    ).distinct().joinToString(", ")

    private val ProviderContent.needsAttention
        get() = status == Status.SIGN_IN || status == Status.FAILED || status == Status.NOT_CONNECTED

    /** Whether a refresh asks for it. */
    private val ProviderContent.canLoad get() = status != Status.NOT_CONNECTED

    /** Texts grow with the system font size; badges, bars and gaps don't. */
    private fun rowHeight(hasBar: Boolean): Float =
        maxOf(BADGE_SIZE, 19f * context.resources.configuration.fontScale) + 10 + if (hasBar) 14 else 0

    private companion object {
        const val SCALE = 1000
        const val PADDING = 14f
        const val BAR_PADDING = 4f
        const val BADGE_SIZE = 24f
        const val COMPACT_BADGE_SIZE = 22f

        /** The same as in the layout. "day" and "59m" fit up to a font size of 150%. */
        const val COMPACT_WINDOW_WIDTH = 27f
        const val COMPACT_RESET_WIDTH = 37f

        const val HEADER_HEIGHT = 24f
        const val FOOTER_HEIGHT = 28f
        const val SMALL_SQUARE = 120f
        const val TALL_BAR = 88f
        const val TOUCH_TARGET = 48f

        /** The same as in the strip's layout. */
        const val BELOW_BUTTON = -13f

        /** Below these heights a list is a strip. */
        const val LIST_STRIP = 90f
        const val RING_STRIP = 100f

        /** With the gap above it, at the normal font size. */
        const val RING_LABEL_HEIGHT = 16f

        /** Shares of a ring's diameter: the room for the logo, and the height of an amount in place of rings. */
        const val RING_CENTER = 0.46f
        const val RING_VALUE = 0.24f

        /** Around the detail, with a little spare because launchers round text widths up. */
        const val GAPS = 20f

        /** Less than this is only a few letters and dots. */
        const val MIN_DETAIL = 36f

        /** The width of a tile in its layout. */
        const val LOADING_TILE = 400f

        /** Too short for anything to move in. */
        const val MIN_LOADING = 48f

        /** A badge and the gap after it. */
        const val BADGE = 32f
    }
}
