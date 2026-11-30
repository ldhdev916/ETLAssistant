import ChatKit
import SwiftUI
import UIKit

/// 앱 꾸미기 저장소(Kotlin `AppLook`). 채팅 화면 상단 제목(UserDefaults `app.chatTitle`)과 앱 아이콘(대체 아이콘).
/// 제목은 관찰 가능한 값이라 설정에서 바꾸면 채팅 화면이 바로 따라온다. 판정은 `AppLookLogic`·`AppIconChoice`.
@MainActor @Observable
final class AppLookStore {
    static let shared = AppLookStore()
    private static let titleKey = "app.chatTitle"

    /// 설정 입력칸에 보일 저장된 글(비어 있을 수 있음). 바꿀 때는 `setTitle`.
    private(set) var titleInput: String

    /// 입력한 글을 다듬어(제어 문자 제거·길이 제한) 저장한다.
    func setTitle(_ raw: String) {
        let v = AppLookLogic.clampInput(raw)
        titleInput = v
        UserDefaults.standard.set(v, forKey: Self.titleKey)
    }

    /// 채팅 화면 상단에 보일 제목(비면 "영민이").
    var chatTitle: String { AppLookLogic.chatTitle(titleInput) }

    private init() {
        titleInput = UserDefaults.standard.string(forKey: Self.titleKey) ?? ""
    }

    var currentIcon: AppIconChoice { AppIconChoice.from(alternateName: UIApplication.shared.alternateIconName) }
    var supportsIcons: Bool { UIApplication.shared.supportsAlternateIcons }

    /// 시스템이 "아이콘이 변경됨" 안내를 띄운다(앱이 막지 않는다). 실패하면 오류 문구.
    func setIcon(_ choice: AppIconChoice) async -> String? {
        guard supportsIcons else { return "이 기기에서는 아이콘을 바꿀 수 없어요" }
        do {
            try await UIApplication.shared.setAlternateIconName(choice.alternateName)
            return nil
        } catch {
            return "아이콘을 바꾸지 못했어요"
        }
    }
}

/// 설정 → 앱 꾸미기 카드 내용(Kotlin `AppLookSettingsContent`).
struct AppLookSettingsContent: View {
    @State private var look = AppLookStore.shared
    @State private var icon = AppLookStore.shared.currentIcon
    @State private var message: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            YMTextField(title: "채팅 화면 제목", placeholder: AppLookLogic.defaultTitle,
                        text: Binding(get: { look.titleInput }, set: { look.setTitle($0) }))
            SettingsCaption("채팅 화면 맨 위에 크게 보이는 이름이에요. 최대 \(AppLookLogic.maxTitle)자, 비워 두면 \"\(AppLookLogic.defaultTitle)\"로 보여요. 앱 이름과 알림은 그대로예요.")
                .padding(.top, 6)
            if look.supportsIcons {
                Text("앱 아이콘").font(YMFont.body2Medium).foregroundStyle(YMColor.label).padding(.top, 20)
                HStack(spacing: 0) {
                    ForEach(AppIconChoice.allCases) { choice in
                        option(choice)
                        if choice != AppIconChoice.allCases.last { Spacer(minLength: 4) }
                    }
                }
                .padding(.top, 10)
                SettingsCaption(message ?? "홈 화면의 아이콘만 바뀌어요. 바꾸면 시스템 안내가 한 번 떠요.")
                    .padding(.top, 8)
            }
        }
    }

    private func option(_ choice: AppIconChoice) -> some View {
        let selected = choice == icon
        return Button {
            guard !selected else { return }
            Task {
                let error = await look.setIcon(choice)
                icon = look.currentIcon
                message = error
            }
        } label: {
            VStack(spacing: 6) {
                Image(choice.previewImageName)
                    .resizable()
                    .interpolation(.high)
                    .frame(width: 52, height: 52)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(4)
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .strokeBorder(selected ? YMColor.brand : YMColor.line, lineWidth: selected ? 3 : 1)
                    )
                Text(choice.label)
                    .font(selected ? YMFont.caption1Bold : YMFont.caption1Regular)
                    .foregroundStyle(selected ? YMColor.label : YMColor.labelSecondary)
            }
        }
        .buttonStyle(YMPressStyle())
        .accessibilityLabel("아이콘 \(choice.label)")
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
    }
}
