import Foundation
import Testing
@testable import ETLKit

/// 2026-11-30 iOS 보안 점검: 신뢰할 수 없는 eTL 글·받은 파일에서 앱이 꺼지거나 멈추지 않는지, etl_get 경로 규칙.
struct SecurityHardeningTests {

    // MARK: 정규식 일치 범위

    /// 결합 문자(U+0301)·Prepend 문자(U+0600) 바로 옆에서 끝나거나 시작하는 일치는 글자(grapheme) 경계가 아니다.
    /// 예전에는 `Range(_:in:)!`가 nil이라 앱이 꺼졌다(공지 본문의 엔티티·서명 링크 가리기 등 모든 도구 결과가 지나는 길).
    @Test func regexMatchesNextToCombiningAndPrependMarksDoNotCrash() {
        #expect(KRegex("b").find("ab\u{0301}")?.value == "b")
        #expect(KRegex("&amp;").find("\u{0600}&amp;")?.value == "&amp;")
        #expect(KRegex("b").findAll("ab\u{0301}ab\u{0301}").count == 2)
        #expect(KRegex("b").replace("ab\u{0301}c") { _ in "X" } == "aX\u{0301}c")
        #expect(KRegex(",").split("a\u{0600},b") == ["a\u{0600}", "b"])
        var seen: [String] = []
        KRegex("[0-9]").forEachMatch("1\u{20E3} 2\u{FE0F}") { seen.append($0.value) }
        #expect(seen == ["1", "2"])
        #expect(EtlLogic.htmlToText("\u{0600}&amp;x") == "\u{0600}&x")
        #expect(EtlLogic.unsignText("\u{0600}?verifier=SECRET x") == "\u{0600}?verifier=*** x")
    }

    // MARK: 닫히지 않는 태그·긴 공백(제곱 시간)

    @Test func unclosedTagsAndLongSpaceRunsStayFast() {
        let start = Date()
        _ = EtlLogic.htmlToText(String(repeating: "<a", count: 100_000))
        _ = EtlLogic.htmlToText(String(repeating: "<br", count: 100_000))
        _ = EtlLogic.htmlToText(String(repeating: "<script", count: 60_000))
        _ = EtlFiles.xmlText(String(repeating: "<w:tab", count: 60_000))
        _ = HwpText.owpmlText(String(repeating: "<hp:t", count: 60_000))
        #expect(EtlFiles.xmlText(String(repeating: " ", count: 1_000_000) + "x") == "x")
        #expect(Date().timeIntervalSince(start) < 30)
    }

    @Test func tagStrippingKeepsWellFormedResults() {
        #expect(EtlLogic.htmlToText("<p>가<b>나</b></p><style>p{}</style><script>x()</script>다") == "가나\n다")
        #expect(EtlFiles.xmlText("<w:p><w:r><w:t>하나</w:t><w:tab/><w:t>둘</w:t></w:r></w:p>") == "하나\t둘")
        #expect(HwpText.owpmlText("<hp:p><hp:run><hp:t>본문 &amp; 표</hp:t></hp:run></hp:p>") == "본문 & 표")
    }

    // MARK: 받은 문서 상한

    @Test func pptxWithTooManySlidesIsRefused() throws {
        let slide = Data("<p:sld><a:p><a:r><a:t>x</a:t></a:r></a:p></p:sld>".utf8)
        let entries = (1...(EtlFiles.MAX_XML_PARTS + 1)).map { (name: "ppt/slides/slide\($0).xml", data: slide) }
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("ooxml-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let f = dir.appendingPathComponent("deck.pptx")
        try ZipWriter.make(entries, deflate: false).write(to: f)
        #expect(throws: EtlException.self) { try EtlFiles.ooxmlText(f) }
    }

    // MARK: 파일 이름

    @Test func safeNameDropsBidiControlsAndTrailingDots() {
        #expect(EtlLogic.safeName("보고서\u{202E}fdp.html", "x") == "보고서fdp.html")
        #expect(EtlLogic.safeName("a.pdf. . ", "x") == "a.pdf")
        #expect(EtlLogic.safeName("x\u{2028}y\u{0085}z.txt", "f") == "x_y_z.txt")
        #expect(EtlLogic.safeName("\u{200B}", "f") == "f")
        #expect(EtlLogic.safeName("1주차 자료.pdf", "f") == "1주차 자료.pdf")
    }

    // MARK: etl_get

    @Test func getPathDenyListCoversFormatSuffixes() {
        #expect(!EtlLogic.isAllowedGetPath("/api/v1/users/self/tokens.json"))
        #expect(!EtlLogic.isAllowedGetPath("/api/v1/users/self/tokens/1.json"))
        #expect(!EtlLogic.isAllowedGetPath("/api/v1/users/self/%74okens"))
        #expect(!EtlLogic.isAllowedGetPath("/api/v1/login.json"))
        #expect(!EtlLogic.isAllowedGetPath("/api/v1/courses/1/external_tools/sessionless_launch.json?id=85"))
        #expect(EtlLogic.isAllowedGetPath("/api/v1/courses/1/assignments.json"))
        #expect(EtlLogic.isAllowedGetPath("/api/v1/users/self/todo"))
    }

    /// 쪽지 하나를 읽을 때는 어떤 모양으로 써도 `auto_mark_as_read=false` 하나만 붙는다(쪽지를 읽음으로 바꾸지 않는다).
    @Test func conversationReadsNeverMarkAsRead() {
        let f = "auto_mark_as_read=false"
        #expect(Queries.readOnlyPath("/api/v1/conversations/5?auto_mark_as_read=true") == "/api/v1/conversations/5?\(f)")
        #expect(Queries.readOnlyPath("/api/v1/conversations/5?auto_mark_as_read=1&auto_mark_as_read=true") == "/api/v1/conversations/5?\(f)")
        #expect(Queries.readOnlyPath("/api/v1/conversations/5/") == "/api/v1/conversations/5/?\(f)")
        #expect(Queries.readOnlyPath("/api/v1/conversations/5.json?a=1&auto%5Fmark%5Fas%5Fread=true") == "/api/v1/conversations/5.json?a=1&\(f)")
        #expect(Queries.readOnlyPath("/api/v1/conversations/%35") == "/api/v1/conversations/%35?\(f)")
        #expect(Queries.readOnlyPath("/api/v1/conversations?per_page=30") == "/api/v1/conversations?per_page=30")
        #expect(Queries.readOnlyPath("/api/v1/courses/5") == "/api/v1/courses/5")
    }
}
