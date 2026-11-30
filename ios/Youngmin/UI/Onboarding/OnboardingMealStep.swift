import SwiftUI

/// 5. 학식 알림(2026-11-30): 자주 가는 식당을 고르면 점심·저녁에 메뉴를 알려 준다. 건너뛸 수 있고, 건너뛰면 채팅에서 다시 묻지 않는다.
/// 위치 권한은 쓰지 않고 식당을 직접 고른다. 시각은 설정 → 학식 알림에서 바꾼다.
struct OnboardingMealStep: View {
    @Bindable var model: OnboardingModel

    var body: some View {
        OnboardingStepFrame(
            title: "자주 가는 식당이 있나요?",
            subtitle: "고른 식당의 학식 메뉴를 점심(11:30)·저녁(17:30)에 알려드려요. 시각과 식당은 설정에서 바꿀 수 있어요."
        ) {
            MealPicker(selected: $model.mealSelected)
            Text("메뉴는 서울대 생협 식단 페이지에서 받아요. 위치 정보는 쓰지 않아요.")
                .font(YMFont.caption1Regular)
                .foregroundStyle(YMColor.labelTertiary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 16)
        } buttons: {
            YMPrimaryButton(model.mealSelected.isEmpty ? "다음" : "알림 받기 (\(model.mealSelected.count)곳)") {
                model.applyMealChoice()
                model.goNext()
            }
            YMTextButton("건너뛰기", fullWidth: true) {
                model.skipMeal()
                model.goNext()
            }
        }
    }
}
