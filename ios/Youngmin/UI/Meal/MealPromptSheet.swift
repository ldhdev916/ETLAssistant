import ETLKit
import NotifyKit
import SwiftUI

/// 이미 안내를 마친 사용자에게 채팅을 열 때 한 번 묻는 창: 자주 가는 식당을 고르면 학식 알림을 켠다.
/// 버튼: "알림 받기"(고른 식당 저장) · "나중에"(3일 뒤 다시) · "안 받을래요"(다시 묻지 않음, 설정에서 켤 수 있음).
/// 아래로 끌어 닫으면 "나중에"와 같다. 다른 자동 창(알림 권한·받은 파일 정리·등록할 공지)과 같은 실행에는 뜨지 않는다(ChatView).
struct MealPromptSheet: View {
    let onDone: () -> Void
    @State private var selected: [String] = []

    /// 이번 실행에 띄울 차례인가.
    static var pending: Bool { MealSync.settings.shouldPrompt(nowMs: Date().epochMilli) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("학식 메뉴도 알려 드릴까요?")
                    .font(YMFont.headline2Bold)
                    .foregroundStyle(YMColor.label)
                    .fixedSize(horizontal: false, vertical: true)
                Text("자주 가는 식당을 고르면 점심(11:30)·저녁(17:30)에 그 식당 메뉴를 알려줘요. 시각은 설정에서 바꿀 수 있어요.")
                    .font(YMFont.body2Regular)
                    .foregroundStyle(YMColor.labelSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 8)
                MealPicker(selected: $selected)
                    .padding(.top, 16)
                YMPrimaryButton(selected.isEmpty ? "식당을 골라 주세요" : "알림 받기 (\(selected.count)곳)") {
                    guard !selected.isEmpty else { return }
                    MealSync.settings.choose(selected)
                    MealSync.settingsChanged()
                    ToastCenter.shared.show("학식 알림을 켰어요")
                    onDone()
                }
                .disabled(selected.isEmpty)
                .padding(.top, 20)
                HStack {
                    YMTextButton("안 받을래요") {
                        MealSync.settings.decline()
                        onDone()
                    }
                    Spacer()
                    YMTextButton("나중에") {
                        MealSync.settings.snooze(nowMs: Date().epochMilli)
                        onDone()
                    }
                }
                .padding(.top, 8)
                Text("메뉴는 서울대 생협 식단 페이지에서 받아요. 위치 정보는 쓰지 않아요.")
                    .font(YMFont.caption1Regular)
                    .foregroundStyle(YMColor.labelTertiary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 8)
            }
            .padding(.horizontal, 24)
            .padding(.top, 24)
            .padding(.bottom, 16)
        }
        .background(YMColor.background)
    }
}
