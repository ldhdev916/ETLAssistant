import NotifyKit
import SwiftUI

/// 설정 → 학식 알림: 켜기, 자주 가는 식당(여러 개), 끼니별 시각. 바꾸면 바로 저장하고 예약을 다시 맞춘다.
/// 아래 "완료"(2026-12-01, Android와 같음)를 누르면 닫힌다. 바꿀 때마다 이미 저장했으므로 고른 것이 그대로 남고, 뒤로 가기도 그대로 된다.
struct MealSettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var settings = MealSync.settings.load()

    var body: some View {
        VStack(spacing: 0) {
            SchedTopBar(title: "학식 알림", onBack: { dismiss() }) {
                NavigationLink(value: AppRoute.mealMenu) {
                    Image(systemName: "fork.knife")
                        .font(.system(size: 20))
                        .foregroundStyle(YMColor.labelSecondary)
                        .frame(width: 48, height: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(YMPressStyle())
                .accessibilityLabel("오늘 메뉴 보기")
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    YMCard {
                        SettingsSwitchRow(title: "학식 메뉴 알림",
                                          desc: "고른 식당의 메뉴를 끼니 시각에 알려줘요. 메뉴가 없는 날(주말·방학)은 보내지 않아요.",
                                          isOn: settings.enabled) { v in
                            settings.enabled = v
                            save()
                        }
                        if settings.enabled && settings.restaurants.isEmpty {
                            SettingsCaption("아래에서 식당을 하나 이상 골라 주세요.", color: YMColor.brandPrimary)
                                .padding(.top, 4)
                        }
                    }
                    SettingsSection(title: "자주 가는 식당") {
                        YMCard {
                            MealPicker(selected: Binding(get: { settings.restaurants }, set: { v in
                                settings.restaurants = v
                                if !v.isEmpty && MealSync.settings.promptState != .chosen { MealSync.settings.promptState = .chosen }
                                save()
                            }))
                        }
                    }
                    SettingsSection(title: "알림 시각") {
                        YMCard {
                            MealTimesEditor(settings: Binding(get: { settings }, set: { v in
                                settings = v
                                save()
                            }))
                        }
                    }
                    SettingsCaption("메뉴는 서울대 생협 식단 페이지(snuco.snu.ac.kr)에서 받아요. 날짜 말고는 아무것도 보내지 않아요. " +
                                    "iPhone은 앱이 정해진 시각에 깨어날 수 없어서, 앱을 열 때 며칠치 메뉴를 받아 알림을 미리 예약해요. " +
                                    "며칠 동안 앱을 열지 않으면 알림이 오지 않을 수 있어요.")
                    Spacer().frame(height: 24)
                }
                .padding(.horizontal, 24)
                .padding(.top, 8)
                .ymReadableWidth(YMLayout.formWidth)
            }
            // 뒤로 가기 말고도 분명히 끝낼 수 있게(첫 실행 안내의 "다음"과 같은 모양). 고를 때마다 저장했으므로 닫기만 한다.
            YMPrimaryButton("완료") { dismiss() }
                .padding(.horizontal, 24)
                .padding(.vertical, 16)
                .ymReadableWidth(YMLayout.formWidth)
                .accessibilityIdentifier("meal-settings-done")
        }
        .background(YMColor.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }

    private func save() {
        MealSync.settings.save(settings)
        MealSync.settingsChanged()
    }
}
