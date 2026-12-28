import CoreImage.CIFilterBuiltins
import LocalAuthentication
import SwiftUI

/// The server's QR code for another phone. It holds the token, so it hides whenever someone else could get a picture of it.
struct ServerCodeView: View {
    @Environment(\.scenePhase) private var phase
    @Environment(\.isSceneCaptured) private var isCaptured
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.dismiss) private var dismiss

    let link: SetupLink

    @State private var code: CGImage?
    @State private var hasFailed = false

    var body: some View {
        // In landscape everything fits next to the code.
        let isLow = height == .compact
        let layout = isLow ? AnyLayout(HStackLayout(alignment: .top, spacing: 24)) : AnyLayout(VStackLayout(spacing: 20))
        ScrollView {
            layout {
                card.frame(maxWidth: isLow ? 240 : 320)
                VStack(alignment: .leading, spacing: 12) {
                    Text(link.url).font(.headline)
                    Text("Install AI Glances on the other phone first. Then scan this code with its camera.")
                    if link.url.hasPrefix("http:") || isLocal(link.url) {
                        Text("This address only works on your home network or VPN, so the other phone must be on it too.")
                    }
                    Text("Whoever scans this code can read your usage from this server. Show it only to people you trust.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                .frame(maxWidth: 480, alignment: .leading)
            }
            .frame(maxWidth: .infinity)
            .padding()
        }
        .navigationTitle("Share with another phone")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            code = qrCode(link.text)
            hasFailed = code == nil
        }
        .onChange(of: phase, initial: true) { if $1 == .background { dismiss() } }
    }

    /// Dark on white in every appearance, because not every camera reads the reverse.
    private var card: some View {
        RoundedRectangle(cornerRadius: 16).fill(.white).aspectRatio(1, contentMode: .fit)
            .overlay {
                if isCaptured {
                    note("Hidden while the screen is recorded or mirrored")
                } else if phase == .active {
                    if let code {
                        // The space around it is part of the code: cameras need it to find the edges.
                        Image(code, scale: 1, label: Text("QR code that connects another phone to \(link.url)"))
                            .interpolation(.none).resizable().padding(28)
                    } else if hasFailed {
                        note("The QR code can't be made. The address or the token is too long.")
                    }
                }
            }
            .accessibilityIgnoresInvertColors()
    }

    private func note(_ text: String) -> some View {
        Text(text).foregroundStyle(.black).multilineTextAlignment(.center).padding()
    }
}

/// `text` as a QR code with one pixel for each module.
func qrCode(_ text: String) -> CGImage? {
    let filter = CIFilter.qrCodeGenerator()
    filter.message = Data(text.utf8)
    filter.correctionLevel = "L"
    return filter.outputImage.flatMap { CIContext().createCGImage($0, from: $0.extent) }
}

enum DeviceOwner {
    /// Asks for Face ID, Touch ID or the passcode. False when the user cancels. A device without a passcode has nothing to ask for.
    static func confirm() async throws -> Bool {
        #if DEBUG
        if DemoMode.isOn { return true }
        #endif
        let context = LAContext()
        var error: NSError?
        if !context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error), error?.code == LAError.passcodeNotSet.rawValue { return true }
        do {
            return try await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Show the QR code that connects another phone to your server.")
        } catch let error as LAError where [.userCancel, .appCancel, .systemCancel].contains(error.code) {
            return false
        }
    }
}
