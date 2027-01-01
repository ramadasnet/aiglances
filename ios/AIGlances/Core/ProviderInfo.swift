/// How this app may read a provider's usage without the companion server.
enum Route {
    case official, unofficial, serverOnly

    var text: String {
        switch self {
        case .official: "Official API"
        case .unofficial: "Unofficial, may stop working"
        case .serverOnly: "Needs the companion server"
        }
    }
}

/// What the app shows about a provider. `monogram` is the fallback for `logo`. `adapter` is nil when
/// only the companion server can read it, with the provider's own command line tool.
struct ProviderInfo: Identifiable, Sendable {
    let id: ProviderId
    let name: String
    let monogram: String
    var logo: String?
    let defaultColor: Int
    let route: Route
    let adapter: UsageAdapter?
    /// Where to create a key, or for providers without an adapter, where to see the usage.
    let link: String
    var steps = ""
    /// The only server the key is sent to.
    var host = ""
    var keyLabel = "API key"
    /// Whether the user can type in a monthly allowance the provider doesn't report.
    var asksAllowance = false

    func avatarLogo(_ style: AvatarStyle) -> String? { style == .logo ? logo : nil }

    static subscript(id: ProviderId) -> ProviderInfo { byId[id]! }

    private static let byId = Dictionary(uniqueKeysWithValues: all.map { ($0.id, $0) })

    static let all: [ProviderInfo] = [
        ProviderInfo(
            id: .claude, name: "Claude", monogram: "Cl", logo: "provider_claude", defaultColor: 0xB65434,
            route: .serverOnly, adapter: nil,
            link: "https://claude.ai/settings/usage"
        ),
        ProviderInfo(
            id: .chatgpt, name: "ChatGPT", monogram: "Ch", logo: "provider_chatgpt", defaultColor: 0x00856F,
            route: .serverOnly, adapter: nil,
            link: "https://chatgpt.com/codex/settings/usage"
        ),
        ProviderInfo(
            id: .antigravity, name: "Antigravity", monogram: "An", logo: "provider_antigravity", defaultColor: 0x356BDD,
            route: .serverOnly, adapter: nil,
            link: "https://antigravity.google/docs/plans"
        ),
        ProviderInfo(
            id: .meta, name: "Meta Muse Code", monogram: "Me", logo: "provider_meta", defaultColor: 0x0866FF,
            route: .serverOnly, adapter: nil,
            link: "https://dev.meta.ai/docs/muse-code/subscriptions"
        ),
        ProviderInfo(
            id: .copilot, name: "GitHub Copilot", monogram: "Co", logo: "provider_copilot", defaultColor: 0x7853BA,
            route: .official, adapter: Copilot.fetch,
            link: "https://github.com/settings/personal-access-tokens/new?name=AI+Glances&description=Reads+Copilot+usage+for+widgets&expires_in=366&plan=read",
            steps: "Create a token on GitHub. The link fills in the only permission it needs, “Plan: read”. Then paste it here.",
            host: "api.github.com", keyLabel: "Access token", asksAllowance: true
        ),
        ProviderInfo(
            id: .openCodeGo, name: "OpenCode Go", monogram: "Go", logo: "provider_openCodeGo", defaultColor: 0x544F5D,
            route: .official, adapter: OpenCodeGo.fetch,
            link: "https://opencode.ai/console",
            steps: "In the OpenCode Console, create a personal API key in the workspace that has Go. Then paste it here.",
            host: "opencode.ai"
        ),
        ProviderInfo(
            id: .commandCode, name: "Command Code", monogram: "CC", logo: "provider_commandCode", defaultColor: 0x515BC9,
            route: .unofficial, adapter: CommandCode.fetch,
            link: "https://commandcode.ai/settings/keys",
            steps: "Create an API key in Command Code's settings. Then paste it here.",
            host: "api.commandcode.ai"
        ),
        ProviderInfo(
            id: .deepSeek, name: "DeepSeek", monogram: "De", logo: "provider_deepSeek", defaultColor: 0x4D63E9,
            route: .official, adapter: DeepSeek.fetch,
            link: "https://platform.deepseek.com/api_keys",
            steps: "Create an API key on DeepSeek's platform. Then paste it here.",
            host: "api.deepseek.com"
        ),
        ProviderInfo(
            id: .zai, name: "Z.ai", monogram: "Z", logo: "provider_zai", defaultColor: 0x536E81,
            route: .unofficial, adapter: Zai.fetch,
            link: "https://z.ai/manage-apikey/apikey-list",
            steps: "Create an API key in the Z.ai console, with the account that has the coding plan. Then paste it here.",
            host: "api.z.ai"
        ),
        ProviderInfo(
            id: .devin, name: "Devin", monogram: "Dv", logo: "provider_devin", defaultColor: 0x16807C,
            route: .unofficial, adapter: Devin.fetch,
            link: "https://app.devin.ai/settings/devin-api",
            steps: "In Devin's settings, open Devin API, then PATs, and create a personal access token. It can do everything you can in Devin, so give it an expiration date. Then paste it here.",
            host: "server.codeium.com", keyLabel: "Access token"
        ),
        ProviderInfo(
            id: .capy, name: "Capy", monogram: "Ca", logo: "provider_capy", defaultColor: 0xA7651F,
            route: .official, adapter: Capy.fetch,
            link: "https://capy.ai/settings/api",
            steps: "In Capy's API settings, create a key for a service user with the “read_only” role and access to all projects. A key for one project can't read the balance. Then paste it here.",
            host: "api.capy.ai"
        ),
        ProviderInfo(
            id: .grok, name: "Grok Build", monogram: "GB", logo: "provider_grok", defaultColor: 0x475065,
            route: .serverOnly, adapter: nil,
            link: "https://grok.com/dashboard"
        ),
        ProviderInfo(
            id: .openrouter, name: "OpenRouter", monogram: "OR", logo: "provider_openrouter", defaultColor: 0x6467F2,
            route: .official, adapter: OpenRouter.fetch,
            link: "https://openrouter.ai/settings/keys",
            steps: "Create an API key in the OpenRouter account or workspace whose budgets you want to see. Then paste it here.",
            host: "openrouter.ai"
        ),
    ]
}

extension UsageError {
    /// Why a key on this device doesn't work.
    var keyProblem: String {
        switch self {
        case .signIn: "The key was rejected. Add a new one."
        case .noAccess: "This key can't read usage. The plan may have ended, or the key lacks a permission."
        case .rateLimited: "The provider asked for a pause. AI Glances tries again later."
        case .offline: "There is no internet connection."
        case .unavailable, .onServer, .insecure: "The provider didn't answer. Try again in a moment."
        case .unreadable: "The provider changed its answer, and this version can't read it."
        }
    }

    /// Why the companion server at `url` gave no answer.
    func serverProblem(_ url: String) -> String {
        // iOS doesn't tell a refused permission from a missing connection.
        let permission = isLocal(url) ? " Also allow AI Glances in Settings > Privacy & Security > Local Network." : ""
        return switch self {
        case .signIn: "The server rejected the token. “npm run link” shows the right one, or “npm run relay” for the relay."
        case .offline: "There is no connection." + permission
        case .insecure: "Plain HTTP works only on private networks. Use https://, or the server's address on your home network or VPN."
        case .noAccess, .unreadable: "That isn't an AI Glances server, or its version doesn't match this app."
        case .rateLimited, .unavailable, .onServer:
            "The server didn't answer. Check that it's running. Without the relay, this device must be on its network or VPN." + permission
        }
    }
}

extension UsageRecord {
    /// Why this provider can't be refreshed, or nil. The server's own words come first: it knows what to fix there.
    func problem(server: Server?) -> String? {
        guard let error else { return nil }
        return message ?? server.map { error.serverProblem($0.url) } ?? error.keyProblem
    }
}
