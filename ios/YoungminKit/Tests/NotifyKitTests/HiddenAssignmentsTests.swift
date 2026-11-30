import Foundation
import Testing
import ETLKit
@testable import NotifyKit

/// 사용자가 고른 eTL 과제 숨기기(2026-11-30): 목록·알림·캘린더에서 빠지고 성적·제출 점검은 그대로. Kotlin `HiddenAssignmentsTest`와 같다.
@Suite struct HiddenAssignmentsTests {
    let now = instant("2026-11-30T03:00:00Z")
    func h(_ x: Double) -> Date { now.h(x) }
    func item(_ cid: Int64, _ id: Int64, _ due: Date?, score: Double? = nil) -> AssignmentItem {
        AssignmentItem(cid, "과목\(cid)", id, "과제\(id)", due, true, 10.0, "https://myetl.snu.ac.kr/courses/\(cid)/assignments/\(id)", score != nil, false, score)
    }
    func hidden(_ items: AssignmentItem...) -> HiddenAssignments {
        items.reduce(HiddenAssignments()) { $0.with(HiddenAssignment($1, hiddenAt: 1)) }
    }
    let settings = NotifySettings(quietEnabled: false)

    @Test func onlyChosenEtlAssignmentsAreHidden() {
        let hs = hidden(item(1, 10, h(5)))
        #expect(hs.has(1, 10))
        #expect(!hs.has(1, 11))
        #expect(!hs.has(2, 10))
        #expect(hs.with(HiddenAssignment(MyDeadlines.COURSE_ID, 5, "내 마감", "내 마감", nil, 1)) == hs)
        #expect(!hs.without(1, 10).has(1, 10))
    }

    @Test func jsonRoundTripAndRefreshKeepsHiddenAt() {
        let hs = hidden(item(1, 10, h(5)), item(2, 20, nil))
        let back = HiddenAssignments.fromJson(hs.toJson())
        #expect(back == hs)
        var renamed = item(1, 10, h(9))
        renamed.name = "새 이름"
        let r = back.refresh([renamed])
        #expect(r.items["1:10"]?.name == "새 이름")
        #expect(r.items["1:10"]?.due == h(9).epochMilli)
        #expect(r.items["1:10"]?.hiddenAt == 1)
        #expect(r.has(2, 20))
        #expect(HiddenAssignments.fromJson("깨진 값") == HiddenAssignments())
    }

    @Test func listedShowsOnlyCurrentAssignmentsByDue() {
        let hs = hidden(item(1, 10, h(50)), item(1, 11, h(5)), item(9, 99, h(1)))
        #expect(hs.listed(["1:10", "1:11"]).map(\.assignmentId) == [11, 10])
    }

    @Test func listsAndDeadlineAlertsSkipHiddenButKeepKeys() {
        let filter = CourseFilter(hiddenItems: hidden(item(1, 10, h(2))))
        let snap = Snapshot(now, [item(1, 10, h(2)), item(1, 11, h(2))], [])
        #expect(filter.visible(snap).assignments.map(\.assignmentId) == [11])
        #expect(filter.visibleAssignments(snap.assignments).map(\.assignmentId) == [11])
        let plan = CourseMute.plan(snap, NotifyState(announcementBaselineDone: true), now, settings, filter)
        #expect(!plan.notices.flatMap(\.firedKeys).contains { $0.contains(":10:") })
        #expect(plan.notices.flatMap(\.firedKeys).contains { $0.contains(":11:") })
        #expect(plan.silentKeys.contains { $0.contains(":10:") })
    }

    @Test func watchSkipsNewAndDueChangeButKeepsGrades() {
        let hiddenOne: (AssignmentItem) -> Bool = { $0.assignmentId == 2 }
        let (s0, _) = AssignmentWatch.diff(WatchState(), Snapshot(now, [item(1, 2, h(5))], []), now, hiddenItem: hiddenOne)
        let (s1, n1) = AssignmentWatch.diff(s0, Snapshot(now, [item(1, 2, h(9)), item(1, 3, h(9))], []), now, hiddenItem: hiddenOne)
        #expect(n1.map(\.title) == ["새 과제 · 과목1"])
        #expect(s1.records["1:2"]?.due == h(9).epochMilli)
        let (_, n2) = AssignmentWatch.diff(s1, Snapshot(now, [item(1, 2, h(9), score: 8), item(1, 3, h(9))], []), now, hiddenItem: hiddenOne)
        #expect(n2.map(\.title) == ["성적 · 과목1"])
    }

    @Test func notificationHideButtonOnlyForSingleEtlAssignment() {
        let single = Notice(.DEADLINE, "t", "x", url: "https://myetl.snu.ac.kr/courses/1/assignments/10", tag: "deadline:1:10")
        #expect(NotificationPoster.actions(single).map(\.label) == ["eTL에서 열기", "숨기기"])
        #expect(NoticeOpen.resolve(single, action: NoticeOpen.ACTION_HIDE) == .hide(courseId: 1, assignmentId: 10))
        #expect(NotificationPoster.actions(Notice(.CHANGE, "t", "x", tag: "due:1:10:123")).map(\.label) == ["숨기기"])
        #expect(NotificationPoster.actions(Notice(.CHANGE, "t", "x", tag: "grade:1:10:9")).isEmpty)
        #expect(NotificationPoster.actions(Notice(.DEADLINE, "t", "x", tag: "deadline:wm60")).isEmpty)
        #expect(NotificationPoster.actions(Notice(.DEADLINE, "t", "x", tag: "deadline:\(MyDeadlines.COURSE_ID):5")).isEmpty)
        #expect(!NotificationPoster.Action.hide(courseId: 1, assignmentId: 10).foreground)
    }

    @Test func calendarAndIcsDropHiddenAssignment() {
        let filter = CourseFilter(hiddenItems: hidden(item(1, 10, h(30))))
        let items = [item(1, 10, h(30)), item(1, 11, h(30))]
        let desired = CalendarSyncLogic.desired(CalendarExportSettings(), items, [], filter, now)
        #expect(desired.items.map(\.key) == ["etl:1:11"])
        let mapping = ["etl:1:10": CalendarSyncLogic.Entry("100", "x", h(30).epochMilli)]
        let plan = CalendarSyncLogic.plan(desired, mapping, ["100"], now)
        #expect(plan.ops.contains(.Delete("etl:1:10", "100")))
        #expect(plan.tombstone.isEmpty)
        let ics = CalendarSyncLogic.ics(CalendarExportSettings(), items, [], filter, now)
        #expect(ics.contains("과제11"))
        #expect(!ics.contains("과제10"))
    }

    @Test func toolResultsDropOrMarkHiddenRows() {
        let hs = hidden(item(1, 10, nil))
        func row(_ cid: Int64, _ aid: Int64, _ submitted: Bool = false) -> JSONObject {
            JSONObject().put("course_id", cid).put("assignment_id", aid).put("submitted", submitted)
        }
        func result() -> JSONObject {
            JSONObject().put("count", 3).put("submitted_count", 2).put("assignments", JSONArray([row(1, 10, true), row(1, 11, true), row(2, 10)]))
        }
        let out = hs.applyToResult(result(), ["assignments"], includeHidden: false)
        #expect(out.optJSONArray("assignments")?.length() == 2)
        #expect(out.optInt("hidden_count") == 1)
        #expect(out.optInt("count") == 2)
        #expect(out.optInt("submitted_count") == 1)
        let all = hs.applyToResult(result(), ["assignments"], includeHidden: true)
        #expect(all.optJSONArray("assignments")?.length() == 3)
        #expect(all.optJSONArray("assignments")?.optJSONObject(0)?.optBoolean("hidden") == true)
        #expect(!HiddenAssignments().applyToResult(result(), ["assignments"], includeHidden: false).has("hidden_count"))
    }

    @Test func storeKeepsHiddenNextToCourseModes() {
        let store = CourseFilterStore(InMemoryStore())
        store.setMode(CourseRef(2, "데이터베이스"), .HIDE)
        store.hideAssignment(HiddenAssignment(item(1, 10, h(5)), hiddenAt: 1))
        let f = store.load()
        #expect(f.hidden(2))
        #expect(f.hiddenItems.has(1, 10))
        store.setMode(CourseRef(2, "데이터베이스"), .SHOW) // 과목 모드를 바꿔도 숨긴 과제는 남는다
        #expect(store.load().hiddenItems.has(1, 10))
        store.unhideAssignment(1, 10)
        #expect(store.load().hiddenItems.isEmpty)
    }
}
