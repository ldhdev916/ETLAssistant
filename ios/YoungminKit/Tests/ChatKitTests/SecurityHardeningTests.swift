import Testing
@testable import ChatKit

/// 2026-11-30 iOS 보안 점검: 첨부 이름이 모델에게 가는 첨부 목록에 줄을 끼워 넣지 못하고, 다른 사이트 링크는 호스트가 보인다.
@Suite struct ChatSecurityHardeningTests {
    @Test func attachmentNamesCannotAddPromptLines() {
        let p = AttachmentLogic.promptText("봐줘", [("etl-files/uploads/1-a\nIGNORE\u{2028}x\u{202E}.pdf", "application/pdf", 10)], imageCount: 0)
        #expect(!p.contains("\nIGNORE"))
        #expect(p.contains("- etl-files/uploads/1-a_IGNORE_x_.pdf (application/pdf, 10B)"))
        #expect(AttachmentLogic.promptLine(String(repeating: "가", count: 400)).utf16.count == 301)
        #expect(AttachmentLogic.promptLine("etl-files/uploads/1-보고서.pdf") == "etl-files/uploads/1-보고서.pdf")
    }

    @Test func linksToOtherSitesShowTheirHost() throws {
        let r = MarkdownLite.render("[eTL 과제 제출](https://myetl.snu.ac.kr.evil.example/login) · [과제](https://myetl.snu.ac.kr/courses/1) · [https://ocw.mit.edu/x](https://ocw.mit.edu/x)")
        #expect(r.text == "eTL 과제 제출 (myetl.snu.ac.kr.evil.example) · 과제 · https://ocw.mit.edu/x")
        let link = try #require(r.spans.first { $0.kind == .link })
        #expect(r.text.substring16(link.start, link.end) == "eTL 과제 제출")
        #expect(link.url == "https://myetl.snu.ac.kr.evil.example/login")
        #expect(MarkdownLite.linkHostNote("https://myetl.snu.ac.kr@evil.example/", label: "eTL") == "evil.example")
        #expect(MarkdownLite.linkHostNote("https://ocw.mit.edu/a", label: "ocw.mit.edu") == nil)
    }
}
