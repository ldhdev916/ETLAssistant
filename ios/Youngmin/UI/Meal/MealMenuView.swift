import ETLKit
import NotifyKit
import SwiftUI

/// 학식 메뉴 보기: 날짜(어제~2주 뒤)와 끼니를 고르면 식당마다 메뉴·가격·운영시간을 보여 준다. 고른 식당이 먼저 온다.
/// 받아 둔 메뉴를 바로 보이고, 없거나 오래됐으면 생협 식단 페이지에서 새로 받는다.
struct MealMenuView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var date = ZoneClock.localDate(Date(), EtlLogic.kst)
    @State private var kind = MealMenuView.currentKind(Date())
    @State private var day: MealDay?
    @State private var loading = false
    @State private var error: String?
    @State private var stale = false
    @State private var showAll = false

    private var today: DayDate { ZoneClock.localDate(Date(), EtlLogic.kst) }

    /// [initialDate]·[initialKind]: 홈의 학식 카드가 보인 날·끼니로 연다(없으면 오늘·지금 끼니).
    init(initialDate: DayDate? = nil, initialKind: MealKind? = nil) {
        if let initialDate { _date = State(initialValue: initialDate) }
        if let initialKind { _kind = State(initialValue: initialKind) }
    }
    private var favorites: [String] { MealSync.settings.load().restaurants }

    /// 지금 시각에 맞는 끼니(아침 ~10시, 점심 ~14시, 그 뒤 저녁).
    static func currentKind(_ now: Date) -> MealKind {
        let m = ZoneClock.minuteOfDay(now, EtlLogic.kst)
        if m < 10 * 60 { return .breakfast }
        if m < 14 * 60 { return .lunch }
        return .dinner
    }

    var body: some View {
        VStack(spacing: 0) {
            SchedTopBar(title: "학식", onBack: { dismiss() }) {
                if loading {
                    ProgressView().controlSize(.small).frame(width: 48, height: 48)
                } else {
                    SchedIconButton(systemName: "arrow.clockwise", label: "메뉴 새로 받기") { load(force: true) }
                }
                NavigationLink(value: AppRoute.mealSettings) {
                    Image(systemName: "bell")
                        .font(.system(size: 20))
                        .foregroundStyle(YMColor.labelSecondary)
                        .frame(width: 48, height: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(YMPressStyle())
                .accessibilityLabel("학식 알림 설정")
            }
            dateBar
            HStack(spacing: 8) {
                ForEach(MealKind.allCases, id: \.self) { k in
                    YMChip(k.label, isActive: kind == k) { kind = k }
                        .accessibilityAddTraits(kind == k ? .isSelected : [])
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 8)
            .ymReadableWidth(YMLayout.formWidth)
            content
        }
        .background(YMColor.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .task(id: date) { load(force: false) }
    }

    private var dateBar: some View {
        HStack(spacing: 0) {
            SchedIconButton(systemName: "chevron.left", label: "전날") { move(-1) }
                .disabled(date.epochDay - today.epochDay <= -1)
            Spacer(minLength: 0)
            Text(dateLabel)
                .font(YMFont.body1Bold)
                .foregroundStyle(YMColor.label)
            Spacer(minLength: 0)
            SchedIconButton(systemName: "chevron.right", label: "다음 날") { move(1) }
                .disabled(date.epochDay - today.epochDay >= 14)
        }
        .padding(.horizontal, 8)
        .ymReadableWidth(YMLayout.formWidth)
    }

    private var dateLabel: String {
        let base = "\(date.monthValue)/\(date.dayOfMonth)(\(date.dayOfWeek.label))"
        switch date.epochDay - today.epochDay {
        case 0: return "오늘 · " + base
        case 1: return "내일 · " + base
        case -1: return "어제 · " + base
        default: return base
        }
    }

    @ViewBuilder
    private var content: some View {
        let fav = favorites
        let rows = ordered(day?.rows ?? [], fav).filter { $0.cell(kind) != nil }
        let shown = showAll || fav.isEmpty ? rows : rows.filter { fav.contains($0.id) }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                if stale {
                    SettingsCaption("생협 사이트에 연결하지 못해 받아 둔 메뉴를 보여 줘요.", color: YMColor.labelSecondary)
                }
                if let error, day == nil {
                    message(error)
                } else if day == nil {
                    message(loading ? "메뉴를 받는 중…" : "메뉴를 아직 받지 않았어요")
                } else if rows.isEmpty {
                    message("이날 \(kind.label) 메뉴가 없어요. 주말·공휴일·방학이거나 아직 안 올라왔을 수 있어요.")
                } else {
                    if shown.isEmpty {
                        message("고른 식당에는 \(kind.label) 메뉴가 없어요.")
                    }
                    ForEach(shown, id: \.id) { r in card(r, favorite: fav.contains(r.id)) }
                    if !fav.isEmpty && rows.count > shown.count || showAll && !fav.isEmpty {
                        YMTextButton(showAll ? "고른 식당만 보기" : "다른 식당도 보기 (\(rows.count - rows.filter { fav.contains($0.id) }.count)곳)", fullWidth: true) {
                            showAll.toggle()
                        }
                    }
                }
                Text("출처: 서울대학교 생활협동조합 식단(snuco.snu.ac.kr). 메뉴는 식당 사정으로 바뀔 수 있어요.")
                    .font(YMFont.caption1Regular)
                    .foregroundStyle(YMColor.labelTertiary)
                    .padding(.top, 8)
                Spacer().frame(height: 24)
            }
            .padding(.horizontal, 16)
            .ymReadableWidth(YMLayout.formWidth)
        }
    }

    private func message(_ text: String) -> some View {
        Text(text)
            .font(YMFont.body2Regular)
            .foregroundStyle(YMColor.labelSecondary)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.vertical, 24)
            .frame(maxWidth: .infinity)
            .multilineTextAlignment(.center)
    }

    private func card(_ r: MealRow, favorite: Bool) -> some View {
        let c = r.cell(kind) ?? MealCell()
        return YMCard {
            HStack(spacing: 6) {
                Text(r.id)
                    .font(YMFont.body1Bold)
                    .foregroundStyle(YMColor.label)
                if favorite {
                    Image(systemName: "star.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(YMColor.brandPrimary)
                        .accessibilityLabel("고른 식당")
                }
                Spacer(minLength: 0)
            }
            if let h = c.hours {
                Text("운영 \(h)" + (c.busy.map { " · 혼잡 \($0)" } ?? ""))
                    .font(YMFont.caption1Regular)
                    .foregroundStyle(YMColor.labelSecondary)
                    .padding(.top, 2)
            }
            VStack(alignment: .leading, spacing: 4) {
                ForEach(Array(c.items.enumerated()), id: \.offset) { _, item in
                    Text(item.display)
                        .font(YMFont.body2Regular)
                        .foregroundStyle(YMColor.label)
                        .fixedSize(horizontal: false, vertical: true)
                }
                ForEach(Array(c.notes.enumerated()), id: \.offset) { _, note in
                    Text("※ " + note)
                        .font(YMFont.caption1Regular)
                        .foregroundStyle(YMColor.labelTertiary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.top, 8)
        }
    }

    private func ordered(_ rows: [MealRow], _ fav: [String]) -> [MealRow] {
        rows.filter { fav.contains($0.id) }.sorted { (fav.firstIndex(of: $0.id) ?? 0) < (fav.firstIndex(of: $1.id) ?? 0) }
            + rows.filter { !fav.contains($0.id) }
    }

    private func move(_ days: Int) {
        let next = date.plusDays(days)
        let diff = next.epochDay - today.epochDay
        guard diff >= -1 && diff <= 14 else { return }
        date = next
    }

    /// 받아 둔 메뉴를 먼저 보이고, 오래됐으면(새로 받기는 10분) 새로 받는다.
    private func load(force: Bool) {
        let target = date
        day = MealSync.service.store.day(target)
        error = nil
        stale = false
        loading = true
        Task {
            do {
                let r = try await MealSync.service.day(target, maxAgeMs: force ? 10 * 60_000 : MealMenuStore.MAX_AGE_MS)
                guard target == date else { return }
                day = r.day
                stale = r.stale
            } catch let e as EtlException {
                if target == date { error = e.message }
            } catch {
                if target == date { self.error = "메뉴를 받지 못했어요" }
            }
            if target == date { loading = false }
        }
    }
}
