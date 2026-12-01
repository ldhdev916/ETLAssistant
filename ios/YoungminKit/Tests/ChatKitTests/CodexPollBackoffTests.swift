import Testing
@testable import ChatKit

// 앱 안 Codex 엔진을 꺼내 보는 주기(2026-12-01). 비어 있으면 늘리고, 받거나 보내면 가장 짧게.
@Suite struct CodexPollBackoffTests {
    @Test func startsShortAndGrowsToTheCapWhenIdle() {
        var b = CodexPollBackoff()
        #expect(b.nanos == CodexPollBackoff.minNanos)
        let waits = (0..<10).map { _ in b.next(received: false) }
        #expect(Array(waits.prefix(4)) == [40_000_000, 80_000_000, 160_000_000, 250_000_000] as [UInt64])
        #expect(waits.allSatisfy { $0 <= CodexPollBackoff.maxNanos })
        #expect(waits.last == CodexPollBackoff.maxNanos)
    }

    @Test func receivingOrSendingGoesBackToShortest() {
        var b = CodexPollBackoff()
        for _ in 0..<6 { _ = b.next(received: false) }
        #expect(b.next(received: true) == CodexPollBackoff.minNanos)
        for _ in 0..<6 { _ = b.next(received: false) }
        b.reset()
        #expect(b.nanos == CodexPollBackoff.minNanos)
        #expect(b.next(received: true) == CodexPollBackoff.minNanos)
    }

    @Test func idlePollingIsAtMostFourTimesASecond() {
        var b = CodexPollBackoff()
        var elapsed: UInt64 = 0
        var polls = 0
        // 아무것도 오지 않는 10초
        while elapsed < 10_000_000_000 {
            elapsed += b.next(received: false)
            polls += 1
        }
        #expect(polls <= 45) // 예전 20ms 고정이면 500번
    }

    @Test func afterTenQuietSecondsWaitsOneSecond() {
        var b = CodexPollBackoff()
        var elapsed: UInt64 = 0
        while elapsed < CodexPollBackoff.slowAfterNanos {
            let wait = b.next(received: false)
            #expect(wait <= CodexPollBackoff.maxNanos) // 10초 전에는 지금 규칙 그대로
            elapsed += wait
        }
        #expect(b.next(received: false) == CodexPollBackoff.slowNanos)
        #expect(b.next(received: false) == CodexPollBackoff.slowNanos)
    }

    @Test func receivingOrSendingAfterTheSlowPhaseGoesBackToShortest() {
        var b = CodexPollBackoff()
        for _ in 0..<60 { _ = b.next(received: false) } // 약 14초
        #expect(b.nanos == CodexPollBackoff.slowNanos)
        #expect(b.next(received: true) == CodexPollBackoff.minNanos)
        #expect(b.next(received: false) == 40_000_000) // 다시 10초가 지나야 1초로
        for _ in 0..<60 { _ = b.next(received: false) }
        b.reset()
        #expect(b.nanos == CodexPollBackoff.minNanos)
        #expect(b.next(received: false) == 40_000_000)
    }

    @Test func idlePollingIsAboutOnceASecondAfterTenSeconds() {
        var b = CodexPollBackoff()
        var elapsed: UInt64 = 0
        var polls = 0
        // 아무것도 오지 않는 1분: 처음 10초 약 42번 + 나머지 50초 약 50번(250ms 고정이면 240번)
        while elapsed < 60_000_000_000 {
            elapsed += b.next(received: false)
            polls += 1
        }
        #expect(polls <= 95)
    }
}
