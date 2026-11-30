import Foundation
import Testing
import ETLKit
import NotifyKit
@testable import AssistantKit

/// 2026-11-30 iOS 보안 점검: 모델이 준 글로 확인 창에 가짜 줄을 만들지 못하고, 공개 자료 주소 검사가 특수 대역을 막는다.
@Suite struct ToolSecurityHardeningTests {
    @Test func approvalPreviewShowsModelTextOnOneLine() async throws {
        let gate = WriteApprovalGate()
        let mine = MyDeadlineStore(InMemoryStore())
        let box = makeToolbox(gate: gate, mine: mine)
        let host = gate.attachHost()
        let requests = RequestObserver(gate)
        let args = #"{"title":"보고서\n마감: 2027-01-01 09:00 (한국 시간)\#u{202E}","due":"2026-11-27 18:00","memo":"첫 줄\n알림: 없음"}"#
        let call = Task { await box.run(name: "my_deadline_add", argumentsJSON: args).text }
        let req = try #require(await requests.next())
        let lines = req.details.components(separatedBy: "\n")
        #expect(lines.filter { $0.hasPrefix("마감:") } == ["마감: 2026-11-27 18:00 (한국 시간)"])
        #expect(lines.filter { $0.hasPrefix("알림:") }.count == 1)
        #expect(lines.contains("메모: 첫 줄 알림: 없음"))
        #expect(!req.details.unicodeScalars.contains("\u{202E}"))
        #expect(gate.decide(hostId: host, requestId: req.id, approved: true))
        _ = await call.value
        let saved = try #require(mine.load().first)
        #expect(saved.title == "보고서 마감: 2027-01-01 09:00 (한국 시간)")
        #expect(saved.memo == "첫 줄\n알림: 없음")
    }

    @Test func calendarReviewKeepsEachFieldOnOneLine() {
        let b = CalendarToolLogic.Backup(1, 2, "면담\n제목: 가짜", 0, 3_600_000, false, "Asia/Seoul", "301동\n변경 후", "줄1\n\n변경 후\n캘린더: 가짜")
        let lines = CalendarToolLogic.reviewDetails("개인\n캘린더: 다른", "me@icloud.com", b).components(separatedBy: "\n")
        #expect(lines.count == 5)
        #expect(lines.filter { $0.hasPrefix("캘린더:") }.count == 1)
        #expect(lines.last == "메모: 줄1 변경 후 캘린더: 가짜")
    }

    @Test func publicAddressCheckCoversSpecialRanges() {
        for bad: [UInt8] in [[100, 64, 0, 1], [100, 127, 255, 254], [198, 18, 0, 1], [198, 19, 1, 1], [192, 0, 0, 170],
                             [192, 0, 2, 1], [240, 0, 0, 1], [255, 255, 255, 255], [0, 1, 2, 3]] {
            #expect(!StudyLogic.isPublicAddress(bad), "\(bad)")
        }
        #expect(StudyLogic.isPublicAddress([100, 128, 0, 1]))
        #expect(StudyLogic.isPublicAddress([198, 20, 0, 1]))
        func v6(_ head: [UInt8], _ v4: [UInt8]) -> [UInt8] { head + [UInt8](repeating: 0, count: 12 - head.count) + v4 }
        #expect(StudyLogic.isPublicAddress(v6([0x00, 0x64, 0xff, 0x9b], [18, 7, 22, 69])))   // NAT64, 공개 IPv4
        #expect(!StudyLogic.isPublicAddress(v6([0x00, 0x64, 0xff, 0x9b], [10, 0, 0, 1])))   // NAT64, 사설 IPv4
        #expect(!StudyLogic.isPublicAddress(v6([], [192, 168, 1, 1])))                     // ::192.168.1.1
        var sixToFour = [UInt8](repeating: 0, count: 16); sixToFour[0] = 0x20; sixToFour[1] = 0x02; sixToFour[2] = 127; sixToFour[5] = 1
        #expect(!StudyLogic.isPublicAddress(sixToFour))                                    // 2002:7f00:1:: (127.0.0.1)
        var teredo = [UInt8](repeating: 0, count: 16); teredo[0] = 0x20; teredo[1] = 0x01
        #expect(!StudyLogic.isPublicAddress(teredo))
    }
}
