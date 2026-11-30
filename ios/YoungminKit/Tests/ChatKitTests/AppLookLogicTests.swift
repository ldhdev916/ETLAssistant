import Testing
@testable import ChatKit

// Kotlin AppLookLogicTest
@Suite struct AppLookLogicTests {
    @Test func blankTitleFallsBackToDefault() {
        #expect(AppLookLogic.chatTitle(nil) == "영민이")
        #expect(AppLookLogic.chatTitle("") == "영민이")
        #expect(AppLookLogic.chatTitle("   \n\t ") == "영민이")
        #expect(AppLookLogic.chatTitle("\u{7}\u{0}") == "영민이")
    }

    @Test func titleIsTrimmedAndSpacesCollapsed() {
        #expect(AppLookLogic.chatTitle("  민지   비서  ") == "민지 비서")
        #expect(AppLookLogic.chatTitle("민지\n비서") == "민지 비서")
        #expect(AppLookLogic.chatTitle("민\u{7}지") == "민지")
    }

    @Test func titleIsLimitedToTenVisibleCharacters() {
        #expect(AppLookLogic.chatTitle("가나다라마바사아자차카타") == "가나다라마바사아자차")
        #expect(AppLookLogic.chatTitle(String(repeating: "😀", count: 12)) == String(repeating: "😀", count: 10))
        // ZWJ 가족 이모지도 한 글자.
        let family = "👨‍👩‍👧"
        #expect(AppLookLogic.chatTitle(String(repeating: family, count: 11)).count == 10)
        #expect(AppLookLogic.chatTitle("가나다라마바사아자 차카") == "가나다라마바사아자")
    }

    @Test func clampInputKeepsTypingSpacesButLimitsLength() {
        #expect(AppLookLogic.clampInput("민지 ") == "민지 ")
        #expect(AppLookLogic.clampInput(" 민지") == " 민지")
        #expect(AppLookLogic.clampInput("민지\n\n비서") == "민지 비서")
        #expect(AppLookLogic.clampInput("abcdefghijk") == "abcdefghij")
    }

    @Test func iconChoicesMapToAlternateNames() {
        #expect(AppIconChoice.default.alternateName == nil)
        #expect(AppIconChoice.from(alternateName: nil) == .default)
        #expect(AppIconChoice.from(alternateName: "Unknown") == .default)
        for choice in AppIconChoice.allCases {
            #expect(AppIconChoice.from(alternateName: choice.alternateName) == choice)
        }
        #expect(Set(AppIconChoice.allCases.compactMap(\.alternateName)) == ["AppIconSky", "AppIconForest", "AppIconSunset"])
        #expect(AppIconChoice.sky.previewImageName == "IconPreviewSky")
        #expect(AppIconChoice.default.previewImageName == "IconPreviewDefault")
    }
}
