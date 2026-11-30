import Foundation

/// 앱 안 Codex 엔진에서 메시지를 꺼내는 주기(앱 대상의 `NativeCodexTransport`가 쓴다, 2026-12-01).
///
/// 엔진은 한 번 켜지면 앱이 끝날 때까지 켜져 있고, 예전에는 답이 없을 때도 20ms마다(초당 50번) 꺼내 봤다.
/// 채팅 화면을 떠나 홈·설정을 보는 동안에도 같았다. 이제 메시지가 오는 동안은 20ms, 비어 있으면 두 배씩 늘려
/// 최대 250ms(초당 4번)까지 쉰다. 보내면 곧 답이 오므로 다시 가장 짧게 한다.
public struct CodexPollBackoff: Sendable, Equatable {
    public static let minNanos: UInt64 = 20_000_000
    public static let maxNanos: UInt64 = 250_000_000

    public private(set) var nanos: UInt64 = CodexPollBackoff.minNanos

    public init() {}

    /// 한 번 꺼낸 뒤의 다음 대기 시간. 받은 것이 있으면 가장 짧게, 없으면 두 배(최대 `maxNanos`).
    public mutating func next(received: Bool) -> UInt64 {
        nanos = received ? Self.minNanos : min(Self.maxNanos, nanos * 2)
        return nanos
    }

    /// 요청을 보냈을 때: 다음 대기부터 가장 짧게.
    public mutating func reset() { nanos = Self.minNanos }
}
