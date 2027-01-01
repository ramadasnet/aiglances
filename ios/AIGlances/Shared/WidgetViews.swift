import AppIntents
import SwiftUI
import WidgetKit

extension RGB {
    var color: Color { Color(.sRGB, red: red, green: green, blue: blue, opacity: alpha) }
}

/// One widget without its background. The app's previews draw the same views as the Home Screen.
struct WidgetContentView: View {
    var config: WidgetConfig
    var content: [ProviderContent]
    var palette: WidgetPalette
    var formats: Formats
    var linksProviders = false

    var body: some View {
        if let first = content.first {
            switch config.kind {
            case .square: SquareView(config: config, item: first, palette: palette, formats: formats)
            case .bar: BarView(config: config, item: first, palette: palette, formats: formats)
            case .list: ListView(config: config, content: content, palette: palette, formats: formats, linksProviders: linksProviders)
            }
        } else {
            VStack(spacing: 6) {
                Image(systemName: "plus.circle").font(.title2).foregroundStyle(palette.accent.color)
                Text("Open AI Glances to connect a provider").font(.footnote).multilineTextAlignment(.center)
                    .foregroundStyle(palette.text.color).minimumScaleFactor(0.7)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .accessibilityElement(children: .combine)
        }
    }
}

/// Material is a flat color. Glass adds soft light from above and a bright rim. In the Clear and Tinted looks iOS replaces
/// this with real Liquid Glass.
struct WidgetBackgroundView: View {
    var config: WidgetConfig
    var palette: WidgetPalette

    var body: some View {
        ZStack {
            palette.fill.color
            if config.theme == .glass {
                LinearGradient(
                    stops: [
                        .init(color: .white.opacity(palette.sheen), location: 0),
                        .init(color: .white.opacity(palette.sheen / 5), location: 0.35), .init(color: .clear, location: 0.7),
                        .init(color: .white.opacity(palette.sheen / 3), location: 1),
                    ],
                    startPoint: .top, endPoint: .bottom
                )
            }
            if config.borderStyle == .black {
                ContainerRelativeShape().strokeBorder(.black, lineWidth: 1.25)
            } else if config.showsGlassRim {
                ContainerRelativeShape().strokeBorder(
                    LinearGradient(
                        stops: [
                            .init(color: .white.opacity(0.8), location: 0), .init(color: .white.opacity(0.2), location: 0.4),
                            .init(color: .white.opacity(0.1), location: 0.65), .init(color: .white.opacity(0.5), location: 1),
                        ],
                        startPoint: .topLeading, endPoint: .bottomTrailing
                    ),
                    lineWidth: 1.25
                )
            }
        }
    }
}

private struct SquareView: View {
    var config: WidgetConfig
    var item: ProviderContent
    var palette: WidgetPalette
    var formats: Formats

    var body: some View {
        // The first one that fits: large text sizes leave out the reset time, then the header.
        ViewThatFits(in: .vertical) {
            layout(header: true, reset: config.showReset)
            layout(header: true, reset: false)
            layout(header: false, reset: false)
        }
    }

    private func layout(header: Bool, reset: Bool) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            if header {
                HStack(spacing: 6) {
                    ProviderName(item: item, palette: palette, avatarStyle: config.avatarStyle)
                    Spacer(minLength: 0)
                    if config.showRefresh { RefreshButton(content: [item], palette: palette) }
                }
            }
            figure(reset: reset)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(formats.spoken(item, item.main))
        }
    }

    // Only a percentage can be drawn as a pie; a balance is always a number.
    @ViewBuilder private func figure(reset: Bool) -> some View {
        if let meter = item.main, let percent = meter.percent, config.style == .pie {
            VStack(spacing: 4) {
                Pie(percent: percent, palette: palette, color: palette.barColor(percent, provider: item.provider))
                    .frame(minHeight: 40, idealHeight: 52, maxHeight: .infinity)
                    .frame(maxWidth: .infinity)
                HStack(spacing: 6) {
                    Text(formats.value(meter)).font(.title3.bold()).foregroundStyle(palette.text.color).invalidatableContent().layoutPriority(1)
                    details(meter, reset: reset)
                    Spacer(minLength: 0)
                }
                .lineLimit(1)
            }
        } else {
            VStack(alignment: .leading, spacing: 0) {
                Spacer(minLength: 0)
                Text(item.main.map(formats.value) ?? "–")
                    .font(.system(.largeTitle, design: .rounded, weight: .semibold))
                    .foregroundStyle((item.main?.percent.map { palette.barColor($0, provider: item.provider) } ?? palette.text).color)
                    .minimumScaleFactor(0.5)
                    .invalidatableContent()
                details(item.main, reset: reset)
            }
            .lineLimit(1)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func details(_ meter: Meter?, reset: Bool) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if let status = formats.status(item) {
                Text(item.isDemo ? "\(Formats.demo) · \(status)" : status)
                    .foregroundStyle((item.needsAttention ? palette.high : palette.textSecondary).color)
                    .lineLimit(2).minimumScaleFactor(0.8)
            } else if let meter {
                label(meter).foregroundStyle(palette.textSecondary.color)
                if reset, let long = formats.reset(meter) {
                    ViewThatFits(in: .horizontal) {
                        Text(long)
                        Text(formats.resetDay(meter) ?? long)
                        // No reset time at all says more than half of one.
                        Color.clear.frame(width: 0, height: 0)
                    }
                    .foregroundStyle(palette.textSecondary.color)
                }
            }
        }
        .font(.caption2)
    }

    @ViewBuilder private func label(_ meter: Meter) -> some View {
        if item.isDemo {
            ViewThatFits(in: .horizontal) { ForEach(formats.labels(item, meter), id: \.self) { Text($0) } }
        } else {
            Text(formats.label(meter)).minimumScaleFactor(0.7)
        }
    }
}

private struct BarView: View {
    var config: WidgetConfig
    var item: ProviderContent
    var palette: WidgetPalette
    var formats: Formats

    var body: some View {
        if config.allLimits && item.meters.count > 1 {
            ViewThatFits(in: .vertical) {
                ForEach(Array((2...min(item.meters.count, 6)).reversed()), id: \.self) { limits($0) }
                single
            }
        } else {
            single
        }
    }

    private func limits(_ count: Int) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    ProviderName(item: item, palette: palette, avatarStyle: config.avatarStyle)
                    Spacer(minLength: 0)
                    StatusLine(item: item, palette: palette, formats: formats)
                }
                if config.showRefresh { RefreshButton(content: [item], palette: palette) }
            }
            ForEach(Array(item.meters.prefix(count).sorted { $0.window < $1.window }.enumerated()), id: \.offset) { _, meter in
                // Spreads the limits over the height that is left.
                Spacer(minLength: 8)
                MeterLine(config: config, item: item, meter: meter, barHeight: count == 2 ? 10 : 6, palette: palette, formats: formats)
            }
        }
    }

    private var single: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                ProviderName(item: item, palette: palette, avatarStyle: config.avatarStyle)
                Spacer(minLength: 0)
                if config.showRefresh { RefreshButton(content: [item], palette: palette) }
            }
            Spacer(minLength: 0)
            Group {
                HStack(alignment: .firstTextBaseline) {
                    Text(item.main.map(formats.value) ?? "–").font(.title.bold()).foregroundStyle(palette.text.color)
                        .minimumScaleFactor(0.6).invalidatableContent()
                    Spacer(minLength: 8)
                    if let status = formats.status(item) {
                        Text(item.isDemo ? "\(Formats.demo) · \(status)" : status)
                            .foregroundStyle((item.needsAttention ? palette.high : palette.textSecondary).color)
                    } else if let main = item.main {
                        let labels = formats.labels(item, main)
                        let reset = config.showReset ? formats.reset(main) : nil
                        // Only the demo has more than one: its mark stays when there is little room.
                        ViewThatFits(in: .horizontal) {
                            ForEach([[labels[0], reset].compactMap { $0 }.joined(separator: " · ")] + labels.dropFirst(), id: \.self) { Text($0) }
                        }
                        .foregroundStyle(palette.textSecondary.color)
                    }
                }
                .font(.footnote)
                .lineLimit(1)
                if let percent = item.main?.percent {
                    UsageBar(percent: percent, palette: palette, height: 12, color: palette.barColor(percent, provider: item.provider))
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(formats.spoken(item, item.main))
        }
    }
}

private struct ListView: View {
    var config: WidgetConfig
    var content: [ProviderContent]
    var palette: WidgetPalette
    var formats: Formats
    var linksProviders: Bool

    /// A line of a ring's label, which grows with the text size.
    @ScaledMetric(relativeTo: .caption2) private var labelHeight = 15.0

    var body: some View {
        if config.showsRings {
            rings
        } else {
            ViewThatFits(in: .vertical) {
                ForEach(Array((1...content.count).reversed()), id: \.self) { rows($0) }
            }
        }
    }

    private var rings: some View {
        GeometryReader { space in
            let footerHeight = 18.0
            let grid = RingGrid.fitting(content.count, width: space.size.width, height: space.size.height - footerHeight, labelHeight: labelHeight)
            VStack(spacing: 0) {
                ForEach(0..<grid.rows, id: \.self) { row in
                    HStack(spacing: 0) {
                        // A last row with fewer keeps to the columns above it.
                        ForEach(0..<grid.columns, id: \.self) { column in
                            let index = row * grid.columns + column
                            Group {
                                if index < content.count { linked(content[index]) { ring(content[index], grid) } } else { Color.clear }
                            }
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                    }
                }
                // No ring has room for words. When none is up to date, the footer says why.
                let dated = content.filter { !$0.meters.isEmpty }
                let oldest = (dated.isEmpty ? content : dated).min { ($0.fetchedAt ?? .distantPast) < ($1.fetchedAt ?? .distantPast) }
                footerLine(hidden: content.count - grid.capacity, status: oldest.flatMap(formats.status), font: .caption2)
                    .frame(height: footerHeight)
            }
        }
    }

    private func ring(_ item: ProviderContent, _ grid: RingGrid) -> some View {
        RingView(config: config, item: item, diameter: grid.diameter, hasLabel: grid.hasLabels, palette: palette, formats: formats)
            // The whole cell can be tapped.
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    @ViewBuilder private func linked(_ item: ProviderContent, @ViewBuilder label: () -> some View) -> some View {
        if linksProviders, let url = AppLink.provider(item.provider) {
            Link(destination: url) { label().contentShape(Rectangle()) }.buttonStyle(.plain)
        } else {
            label()
        }
    }

    private func rows(_ count: Int) -> some View {
        let compact = config.listStyle == .compact
        return VStack(alignment: .leading, spacing: compact ? 0 : 8) {
            VStack(alignment: .leading, spacing: compact ? 4 : 8) {
                ForEach(content.prefix(count), id: \.provider) { item in
                    linked(item) { row(item, compact: compact) }
                }
            }
            Spacer(minLength: 0)
            footerLine(hidden: content.count - count, font: compact ? .system(size: 10) : .caption2)
                .padding(.top, compact ? 4 : 0)
        }
    }

    @ViewBuilder private func row(_ item: ProviderContent, compact: Bool) -> some View {
        if compact {
            CompactMeterLine(config: config, item: item, palette: palette, formats: formats)
        } else {
            MeterLine(config: config, item: item, meter: item.main, named: true, palette: palette, formats: formats)
        }
    }

    private func footerLine(hidden: Int, status: String? = nil, font: Font) -> some View {
        HStack {
            Text(footer(hidden: hidden, status: status)).font(font).lineLimit(1).foregroundStyle(palette.textSecondary.color)
            Spacer(minLength: 0)
            if config.showRefresh { RefreshButton(content: content, palette: palette) }
        }
    }

    private func footer(hidden: Int, status: String?) -> String {
        // The oldest reading, so that the time holds for every row.
        let updated = content.filter { $0.status == .ok }.compactMap(\.fetchedAt).min().map(formats.updated) ?? status
        let demo = !content.contains(where: \.isDemo) ? nil : content.allSatisfy(\.isDemo) ? Formats.demo : "Partly demo"
        return [demo, updated, hidden > 0 ? "\(hidden) more" : nil].compactMap { $0 }.joined(separator: " · ")
    }
}

/// One provider: its logo in an inner ring for its shortest limit and an outer one for its longest.
private struct RingView: View {
    /// Shares of the outer ring's diameter.
    private static let stroke = 0.09
    private static let gap = 0.045
    private static let mark = 0.3

    var config: WidgetConfig
    var item: ProviderContent
    var diameter: Double
    var hasLabel: Bool
    var palette: WidgetPalette
    var formats: Formats

    var body: some View {
        let rings = item.rings
        VStack(spacing: 2) {
            // An amount has no limit, so it gets no ring: an empty one would say that nothing was used.
            if rings.isEmpty, let amount = item.main {
                VStack(spacing: 2) {
                    logo.overlay(alignment: .bottomTrailing) { sign.offset(x: diameter * 0.12, y: diameter * 0.04) }
                    if !hasLabel { value(amount).font(.system(size: diameter * 0.24, weight: .medium)) }
                }
                .frame(width: diameter, height: diameter)
                if hasLabel { value(amount).font(.caption2.weight(.medium)) }
            } else {
                ZStack {
                    ZStack {
                        if rings.count == 2 {
                            ring(rings[1], isInner: false)
                            ring(rings[0], isInner: true)
                        } else {
                            ring(rings.first, isInner: false)
                        }
                        // A gap around the sign. Cut out, because Clear and Tinted widgets have no background color to paint it with.
                        if signName != nil {
                            Circle().frame(width: diameter * (Self.mark + Self.stroke * 0.8), height: diameter * (Self.mark + Self.stroke * 0.8))
                                .position(x: diameter * (1 - Self.mark / 2), y: diameter * (1 - Self.mark / 2))
                                .blendMode(.destinationOut)
                        }
                    }
                    .compositingGroup()
                    logo
                    sign.position(x: diameter * (1 - Self.mark / 2), y: diameter * (1 - Self.mark / 2))
                }
                .frame(width: diameter, height: diameter)
                // The rings run clockwise in every language.
                .environment(\.layoutDirection, .leftToRight)
                if hasLabel {
                    Text(rings.max { ($0.percent ?? 0) < ($1.percent ?? 0) }.map(formats.value) ?? " ")
                        .font(.caption2.weight(.medium)).lineLimit(1).foregroundStyle(palette.text.color).invalidatableContent()
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(formats.spokenRings(item))
    }

    @ViewBuilder private func ring(_ meter: Meter?, isInner: Bool) -> some View {
        let width = diameter * Self.stroke
        let circle = (isInner ? diameter * (1 - 2 * (Self.stroke + Self.gap)) : diameter) - width
        let percent = meter?.percent ?? 0
        let share = ringShare(percent, thickness: width / circle)
        // The round ends are part of the length: without that 97% would look full.
        let end = width / circle / 2 / .pi
        Circle().stroke(palette.track.color, lineWidth: width).frame(width: circle, height: circle)
        if share > 0 {
            Circle()
                .trim(from: share >= 1 ? 0 : end, to: share >= 1 ? 1 : max(share - end, end + 0.0005))
                .stroke(palette.barColor(percent, provider: item.provider).color, style: StrokeStyle(lineWidth: width, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .frame(width: circle, height: circle)
                .widgetAccentable()
        }
    }

    /// Without its disc, which would look like one more ring, unless its color needs one.
    private var logo: some View {
        let onDisc = config.avatarStyle == .logo && config.logoColorMode == .colored
        return ProviderAvatar(
            info: ProviderInfo[item.provider], palette: palette, style: config.avatarStyle, size: diameter * 0.46,
            logoShare: onDisc ? 0.68 : 0.82, hasDisc: onDisc
        )
    }

    private func value(_ meter: Meter) -> some View {
        ViewThatFits(in: .horizontal) {
            Text(formats.value(meter))
            Text(formats.shortValue(meter))
            Text(verbatim: " ")
        }
        .lineLimit(1).foregroundStyle(palette.text.color).invalidatableContent()
    }

    private var signName: String? {
        if item.needsAttention { return "exclamationmark.circle.fill" }
        return item.status == .stale || item.status == .offline ? "clock.fill" : nil
    }

    @ViewBuilder private var sign: some View {
        if let signName {
            Image(systemName: signName).resizable().scaledToFit()
                .foregroundStyle((item.needsAttention ? palette.high : palette.textSecondary).color)
                .frame(width: diameter * Self.mark, height: diameter * Self.mark)
        }
    }
}

private struct CompactMeterLine: View {
    var config: WidgetConfig
    var item: ProviderContent
    var palette: WidgetPalette
    var formats: Formats

    var body: some View {
        HStack(spacing: 8) {
            ProviderAvatar(info: ProviderInfo[item.provider], palette: palette, style: config.avatarStyle)
            if let meter = item.main, let percent = meter.percent {
                UsageBar(percent: percent, palette: palette, height: 6, color: palette.barColor(percent, provider: item.provider))
                    .frame(minWidth: 44)
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(formats.windowShort(meter.window))
                        .font(.system(size: 11, weight: .medium))
                        .lineLimit(1)
                        .foregroundStyle(palette.textSecondary.color)
                        .frame(width: 26, alignment: .trailing)
                    detail
                }
            } else {
                Spacer(minLength: 0)
                detail
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(formats.spoken(item, item.main))
    }

    private var detail: some View {
        Group {
            if let detail = formats.compactValueOrStatus(item) {
                Text(detail).invalidatableContent()
            } else if let meter = item.main, config.showReset {
                Text(formats.resetDuration(meter) ?? "")
                    .minimumScaleFactor(0.8)
                    .frame(width: 38, alignment: .trailing)
            }
        }
        .font(.caption2)
        .foregroundStyle((item.needsAttention ? palette.high : palette.textSecondary).color)
        .lineLimit(1)
    }
}

/// One limit: its name (or the provider's), when it resets, how much is used, and a bar.
private struct MeterLine: View {
    var config: WidgetConfig
    var item: ProviderContent
    var meter: Meter?
    var named = false
    var barHeight: CGFloat = 6
    var palette: WidgetPalette
    var formats: Formats

    var body: some View {
        VStack(spacing: 4) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                if named {
                    ProviderName(item: item, palette: palette, avatarStyle: config.avatarStyle).layoutPriority(1)
                } else {
                    Text(meter.map(formats.label) ?? "").fontWeight(.medium).foregroundStyle(palette.text.color).layoutPriority(1)
                }
                // The longest text that fits, so that nothing ends in dots halfway through a time.
                ViewThatFits(in: .horizontal) {
                    ForEach(details, id: \.self) { Text($0) }
                    Text(verbatim: "")
                }
                .font(.caption2)
                .foregroundStyle((named && item.needsAttention ? palette.high : palette.textSecondary).color)
                Spacer(minLength: 0)
                Text(meter.map(formats.value) ?? "").fontWeight(.semibold).foregroundStyle(palette.text.color).layoutPriority(2)
                    .invalidatableContent()
            }
            .font(.footnote)
            .lineLimit(1)
            if let percent = meter?.percent {
                UsageBar(percent: percent, palette: palette, height: barHeight, color: palette.barColor(percent, provider: item.provider))
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(formats.spoken(item, meter))
    }

    private var details: [String] {
        if named, let status = formats.status(item) { return [status] }
        guard let meter else { return [] }
        let label = named ? formats.label(meter) : nil
        let resets = config.showReset ? [formats.reset(meter), formats.resetDay(meter)] : []
        let texts = (resets + [nil]).map { [label, $0].compactMap { $0 }.joined(separator: " · ") }
        return texts.reduce(into: []) { if !$1.isEmpty && !$0.contains($1) { $0.append($1) } }
    }
}

private struct StatusLine: View {
    var item: ProviderContent
    var palette: WidgetPalette
    var formats: Formats

    var body: some View {
        Text([item.isDemo ? Formats.demo : nil, formats.status(item) ?? item.fetchedAt.map(formats.updated)].compactMap { $0 }.joined(separator: " · "))
            .font(.caption2)
            .lineLimit(1)
            .minimumScaleFactor(0.8)
            .foregroundStyle((item.needsAttention ? palette.high : palette.textSecondary).color)
    }
}

private struct ProviderAvatar: View {
    static let side: CGFloat = 22

    var info: ProviderInfo
    var palette: WidgetPalette
    var style: AvatarStyle
    var size = Self.side
    var logoShare: CGFloat = 15 / 22
    var hasDisc = true

    var body: some View {
        let logo = info.avatarLogo(style)
        let colors = logo == nil ? (tint: palette.onTrack, background: palette.track) : palette.logoColors(info)
        Group {
            if let logo {
                Image(logo).renderingMode(.template).resizable().scaledToFit().frame(width: size * logoShare, height: size * logoShare)
            } else {
                Text(info.monogram).font(.system(size: size * 10 / 22, weight: .bold))
            }
        }
        .foregroundStyle(colors.tint.color)
        .frame(width: size, height: size)
        .background(hasDisc ? colors.background.color : .clear, in: .circle)
        .accessibilityHidden(true)
    }
}

private struct ProviderName: View {
    var item: ProviderContent
    var palette: WidgetPalette
    var avatarStyle: AvatarStyle

    var body: some View {
        let info = ProviderInfo[item.provider]
        // Give the full name priority on narrow widgets.
        ViewThatFits(in: .horizontal) {
            // As an overlay the avatar has no say in the baseline, which the texts beside the name are aligned to.
            name(info)
                .padding(.leading, ProviderAvatar.side + 6)
                .frame(minHeight: ProviderAvatar.side)
                .overlay(alignment: .leading) { ProviderAvatar(info: info, palette: palette, style: avatarStyle) }
            name(info)
            name(info).minimumScaleFactor(0.7)
        }
    }

    private func name(_ info: ProviderInfo) -> some View {
        Text(info.name).font(.footnote.weight(.semibold)).lineLimit(1).foregroundStyle(palette.text.color)
    }
}

private struct RefreshButton: View {
    var content: [ProviderContent]
    var palette: WidgetPalette

    var body: some View {
        Button(intent: RefreshIntent(content.map(\.provider))) {
            Image(systemName: "arrow.clockwise")
                .font(.caption.weight(.semibold))
                .foregroundStyle(palette.textSecondary.color)
                .frame(width: 44, height: 44)
                .contentShape(.rect)
        }
        .buttonStyle(.plain)
        // Large enough to hit, without taking that room from the figures.
        .padding(.vertical, -13)
        .padding(.leading, -13)
        .padding(.trailing, -14)
        .accessibilityLabel("Refresh")
    }
}

struct UsageBar: View {
    var percent: Double
    var palette: WidgetPalette
    var height: CGFloat
    var color: RGB?

    var body: some View {
        Capsule()
            .fill(palette.track.color)
            .overlay(alignment: .leading) {
                GeometryReader { space in
                    Capsule()
                        .fill((color ?? palette.level(percent)).color)
                        // Never narrower than its round ends, unless nothing was used.
                        .frame(width: percent <= 0 ? 0 : max(height, space.size.width * min(percent / 100, 1)))
                }
                .widgetAccentable()
            }
            .frame(height: height)
    }
}

private struct Pie: View {
    var percent: Double
    var palette: WidgetPalette
    var color: RGB

    var body: some View {
        ZStack {
            Circle().fill(palette.track.color)
            Slice(share: min(max(percent / 100, 0), 1)).fill(color.color).widgetAccentable()
        }
        .aspectRatio(1, contentMode: .fit)
    }

    /// A part of a circle, from 12 o'clock.
    private struct Slice: Shape {
        var share: Double

        func path(in rect: CGRect) -> Path {
            if share >= 1 { return Path(ellipseIn: rect) }
            let center = CGPoint(x: rect.midX, y: rect.midY)
            var path = Path()
            path.move(to: center)
            path.addArc(
                center: center, radius: min(rect.width, rect.height) / 2, startAngle: .degrees(-90),
                endAngle: .degrees(-90 + share * 360), clockwise: false
            )
            path.closeSubpath()
            return path
        }
    }
}
