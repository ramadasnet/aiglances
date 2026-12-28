import Foundation
import Testing
@testable import AIGlances

private let now = date("2026-12-23T12:00:00Z")
private let fiveHour = Meter(window: .fiveHour, percent: 30, resetsAt: now + 3600)
private let weekly = Meter(window: .weekly, percent: 70, resetsAt: now + 3 * 86_400)
private let monthly = Meter(window: .monthly, percent: 20, resetsAt: now + 9 * 86_400)
private let balance = Meter(window: .balance, amount: Amount(value: 12.4, currency: "USD"))

struct RingTests {
    private let config = WidgetConfig(kind: .list, providers: [.claude], listStyle: .rings)

    @Test func theShortestLimitGoesInsideAndTheLongestOutside() {
        #expect([weekly, fiveHour].rings() == [fiveHour, weekly])
        #expect([monthly, weekly, fiveHour, balance].rings() == [fiveHour, monthly])
        #expect([monthly, balance].rings() == [monthly])
        #expect([balance].rings().isEmpty)
        #expect([Meter]().rings().isEmpty)
    }

    @Test func ofOneRangeThePlansLimitLeadsOrElseTheFullest() {
        let opus = Meter(window: .weekly, percent: 90, scope: "Opus")
        let gemini = Meter(window: .weekly, percent: 20, scope: "Gemini")
        #expect([opus, fiveHour, weekly].rings() == [fiveHour, weekly])
        #expect([gemini, fiveHour, opus].rings() == [fiveHour, opus])
        #expect([gemini, opus].rings() == [opus])
        let tools = Meter(window: .monthly, percent: 95, toolsOnly: true)
        #expect([fiveHour, weekly, tools].rings() == [fiveHour, weekly])
        #expect([tools].rings() == [tools])
    }

    @Test func figuresAreOldOnceEitherRingsLimitHasReset() {
        func status(_ config: WidgetConfig, _ meters: Meter...) -> Status {
            let record = UsageRecord(report: UsageReport(meters: meters), fetchedAt: now, attemptedAt: now)
            let state = AppState(accounts: [.claude: Account(connectedAt: now)], usage: [.claude: record])
            return widgetContent(state, config, lowPower: false, now: now)[0].status
        }
        let past = Meter(window: .fiveHour, percent: 30, resetsAt: now)
        var chosen = config
        chosen.window = .weekly
        #expect(status(config, fiveHour, weekly) == .ok)
        #expect(status(config, past, weekly) == .stale)
        #expect(status(chosen, past, weekly) == .stale)
        #expect(status(config, balance) == .ok)
        #expect(status(config) == .loading)
        chosen.listStyle = .standard
        #expect(status(chosen, past, weekly) == .ok)
    }

    @Test func bothResetsAreDrawnAhead() {
        let record = UsageRecord(report: UsageReport(meters: [weekly, fiveHour]), fetchedAt: now, attemptedAt: now)
        let state = AppState(accounts: [.claude: Account(connectedAt: now)], usage: [.claude: record])
        #expect(widgetChanges(state, config, lowPower: false, now: now).contains(now + 3600))
    }

    @Test func ringsStaySideBySideAndAsLargeAsFits() {
        func grid(_ count: Int, _ width: Double, _ height: Double) -> RingGrid {
            RingGrid.fitting(count, width: width, height: height, labelHeight: 16)
        }
        // The same figures as in Android's test.
        #expect(grid(3, 302, 158) == RingGrid(columns: 3, rows: 1, diameter: 88, hasLabels: true))
        #expect(grid(6, 302, 158) == RingGrid(columns: 3, rows: 2, diameter: 54, hasLabels: true))
        #expect(grid(13, 302, 158) == RingGrid(columns: 5, rows: 3, diameter: 44, hasLabels: false))
        #expect(grid(13, 152, 100).capacity == 6)
        // Before a widget has a size.
        #expect(grid(3, 0, -18).capacity == 1)
    }

    @Test func roundEndsNeitherHideWhatIsLeftNorWhatWasUsed() {
        let dot = 0.1 / Double.pi
        #expect(ringShare(0, thickness: 0.1) == 0)
        #expect(ringShare(0.4, thickness: 0.1) == dot)
        #expect(ringShare(50, thickness: 0.1) == 0.5)
        #expect(ringShare(99.9, thickness: 0.1) == 1 - 0.6 * dot)
        #expect(ringShare(100, thickness: 0.1) == 1)
    }

    @Test func voiceOverHearsBothLimitsAnAmountOrWhatIsWrong() {
        let formats = Formats(now: now, locale: Locale(identifier: "en_US"), timeZone: .gmt)
        func spoken(_ status: Status, _ meters: Meter...) -> String {
            formats.spokenRings(ProviderContent(provider: .claude, status: status, meters: meters, fetchedAt: now))
        }
        #expect(spoken(.ok, weekly, fiveHour) == "Claude, 5-hour, 30%, \(formats.reset(fiveHour)!), Weekly, 70%, \(formats.reset(weekly)!)")
        #expect(spoken(.ok, balance) == "Claude, Balance, $12.40")
        #expect(spoken(.notConnected) == "Claude, Tap to connect")
        #expect(formats.shortValue(balance) == "$12")
        #expect(formats.shortValue(Meter(window: .balance, amount: Amount(value: 124, currency: "USD"))) == "$124")
        #expect(formats.shortValue(Meter(window: .balance, amount: Amount(value: 1240, currency: "USD"))) == "$1.2K")
        #expect(formats.shortValue(Meter(window: .balance, amount: Amount(value: 1240))) == "1.2K cr")
    }
}
