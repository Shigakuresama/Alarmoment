import Foundation
import Security

struct PilotSession: Codable {
  let address: String
  let token: String
  let uid: String
}
struct SyncCache: Codable {
  var view: GroupSnapshot
  var seq: Int = 0
  var rules: [FrozenRule] = []
  var leaving: Set<String> = []
  var resolutions: [String: String] = [:]
}

enum GroupVault {
  private static let file = URL.applicationSupportDirectory.appending(path: "bridge-groups.json")
  private static var key: [CFString: Any] {
    [
      kSecClass: kSecClassGenericPassword,
      kSecAttrAccount: "active",
      kSecAttrService: (Bundle.main.bundleIdentifier ?? "app.bridgealarm.preview")
        + ".group-session",
    ]
  }
  static func use(_ session: PilotSession) throws {
    var add = key
    add[kSecAttrAccessible] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
    add[kSecValueData] = try JSONEncoder().encode(session)
    let status = SecItemAdd(add as CFDictionary, nil)
    if status == errSecDuplicateItem {
      let updated = SecItemUpdate(
        key as CFDictionary, [kSecValueData: try JSONEncoder().encode(session)] as CFDictionary)
      guard updated == errSecSuccess else { throw SharingIssue("storage") }
    } else if status != errSecSuccess {
      throw SharingIssue("storage")
    }
  }
  static func save(_ cache: SyncCache) throws {
    var clean = cache
    clean.view = cache.view.sanitized()
    var url = file
    let data = try JSONEncoder().encode(clean)
    try data.write(to: url, options: [.atomic, .completeFileProtection])
    var flags = URLResourceValues()
    flags.isExcludedFromBackup = true
    try url.setResourceValues(flags)
  }
  static func restore() throws -> (PilotSession, SyncCache)? {
    guard FileManager.default.fileExists(atPath: file.path) else { return nil }
    var query = key
    query[kSecReturnData] = true
    var value: CFTypeRef?
    let status = SecItemCopyMatching(query as CFDictionary, &value)
    if status == errSecItemNotFound { return nil }
    guard status == errSecSuccess, let bytes = value as? Data else { throw SharingIssue("storage") }
    let session = try JSONDecoder().decode(PilotSession.self, from: bytes)
    let cache = try JSONDecoder().decode(SyncCache.self, from: Data(contentsOf: file))
    guard cache.view.valid, cache.view.uid == session.uid else { throw SharingIssue("storage") }
    return (session, cache)
  }
  static func erase() throws {
    let status = SecItemDelete(key as CFDictionary)
    guard status == errSecSuccess || status == errSecItemNotFound else {
      throw SharingIssue("storage")
    }
    if FileManager.default.fileExists(atPath: file.path) {
      try FileManager.default.removeItem(at: file)
    }
  }
}

private final class RejectRedirect: NSObject, URLSessionTaskDelegate {
  func urlSession(
    _ session: URLSession, task: URLSessionTask,
    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
    completionHandler: @escaping @Sendable (URLRequest?) -> Void
  ) { completionHandler(nil) }
}

enum GroupHTTP {
  static var initialAddress: String {
    #if DEBUG && targetEnvironment(simulator)
      return "http://127.0.0.1:8787"
    #else
      return ""
    #endif
  }
  static func endpoint(_ raw: String) throws -> URL {
    let text = raw.clean
    guard text.count < 241, !text.contains("\\"), !text.hasSuffix(":"),
      let url = URLComponents(string: text), let host = url.host, !host.isEmpty,
      url.query == nil, url.fragment == nil, url.user == nil, url.password == nil,
      url.path.isEmpty || url.path == "/", (1...65535).contains(url.port ?? 443),
      let base = url.url
    else { throw SharingIssue("endpoint") }
    var trusted = url.scheme == "https"
    #if DEBUG && targetEnvironment(simulator)
      if raw == initialAddress { trusted = true }
    #endif
    guard trusted else { throw SharingIssue("endpoint") }
    return base.appending(path: "v1")
  }
  private static let client: URLSession = {
    let settings = URLSessionConfiguration.ephemeral
    settings.urlCache = nil
    settings.urlCredentialStorage = nil
    settings.httpCookieStorage = nil
    settings.httpShouldSetCookies = false
    settings.timeoutIntervalForRequest = 9
    settings.timeoutIntervalForResource = 16
    settings.waitsForConnectivity = false
    return URLSession(configuration: settings, delegate: RejectRedirect(), delegateQueue: nil)
  }()
  private struct ErrorReply: Decodable { let error: String }
  private struct TokenReply: Decodable { let token: String }
  private struct LogoutReply: Decodable { let signedOut: Bool }
  private static func send(_ address: String, _ body: Data, token: String? = nil) async throws
    -> Data
  {
    var message = URLRequest(url: try endpoint(address))
    message.httpMethod = "POST"
    message.setValue("application/json", forHTTPHeaderField: "Content-Type")
    if let token { message.setValue("Bearer " + token, forHTTPHeaderField: "Authorization") }
    message.httpBody = body
    let (data, response) = try await client.data(for: message)
    guard let response = response as? HTTPURLResponse, data.count <= 4_194_304 else {
      throw SharingIssue("server")
    }
    if response.statusCode != 200 {
      let reply = try? JSONDecoder().decode(ErrorReply.self, from: data)
      throw SharingIssue(reply?.error ?? "server")
    }
    return data
  }
  private static func decode(_ data: Data) throws -> GroupSnapshot {
    let value = try JSONDecoder().decode(GroupSnapshot.self, from: data)
    guard value.valid else { throw SharingIssue("server") }
    return value
  }
  static func enter(_ address: String, _ input: Registration) async throws -> (
    PilotSession, GroupSnapshot
  ) {
    let data = try await send(address, JSONEncoder().encode(input))
    let auth = try JSONDecoder().decode(TokenReply.self, from: data)
    let result = try decode(data)
    guard auth.token.range(of: "^[a-zA-Z0-9_-]{43}$", options: .regularExpression) != nil,
      result.name == input.name.lowercased()
    else { throw SharingIssue("server") }
    return (PilotSession(address: address, token: auth.token, uid: result.uid), result)
  }
  static func request(_ session: PilotSession, _ action: GroupCommand) async throws -> GroupSnapshot
  {
    let data = try await send(session.address, JSONEncoder().encode(action), token: session.token)
    let result = try decode(data)
    guard result.uid == session.uid else { throw SharingIssue("session") }
    return result
  }
  static func exit(_ session: PilotSession, delete: Bool) async throws {
    let body = GroupCommand(action: delete ? "closeAccount" : "logout", confirm: true)
    let data = try await send(session.address, JSONEncoder().encode(body), token: session.token)
    guard try JSONDecoder().decode(LogoutReply.self, from: data).signedOut else {
      throw SharingIssue("server")
    }
  }
}
