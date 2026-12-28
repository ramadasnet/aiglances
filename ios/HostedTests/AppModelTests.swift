import CoreImage
import Foundation
import LocalAuthentication
import Observation
import Testing
@testable import AIGlances

@MainActor
struct AppModelTests {
    @Test func aRefreshByHandIsNotLostWhileAnAutomaticOneRuns() async throws {
        let url = "http://192.168.1.20:8377"
        let requested = Box<[String]>([])
        let repository = UsageRepository(store: try temporaryStore(), credentials: MemoryCredentials(), http: StubHttp { asked, _, _ in
            requested.change { $0.append(asked) }
            try await Task.sleep(for: .milliseconds(200))
            return HttpResult(200, #"{"version":1,"generatedAt":"2026-12-23T12:00:00Z","providers":[]}"#)
        })
        #expect(try await repository.connectServer(url, token: "token") == nil)
        requested.value = []

        let model = AppModel { repository }
        let automatic = Task { await model.refresh() }
        while requested.value.isEmpty { try await Task.sleep(for: .milliseconds(1)) }
        #expect(model.isRefreshing)
        // Another automatic one has nothing to add.
        await model.refresh()
        #expect(requested.value == ["\(url)/v1/usage"])

        let taps = (0..<3).map { _ in Task { await model.refresh(force: true) } }
        await automatic.value
        for tap in taps { await tap.value }
        #expect(requested.value == ["\(url)/v1/usage", "\(url)/v1/usage?refresh=1"])
        #expect(!model.isRefreshing)
    }

    @Test func theServersCodeIsOnlyMadeAfterTheUnlock() async throws {
        let credentials = MemoryCredentials()
        let repository = UsageRepository(store: try temporaryStore(), credentials: credentials, http: StubHttp { _, _, _ in
            HttpResult(200, #"{"version":1,"generatedAt":"2026-12-23T12:00:00Z","providers":[]}"#)
        })
        #expect(try await repository.connectServer("https://glances.example.com", token: "made-up&token+%2B") == nil)
        let model = AppModel { repository }

        // The token can't be read here, so a problem would show that the app tried.
        credentials.isLocked.value = true
        let cancelled = await model.share { false }
        #expect(cancelled.link == nil && cancelled.problem == nil)
        #expect(await model.share { throw LAError(.biometryLockout) }.problem != nil)
        #expect(await model.share { true }.problem != nil)

        credentials.isLocked.value = false
        let shared = await model.share { true }
        #expect(shared.problem == nil)
        let link = try #require(shared.link)

        // Drawn as large as on a screen, and read by the system's own detector.
        let code = CIImage(cgImage: try #require(qrCode(link.text)))
            .samplingNearest().transformed(by: CGAffineTransform(scaleX: 8, y: 8))
        let canvas = CIImage(color: .white).cropped(to: code.extent.insetBy(dx: -40, dy: -40))
        let detector = CIDetector(ofType: CIDetectorTypeQRCode, context: nil)
        let found = detector?.features(in: code.composited(over: canvas)).compactMap { ($0 as? CIQRCodeFeature)?.messageString }
        #expect(found == [link.text])
        #expect(SetupLink(found?.first ?? "") == link)
    }

    /// Like a tap on a widget while the app isn't running: iOS hands over the link before the app has read its state.
    @Test func aLinkThatStartsTheAppWaitsForTheState() async throws {
        let repository = UsageRepository(store: try temporaryStore(), credentials: MemoryCredentials(), http: StubHttp { _, _, _ in
            throw URLError(.notConnectedToInternet)
        })
        // The app reads its state from here. The provider was just read, so nothing is refreshed.
        let before = try AppGroup.store.read()
        defer { _ = try? AppGroup.store.update { $0 = before } }
        try AppGroup.store.update {
            let account = Account(connectedAt: .now, monthlyAllowance: 1500)
            $0 = AppState(accounts: [.copilot: account], usage: [.copilot: UsageRecord(attemptedAt: .now)])
        }

        let setup = SetupLink(url: "https://glances.example.com", token: "made-up", isRelay: false)
        let links: [(String, AppModel.Sheet)] = [("aiglances://provider/copilot", .provider(.copilot)), (setup.text, .server(setup))]
        for (link, sheet) in links {
            let model = AppModel { repository }
            let allowanceWhenPresented = Box<Int?>(nil)
            withObservationTracking {
                #expect(model.presentedSheet == nil)
            } onChange: {
                allowanceWhenPresented.value = MainActor.assumeIsolated { model.state.accounts[.copilot]?.monthlyAllowance }
            }
            model.open(try #require(URL(string: link)))
            #expect(model.presentedSheet == nil)

            await model.activate()
            #expect(model.presentedSheet == sheet)
            #expect(allowanceWhenPresented.value == 1500)

            // From now on a link switches the sheet at once, and closing it is final.
            model.open(try #require(URL(string: "aiglances://provider/devin")))
            #expect(model.presentedSheet == .provider(.devin))
            model.presentedSheet = nil
            #expect(model.sheet == nil)
        }
    }
}
