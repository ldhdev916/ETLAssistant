import Foundation

/// 앱 꾸미기의 순수 로직(Kotlin `AppLookLogic`·`AppIconChoice`).
/// - 채팅 화면 상단 제목: 사용자가 입력한 글을 다듬는다. 바뀌는 것은 이 제목뿐이고 앱 이름·알림·캘린더·비서 호칭은 "영민이" 그대로다.
/// - 앱 아이콘: 아이콘 ID ↔ 에셋 카탈로그의 대체 아이콘 이름(`ASSETCATALOG_COMPILER_ALTERNATE_APP_ICON_NAMES`).
public enum AppLookLogic {
    public static let defaultTitle = "영민이"
    /// 제목 최대 길이(Swift `Character` = 사용자에게 보이는 한 글자, 이모지 하나도 한 글자).
    public static let maxTitle = 10

    /// 화면에 보일 제목. 앞뒤 공백을 떼고 안쪽 연속 공백·줄바꿈은 한 칸으로, 제어 문자는 뺀다. 비면 "영민이".
    public static func chatTitle(_ raw: String?) -> String {
        let cleaned = clean(raw ?? "", keepEdgeSpaces: false)
        if cleaned.isEmpty { return defaultTitle }
        let cut = String(cleaned.prefix(maxTitle)).trimmingCharacters(in: .whitespaces)
        return cut.isEmpty ? defaultTitle : cut
    }

    /// 입력 중인 글을 저장할 모양. 앞뒤 공백은 남기고(입력 중 띄어쓰기) 제어 문자를 빼고 길이만 자른다.
    public static func clampInput(_ raw: String) -> String {
        String(clean(raw, keepEdgeSpaces: true).prefix(maxTitle))
    }

    private static func clean(_ text: String, keepEdgeSpaces: Bool) -> String {
        var out = ""
        var lastSpace = false
        for ch in text {
            let isSpace = ch.isWhitespace || ch.isNewline
            if !isSpace, ch.unicodeScalars.allSatisfy({ $0.properties.generalCategory == .control }) { continue }
            if isSpace {
                if !lastSpace { out.append(" ") }
                lastSpace = true
            } else {
                out.append(ch)
                lastSpace = false
            }
        }
        return keepEdgeSpaces ? out : out.trimmingCharacters(in: .whitespaces)
    }
}

/// 앱 아이콘 색 변형. `alternateName`이 nil이면 기본 아이콘(AppIcon).
public enum AppIconChoice: String, CaseIterable, Identifiable, Sendable {
    case `default`, sky, forest, sunset

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .default: "기본"
        case .sky: "하늘"
        case .forest: "숲"
        case .sunset: "노을"
        }
    }

    /// `UIApplication.setAlternateIconName`에 넘길 이름(에셋 카탈로그의 앱 아이콘 세트 이름).
    public var alternateName: String? {
        switch self {
        case .default: nil
        case .sky: "AppIconSky"
        case .forest: "AppIconForest"
        case .sunset: "AppIconSunset"
        }
    }

    /// 앱 안 미리보기용 이미지 이름(같은 에셋 카탈로그의 일반 이미지 세트).
    public var previewImageName: String { "IconPreview" + rawValue.prefix(1).uppercased() + rawValue.dropFirst() }

    /// `UIApplication.alternateIconName`(nil = 기본)에서 현재 선택을 고른다. 모르는 이름이면 기본.
    public static func from(alternateName: String?) -> AppIconChoice {
        guard let alternateName else { return .default }
        return allCases.first { $0.alternateName == alternateName } ?? .default
    }
}
