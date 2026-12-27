import Foundation

/// The addresses that open a place in the app: the server's QR code and widget links.
enum AppLink: Equatable {
    case server(SetupLink?)
    case provider(ProviderId)

    init?(_ url: URL) {
        guard url.scheme == SetupLink.scheme else { return nil }
        switch url.host() {
        case SetupLink.host: self = .server(SetupLink(url.absoluteString))
        case "provider":
            guard let id = ProviderId(rawValue: url.lastPathComponent) else { return nil }
            self = .provider(id)
        default: return nil
        }
    }

    static func provider(_ id: ProviderId) -> URL? {
        URL(string: "\(SetupLink.scheme)://provider/\(id.rawValue)")
    }

    /// The widget's default destination: its only provider, or what needs fixing. Nil just opens the app.
    static func widget(_ state: AppState, _ content: [ProviderContent]) -> URL? {
        if content.count == 1, let item = content.first { return provider(item.provider) }
        guard let broken = content.first(where: { $0.status == .signIn || $0.status == .notConnected }) else {
            return nil
        }
        let id = broken.provider
        return state.accounts[id]?.fromServer == true ? URL(string: "\(SetupLink.scheme)://\(SetupLink.host)") : provider(id)
    }
}
