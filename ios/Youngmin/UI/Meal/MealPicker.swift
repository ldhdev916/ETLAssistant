import NotifyKit
import SwiftUI

/// 자주 가는 식당 고르기(여러 개): 구역 제목 + 식당 칩. 위치 권한 없이 사용자가 직접 고른다.
/// 첫 실행 안내·기존 사용자에게 묻는 창·설정 → 학식 알림에서 같이 쓴다.
struct MealPicker: View {
    @Binding var selected: [String]
    private let areas: [Area]

    init(selected: Binding<[String]>) {
        _selected = selected
        areas = MealSync.pickerAreas().map { Area(name: $0.name, ids: $0.ids) }
    }

    private struct Area: Identifiable {
        let name: String
        let ids: [String]
        var id: String { name }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ForEach(areas) { area in
                VStack(alignment: .leading, spacing: 8) {
                    Text(area.name)
                        .font(YMFont.caption1Bold)
                        .foregroundStyle(YMColor.labelSecondary)
                        .accessibilityAddTraits(.isHeader)
                    YMFlowLayout(spacing: 8, lineSpacing: 8) {
                        ForEach(area.ids, id: \.self) { id in
                            let on = selected.contains(id)
                            YMChip(id, isActive: on) { toggle(id) }
                                .accessibilityAddTraits(on ? .isSelected : [])
                        }
                    }
                }
            }
        }
    }

    private func toggle(_ id: String) {
        if let i = selected.firstIndex(of: id) { selected.remove(at: i) } else { selected.append(id) }
    }
}

/// 끼니별 알림 켜기와 시각(아침·점심·저녁). 시각 칩을 누르면 휠로 고른다.
struct MealTimesEditor: View {
    @Binding var settings: MealSettings
    @State private var picking: MealKind?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(MealKind.allCases, id: \.self) { kind in
                HStack(spacing: 12) {
                    Text(kind.label)
                        .font(YMFont.body1Medium)
                        .foregroundStyle(YMColor.label)
                    if settings.isOn(kind) {
                        YMChip(NotifyPrefs.timeLabel(settings.minutes(kind)) + " · 바꾸기", isActive: true) { picking = kind }
                            .accessibilityLabel("\(kind.label) 알림 시각 \(NotifyPrefs.timeLabel(settings.minutes(kind))), 바꾸기")
                    }
                    Spacer(minLength: 0)
                    Toggle("", isOn: Binding(get: { settings.isOn(kind) }, set: { settings.mealOn[kind] = $0 }))
                        .labelsHidden()
                        .tint(YMColor.brandPrimary)
                        .accessibilityLabel("\(kind.label) 알림")
                }
                .padding(.vertical, 8)
            }
        }
        .sheet(item: $picking) { kind in
            TimePickerSheet(initial: settings.minutes(kind)) { settings.mealMinutes[kind] = min(max($0, 0), 1439) }
        }
    }
}

extension MealKind: @retroactive Identifiable {
    public var id: String { rawValue }
}
