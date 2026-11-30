import Foundation
import Testing
import ETLKit
@testable import NotifyKit

// 홈 화면(2026-12-01): Android `HomeLogicTest`와 같은 사례. 가상 eTL 사례는 iOS 가상 eTL 자료(`FakeEtl`)로 바꿨다.
@Suite struct HomeLogicTests {
    let zone = HomeLogic.ZONE
    /// 2026-11-30(월) 09:00 KST.
    let now = kst("2026-11-30T09:00")
    let today = DayDate.of(2026, 11, 30)
    func h(_ x: Double) -> Date { now.h(x) }
    func at(_ day: DayDate, _ hour: Int, _ minute: Int = 0) -> Date { ZoneClock.instant(day, hour, minute, 0, zone) }

    func asg(_ cid: Int64, _ aid: Int64, _ due: Date?, submitted: Bool = false, missing: Bool = false,
             course: String = "2026-2 자료구조 (001)") -> AssignmentItem {
        AssignmentItem(cid, course, aid, "과제\(aid)", due, true, 10.0, "https://myetl.snu.ac.kr/courses/\(cid)/assignments/\(aid)", submitted, missing)
    }

    func snap(_ items: AssignmentItem..., notices: [CachedAnnouncement] = [], takenAt: Date? = nil) -> CachedSnapshot {
        CachedSnapshot((takenAt ?? now.secs(-12 * 60)).epochMilli, items, notices)
    }

    func build(_ snapshot: CachedSnapshot? = nil, mine: [MyDeadline] = [], filter: CourseFilter = CourseFilter(),
               weekly: TimetableLogic.Weekly? = nil, changes: [TimetableLogic.Change] = [], hasToken: Bool = true, demo: Bool = false,
               meal: MealSettings = MealSettings(), menus: [DayDate: MealDay] = [:], time: Date? = nil) -> HomeLogic.Home {
        HomeLogic.build(HomeLogic.Input(now: time ?? now, hasToken: hasToken, demo: demo, snapshot: snapshot, mine: mine, filter: filter,
                                        weekly: weekly, changes: changes, meal: meal, menus: menus))
    }

    func weekly(_ courses: TimetableLogic.CourseMeetings...) -> TimetableLogic.Weekly {
        TimetableLogic.Weekly("1,2", now.epochMilli, courses, [])
    }

    func course(_ id: Int64, _ name: String, _ day: String, _ start: String, _ end: String, room: String? = "301-101") -> TimetableLogic.CourseMeetings {
        TimetableLogic.CourseMeetings(id, name, [TimetableLogic.Meeting(day, start, end, room)])
    }

    func notice(_ id: Int64, _ cid: Int64, _ time: Date, _ cat: Queries.AnnCategory? = nil) -> CachedAnnouncement {
        CachedAnnouncement(id, cid, "2026-2 과목\(cid) (001)", "공지\(id)", time.epochMilli,
                           "https://myetl.snu.ac.kr/courses/\(cid)/discussion_topics/\(id)", cat?.rawValue)
    }

    // MARK: 빈 화면

    @Test func emptyEverythingKeepsMainSectionsEmptyAndHidesTheRest() {
        let home = build()
        #expect(home.today == today)
        #expect(home.dateLabel == "11월 30일 (월)")
        #expect(home.classes == nil, "시간표가 없으면 오늘 수업 구역을 숨긴다")
        #expect(home.urgent.isEmpty)
        #expect(home.week.isEmpty)
        #expect(home.overdue == 0)
        #expect(home.exams.isEmpty)
        #expect(home.notices.isEmpty)
        #expect(home.showNotices, "토큰이 있으면 공지 구역은 빈 안내로 남는다")
        #expect(home.meal == nil)
        #expect(!home.connectHint)
        #expect(home.takenAt == nil)
        #expect(home.stale, "받아 둔 정보가 없으면 새로 받는다")
        #expect(HomeLogic.lastUpdated(home, now, loading: false) == "아직 eTL 정보를 받지 않았어요")
        #expect(HomeLogic.lastUpdated(home, now, loading: true) == "eTL 정보를 받는 중이에요…")
    }

    // MARK: 마감

    @Test func hiddenCourseAndHiddenAssignmentAreExcluded() {
        var filter = CourseFilter().with(CourseRef(2, "회로이론"), .HIDE)
        filter.hiddenItems = HiddenAssignments().with(HiddenAssignment(1, 12, "과제12", "자료구조", h(3).epochMilli, now.epochMilli))
        let home = build(snap(asg(1, 11, h(2)), asg(1, 12, h(3)), asg(2, 21, h(4), course: "2026-2 회로이론 (001)"), asg(1, 13, h(48))),
                         filter: filter)
        #expect(home.urgent.map(\.title) == ["과제11"])
        #expect(home.week.map(\.title) == ["과제13"])
    }

    @Test func submittedAndDoneAreExcludedEvenWhenFlaggedForAttention() {
        var problem = asg(1, 2, h(5), submitted: true)
        problem.check = SubmitCheck(late: false, problems: ["첨부 없음"], attachmentsKnown: true)
        let home = build(snap(asg(1, 1, h(3), submitted: true), problem, asg(1, 3, h(30))),
                         mine: [MyDeadline(10, "끝낸 일", h(4), done: true), MyDeadline(11, "남은 일", h(6))])
        #expect(home.urgent.map(\.title) == ["남은 일"])
        #expect(home.week.map(\.title) == ["과제3"])
        #expect((home.urgent + home.week).allSatisfy { !$0.done })
    }

    @Test func twentyFourHourAndSevenDaySplitUsesKstBoundaries() {
        let lastDayEnd = ZoneClock.startOfDay(today.plusDays(7), zone) // 12/7 00:00 KST
        let home = build(snap(
            asg(1, 1, h(24)),                       // 정확히 24시간: 24시간 안
            asg(1, 2, h(24).secs(1)),               // 24시간 1초: 7일 쪽
            asg(1, 3, lastDayEnd.secs(-60)),        // 12/6 23:59 KST: 7일의 마지막 날
            asg(1, 4, lastDayEnd),                  // 12/7 00:00 KST: 7일 밖
            asg(1, 5, h(-1), missing: true)         // 지난 미제출: 마감 지남
        ))
        #expect(home.urgent.map(\.title) == ["과제1"])
        #expect(home.week.map(\.title) == ["과제2", "과제3"])
        #expect(home.overdue == 1)
        // 24시간 안 항목은 7일 목록에 다시 나오지 않는다.
        #expect(home.week.allSatisfy { r in !home.urgent.contains { $0.id == r.id } })
    }

    @Test func examIsListedSeparatelyNotAsDeadline() {
        let exam = MyDeadline(20, "중간고사", h(5), kind: .EXAM, end: h(7), location: "301동 118호", course: "자료구조")
        let farExam = MyDeadline(21, "기말고사", at(today.plusDays(10), 10), kind: .EXAM)
        let home = build(snap(asg(1, 1, h(2))), mine: [exam, farExam, MyDeadline(22, "보고서", h(26))])
        #expect(home.urgent.map(\.title) == ["과제1"])
        #expect(home.week.map(\.title) == ["보고서"])
        #expect(home.exams.count == 1)
        #expect(home.exams.first?.kind == .EXAM)
        #expect(home.exams.first?.title.contains("중간고사") == true)
        #expect((home.urgent + home.week).allSatisfy { $0.kind != .EXAM })
    }

    // MARK: 오늘 수업

    @Test func cancelledClassIsShownCancelledAndNotPickedAsNext() throws {
        let w = weekly(course(1, "2026-2 자료구조 (001)", "월", "10:00", "11:15"), course(2, "2026-2 회로이론 (001)", "월", "13:00", "14:15"))
        let off = TimetableLogic.Change(1, today, "휴강", "자료구조", courseId: 1, note: "교수 출장")
        let classes = try #require(build(weekly: w, changes: [off]).classes)
        #expect(classes.map(\.course) == ["자료구조", "회로이론"])
        #expect(classes[0].state == .CANCELLED)
        #expect(HomeLogic.classBadge(classes[0].state) == "휴강")
        #expect(classes[0].note == "교수 출장")
        #expect(classes[1].state == .NEXT)
        #expect(classes.filter(\.highlighted).count == 1)
    }

    @Test func classInProgressIsNowAndEarlierOnesAreDone() throws {
        let w = weekly(course(1, "아침 수업", "월", "08:00", "08:50"), course(2, "지금 수업", "월", "08:30", "10:00"),
                       course(3, "오후 수업", "월", "14:00", "15:00"))
        let classes = try #require(build(weekly: w).classes)
        #expect(classes.map(\.state) == [.DONE, .NOW, .LATER])
        // 보강도 오늘 수업에 들어간다.
        let makeup = TimetableLogic.Change(2, today, "보강", "오후 수업", courseId: 3, start: "18:00", end: "19:00", room: "302-208")
        let withMakeup = try #require(build(weekly: w, changes: [makeup]).classes)
        #expect(withMakeup.last?.kind == "보강")
        #expect(withMakeup.last?.room == "302-208")
    }

    @Test func timetableHiddenCourseIsLeftOutAndEmptyDayIsHonest() {
        let w = weekly(course(1, "2026-2 조교 과목 (001)", "월", "10:00", "11:00"), course(2, "2026-2 수요일 과목 (001)", "수", "10:00", "11:00"))
        let filter = CourseFilter().with(CourseRef(1, "조교 과목"), .HIDE, hideFromTimetable: true)
        #expect(build(filter: filter, weekly: w).classes == [], "시간표는 있지만 오늘 보일 수업이 없다")
    }

    // MARK: 토큰 없음·가상 eTL

    @Test func noTokenShowsOnlyMyDeadlinesAndConnectHint() {
        let home = build(snap(asg(1, 1, h(2)), notices: [notice(1, 1, h(-1))]), mine: [MyDeadline(1, "장학금 서류", h(3))],
                         weekly: weekly(course(-5, "직접 넣은 스터디", "월", "19:00", "21:00")), hasToken: false)
        #expect(home.connectHint)
        #expect(home.urgent.map(\.title) == ["장학금 서류"])
        #expect(!home.showNotices, "받아 둔 eTL 정보는 쓰지 않는다")
        #expect(home.notices.isEmpty)
        #expect(home.takenAt == nil)
        #expect(!home.stale, "토큰이 없으면 새로 받지 않는다")
        #expect(HomeLogic.lastUpdated(home, now, loading: false) == nil)
        #expect(home.classes?.map(\.course) == ["직접 넣은 스터디"], "직접 넣은 수업은 그대로 보인다")
    }

    @Test func demoModeUsesFakeEtlDataWithoutConnectHint() throws {
        let fake = FakeEtl(now: now)
        let names: [Int64: String] = [101: "[가상] 회로이론", 102: "[가상] 자료구조", 103: "[가상] 글쓰기"]
        let items = names.keys.sorted().flatMap { cid in SnapshotFetcher.mapAssignments(cid, names[cid]!, fake.assignments(cid), now) }
        let response = try fake.get("/api/v1/announcements")
        let raw = try #require(response as? JSONArray)
        let anns = SnapshotFetcher.mapAnnouncements((0..<raw.length()).compactMap { raw.optJSONObject($0) }, names, now, 7)
        let cached = CachedSnapshot(now.epochMilli, items, SnapshotCacheLogic.mergeAnnouncements([], anns, now.epochMilli))
        let home = build(cached, weekly: fake.weekly(nowMs: now.epochMilli), demo: true)
        #expect(home.demo)
        #expect(!home.connectHint)
        #expect(HomeLogic.lastUpdated(home, now, loading: false) == "마지막 업데이트: 09:00 · 가상 eTL")
        // iOS 가상 eTL: 내일·모레 밤 마감(RC 회로 과제, 그래프 탐색 실습)은 7일, 제출한 에세이 초안과 채점된 과제는 빠지고
        // 지난 주 복습(누락)은 마감 지남. 24시간 안 마감은 없다.
        #expect(home.urgent.isEmpty)
        #expect(home.week.map(\.title) == ["RC 회로 과제", "그래프 탐색 실습"])
        #expect(home.overdue == 1)
        #expect(home.notices.count == 3)
        #expect(home.notices.first { $0.courseId == 101 }?.category == .EXAM)
        // 월요일: 회로이론 10:00 수업이 다음 수업.
        #expect(home.classes?.count == 1)
        #expect(home.classes?.first?.state == .NEXT)
    }

    // MARK: 공지·새로 받기

    @Test func noticesAreRecentNewestFirstAndSkipHiddenCourses() {
        let filter = CourseFilter().with(CourseRef(9, "숨긴 과목"), .HIDE)
        var outside = notice(5, 1, h(-3))
        outside.url = "https://evil.example/x"
        let home = build(snap(notices: [notice(1, 1, h(-2), .CANCEL), notice(2, 1, h(-1)), notice(3, 9, h(-1)), notice(4, 1, h(-24 * 8)), outside]),
                         filter: filter)
        #expect(home.notices.map(\.id) == [2, 1, 5])
        #expect(home.notices.first?.course == "과목1")
        #expect(home.notices[1].category == .CANCEL)
        #expect(home.notices[2].url == nil, "eTL 밖 주소는 열지 않는다")
    }

    @Test func refreshRuleMatchesMyAgendaThreeHours() {
        let n = now.epochMilli
        #expect(!HomeLogic.needsRefresh(true, n - HomeLogic.STALE_MS, n))
        #expect(HomeLogic.needsRefresh(true, n - HomeLogic.STALE_MS - 1, n))
        #expect(HomeLogic.needsRefresh(true, n + 60_000, n), "시계가 뒤로 가면 다시 받는다")
        #expect(HomeLogic.needsRefresh(true, nil, n))
        #expect(!HomeLogic.needsRefresh(false, nil, n))
    }

    @Test func lastUpdatedShowsKstTimeAndDateWhenNotToday() {
        let home = build(snap(takenAt: now.secs(-12 * 60)))
        #expect(HomeLogic.lastUpdated(home, now, loading: false) == "마지막 업데이트: 08:48")
        #expect(HomeLogic.lastUpdated(home, now, loading: true) == "마지막 업데이트: 08:48 · 새로 받는 중…")
        // 오늘(KST 날짜)이 아니면 날짜를 붙인다. 자정 직후에 본 어제 23:50도 어제다.
        let yesterday = build(snap(takenAt: at(today.minusDays(1), 21, 30)))
        #expect(HomeLogic.lastUpdated(yesterday, now, loading: false) == "마지막 업데이트: 11/29 21:30")
        #expect(HomeLogic.updatedLabel(at(today.minusDays(1), 23, 50), at(today, 0, 30)) == "11/29 23:50")
        #expect(HomeLogic.updatedLabel(at(today, 0, 5), at(today, 23, 59)) == "00:05")
    }

    // MARK: 구역 순서

    @Test func deadlinesComeFirstThenConversationsThenTodaysClasses() {
        let exam = MyDeadline(20, "중간고사", h(30), kind: .EXAM)
        let w = weekly(course(1, "2026-2 자료구조 (001)", "월", "10:00", "11:15"))
        let s = MealSettings(enabled: true, restaurants: ["학생회관식당"])
        let full = build(snap(asg(1, 1, h(2)), asg(1, 2, h(40)), asg(1, 3, h(-5), missing: true), notices: [notice(1, 1, h(-1))]),
                         mine: [exam], weekly: w, meal: s, menus: [today: menu(today, [.lunch: "커리"])])
        #expect(HomeLogic.sections(full) == [.URGENT, .WEEK, .OVERDUE, .EXAMS, .CONVERSATIONS, .CLASSES, .NOTICES, .MEAL, .SHORTCUTS])
        // 비어 있으면 앞으로 7일(빈 안내)·대화·바로가기만. 시간표가 있으면 오늘 수업은 대화 다음.
        #expect(HomeLogic.sections(build()) == [.WEEK, .CONVERSATIONS, .NOTICES, .SHORTCUTS])
        #expect(HomeLogic.sections(build(weekly: w, hasToken: false)) == [.WEEK, .CONVERSATIONS, .CLASSES, .SHORTCUTS])
    }

    @Test func snapshotCacheKeepsRecentAnnouncementsAcrossChecks() throws {
        func ann(_ id: Int64, _ time: Date, _ title: String? = nil) -> AnnouncementItem {
            AnnouncementItem(id, 1, "자료구조", title ?? "공지\(id)", time, "https://myetl.snu.ac.kr/x/\(id)", "")
        }
        let first = SnapshotCacheLogic.mergeAnnouncements([], [ann(1, h(-30), "기말시험 안내"), ann(2, h(-200))], now.epochMilli)
        #expect(first.map(\.id) == [1], "7일 지난 공지는 버린다")
        #expect(first.first?.category == Queries.AnnCategory.EXAM.rawValue)
        // 다음 확인은 최근 이틀만 받아도 받아 둔 공지를 남긴다. 같은 ID는 새 값.
        let second = SnapshotCacheLogic.mergeAnnouncements(first, [ann(3, h(-1)), ann(1, h(-30), "기말시험 안내(수정)")], now.epochMilli)
        #expect(second.map(\.id) == [3, 1])
        #expect(second.last?.title == "기말시험 안내(수정)")
        // 저장·읽기 왕복, 예전 저장본(공지 없음)도 그대로 읽힌다.
        let json = SnapshotCacheLogic.toJson(CachedSnapshot(now.epochMilli, [asg(1, 1, h(2))], second))
        let back = try #require(SnapshotCacheLogic.fromJson(json))
        #expect(back.announcements == second)
        let old = #"{"version":1,"takenAt":1,"assignments":[]}"#
        let legacy = try #require(SnapshotCacheLogic.fromJson(old))
        #expect(legacy.announcements.isEmpty)
    }

    // MARK: 학식

    func menu(_ date: DayDate, _ meals: [MealKind: String]) -> MealDay {
        MealDay(date: date, fetchedAt: now.epochMilli, rows: [
            MealRow(id: "학생회관식당", cells: meals.mapValues { MealCell(items: [MealItem($0, price: "6,000원")], hours: "11:00~14:30") }),
            MealRow(id: "두레미담", cells: [.lunch: MealCell(items: [MealItem("비빔밥", price: "7,000원")])]),
        ])
    }

    @Test func mealShowsNextEnabledMealOfChosenRestaurantsFromCacheOnly() throws {
        let s = MealSettings(enabled: true, restaurants: ["학생회관식당"])
        let menus = [today: menu(today, [.breakfast: "국밥", .lunch: "커리", .dinner: "두루치기"]),
                     today.plusDays(1): menu(today.plusDays(1), [.lunch: "내일 점심"])]
        // 09:00: 아침은 꺼져 있으니 점심.
        let lunch = try #require(build(meal: s, menus: menus).meal)
        #expect(lunch.meal == .lunch)
        #expect(lunch.dayLabel == "오늘")
        #expect(lunch.places.map(\.name) == ["학생회관식당"])
        #expect(lunch.places.first?.items == ["커리 6,000원"])
        // 21:00: 오늘 끼니가 끝나 내일 점심.
        let late = try #require(build(meal: s, menus: menus, time: at(today, 21)).meal)
        #expect(late.date == today.plusDays(1))
        #expect(late.dayLabel == "내일")
        // 식당을 안 골랐거나 학식 알림을 껐으면, 받아 둔 메뉴가 없으면 숨긴다.
        #expect(build(meal: MealSettings(enabled: true), menus: menus).meal == nil)
        var off = s
        off.enabled = false
        #expect(build(meal: off, menus: menus).meal == nil)
        #expect(build(meal: s).meal == nil)
    }

    // MARK: 대화·들어오는 길

    @Test func conversationsListWaitingFirstThenRunning() {
        let list = HomeLogic.conversations(running: ["a", "b", "new"], waiting: ["b"], titles: ["a": "과제 질문", "b": "시험 정리"])
        #expect(list.map(\.chatId) == ["b", "a", "new"])
        #expect(list.map(\.waiting) == [true, false, false])
        #expect(list.map(\.title) == ["시험 정리", "과제 질문", "새 대화"])
    }

    @Test func conversationEntriesGoToChatAndLauncherGoesHome() {
        func d(_ fresh: Bool, _ launcher: Bool, _ openChat: Bool, _ prefill: Bool, _ share: Bool) -> HomeLogic.Destination {
            HomeLogic.destination(fresh: fresh, launcher: launcher, openChat: openChat, prefill: prefill, share: share)
        }
        #expect(d(true, true, false, false, false) == .HOME)    // 런처로 새로 열기
        #expect(d(true, false, false, false, false) == .HOME)   // 브리핑 알림·내 일정 알림 아래 화면·안내 끝
        #expect(d(false, true, false, false, false) == .HOME)   // 떠 있던 앱을 런처로 다시 열기
        #expect(d(false, false, false, false, false) == .KEEP)  // 로그인 완료 알림 등
        #expect(d(true, false, true, false, false) == .CHAT)    // 답변 완료 알림
        #expect(d(false, false, false, true, false) == .CHAT)   // 입력창 채우기
        #expect(d(true, false, false, false, true) == .CHAT)    // 공유 → 영민이
    }
}
