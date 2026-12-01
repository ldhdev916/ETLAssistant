import Foundation

/// 앱 안 Codex 엔진에서 메시지를 꺼내는 주기(앱 대상의 `NativeCodexTransport`가 쓴다, 2026-12-01).
///
/// 엔진은 한 번 켜지면 앱이 끝날 때까지 켜져 있고, 예전에는 답이 없을 때도 20ms마다(초당 50번) 꺼내 봤다.
/// 채팅 화면을 떠나 홈·설정을 보는 동안에도 같았다. 이제 메시지가 오는 동안은 20ms, 비어 있으면 두 배씩 늘려
/// 최대 250ms(초당 4번)까지 쉬고, 비어 있는 상태가 약 10초 이어지면 그 뒤로는 1초(초당 1번)씩 쉰다.
/// 받거나 보내면 다시 가장 짧게 한다(10초 넘게 조용하던 뒤의 첫 메시지만 최대 1초 늦을 수 있다).
public struct CodexPollBackoff: Sendable, Equatable {
    public static let minNanos: UInt64 = 20_000_000
    public static let maxNanos: UInt64 = 250_000_000
    /// 받은 것 없이 이만큼 쉬었으면 [slowNanos]로 쉰다.
    public static let slowAfterNanos: UInt64 = 10_000_000_000
    public static let slowNanos: UInt64 = 1_000_000_000

    public private(set) var nanos: UInt64 = CodexPollBackoff.minNanos
    /// 마지막으로 받거나 보낸 뒤 쉰 시간의 합.
    public private(set) var idleNanos: UInt64 = 0

    public init() {}

    /// 한 번 꺼낸 뒤의 다음 대기 시간. 받은 것이 있으면 가장 짧게, 없으면 두 배(최대 `maxNanos`), 10초 넘게 비었으면 `slowNanos`.
    public mutating func next(received: Bool) -> UInt64 {
        if received {
            reset()
        } else {
            nanos = idleNanos >= Self.slowAfterNanos ? Self.slowNanos : min(Self.maxNanos, nanos * 2)
            idleNanos += nanos
        }
        return nanos
    }

    /// 요청을 보냈을 때: 다음 대기부터 가장 짧게.
    public mutating func reset() {
        nanos = Self.minNanos
        idleNanos = 0
    }
}
