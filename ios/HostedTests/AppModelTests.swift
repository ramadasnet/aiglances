import CoreImage
import Foundation
import LocalAuthentication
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
}
