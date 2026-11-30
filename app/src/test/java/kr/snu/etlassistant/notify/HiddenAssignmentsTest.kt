package kr.snu.etlassistant.notify

import kr.snu.etlassistant.calendar.CalendarExportSettings
import kr.snu.etlassistant.calendar.CalendarLogic
import kr.snu.etlassistant.etl.HiddenAssignment
import kr.snu.etlassistant.etl.HiddenAssignments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** 사용자가 고른 eTL 과제 숨기기(2026-11-30): 목록·알림·캘린더에서 빠지고 성적·제출 점검은 그대로. */
class HiddenAssignmentsTest {
    private val now: Instant = Instant.parse("2026-11-30T03:00:00Z")
    private fun h(x: Long) = now.plus(Duration.ofHours(x))
    private fun item(cid: Long, id: Long, due: Instant?, score: Double? = null) =
        AssignmentItem(cid, "과목$cid", id, "과제$id", due, true, 10.0, "https://myetl.snu.ac.kr/courses/$cid/assignments/$id", score != null, false, score)
    private fun hidden(vararg items: AssignmentItem) =
        items.fold(HiddenAssignments()) { acc, a -> acc.with(HiddenAssignmentStore.of(a, 1L)) }
    private val settings = NotifySettings(quietEnabled = false)

    @Test fun onlyChosenEtlAssignmentsAreHidden() {
        val h = hidden(item(1, 10, h(5)))
        assertTrue(h.has(1, 10))
        assertFalse(h.has(1, 11))
        assertFalse(h.has(2, 10))
        // 내 마감(과목 ID −1)은 숨길 수 없다.
        assertEquals(h, h.with(HiddenAssignment(MyDeadlines.COURSE_ID, 5, "내 마감", "내 마감", null, 1)))
        assertFalse(h.without(1, 10).has(1, 10))
    }

    @Test fun jsonRoundTripAndRefreshKeepsHiddenAt() {
        val h = hidden(item(1, 10, h(5)), item(2, 20, null))
        val back = HiddenAssignments.fromJson(h.toJson())
        assertEquals(h, back)
        val renamed = back.refresh(listOf(HiddenAssignment(1, 10, "새 이름", "과목1", h(9).toEpochMilli(), 999)))
        assertEquals("새 이름", renamed.items["1:10"]!!.name)
        assertEquals(h(9).toEpochMilli(), renamed.items["1:10"]!!.due)
        assertEquals(1L, renamed.items["1:10"]!!.hiddenAt)
        assertTrue(renamed.has(2, 20)) // eTL에서 안 보여도 기록은 남는다
        assertEquals(HiddenAssignments(), HiddenAssignments.fromJson("깨진 값"))
    }

    @Test fun listedShowsOnlyCurrentAssignmentsByDue() {
        val h = hidden(item(1, 10, h(50)), item(1, 11, h(5)), item(9, 99, h(1)))
        assertEquals(listOf(11L, 10L), h.listed(setOf("1:10", "1:11")).map { it.assignmentId })
    }

    @Test fun listsAndDeadlineAlertsSkipHiddenButKeepKeys() {
        val filter = CourseFilter(hiddenItems = hidden(item(1, 10, h(2))))
        val snap = Snapshot(now, listOf(item(1, 10, h(2)), item(1, 11, h(2))), emptyList())
        assertEquals(listOf(11L), filter.visible(snap).assignments.map { it.assignmentId })
        assertEquals(listOf(11L), filter.visibleAssignments(snap.assignments).map { it.assignmentId })
        val plan = CourseMute.plan(snap, NotifyState(announcementBaselineDone = true), now, settings, filter)
        assertTrue(plan.notices.flatMap { it.firedKeys }.none { it.contains(":10:") })
        assertTrue(plan.notices.flatMap { it.firedKeys }.any { it.contains(":11:") })
        // 숨긴 과제의 마감 알림 시점도 "보낸 것"으로 기록돼 숨김을 풀어도 지난 알림이 몰려오지 않는다.
        assertTrue(plan.silentKeys.any { it.contains(":10:") })
    }

    @Test fun singleDeadlineNoticeCarriesHideTarget() {
        val snap = Snapshot(now, listOf(item(1, 10, h(2))), emptyList())
        val n = NotificationPlanner.plan(snap, NotifyState(announcementBaselineDone = true), now, settings).notices.single()
        assertEquals(10L, n.hide?.assignmentId)
        val mine = Snapshot(now, listOf(item(MyDeadlines.COURSE_ID, 5, h(2))), emptyList())
        assertNull(NotificationPlanner.plan(mine, NotifyState(announcementBaselineDone = true), now, settings).notices.single().hide)
    }

    @Test fun watchSkipsNewAndDueChangeButKeepsGrades() {
        val hiddenOne: (AssignmentItem) -> Boolean = { it.assignmentId == 2L }
        val (s0, _) = AssignmentWatch.diff(WatchState(), Snapshot(now, listOf(item(1, 2, h(5))), emptyList()), now, hiddenItem = hiddenOne)
        val (s1, n1) = AssignmentWatch.diff(s0, Snapshot(now, listOf(item(1, 2, h(9)), item(1, 3, h(9))), emptyList()), now, hiddenItem = hiddenOne)
        assertEquals(listOf("새 과제 · 과목1"), n1.map { it.title }) // 숨긴 과제의 마감 변경은 알리지 않는다
        assertEquals(3L, n1.single().hide?.assignmentId)
        assertEquals(h(9).toEpochMilli(), s1.records["1:2"]!!.due) // 기록은 갱신
        val (_, n2) = AssignmentWatch.diff(s1, Snapshot(now, listOf(item(1, 2, h(9), score = 8.0), item(1, 3, h(9))), emptyList()), now, hiddenItem = hiddenOne)
        assertEquals(listOf("성적 · 과목1"), n2.map { it.title }) // 성적은 숨겨도 알린다
        assertNull(n2.single().hide)
    }

    @Test fun calendarAndIcsDropHiddenAssignment() {
        val filter = CourseFilter(hiddenItems = hidden(item(1, 10, h(30))))
        val items = listOf(item(1, 10, h(30)), item(1, 11, h(30)))
        val s = CalendarExportSettings(enabled = true)
        val desired = CalendarLogic.desired(s, items, emptyList(), filter, now)
        assertEquals(listOf("etl:1:11"), desired.items.map { it.key })
        // 이미 넣은 일정은 지운다(묘비가 아니라 매핑에서 빠져 숨김을 풀면 다시 들어간다).
        val mapping = mapOf("etl:1:10" to CalendarLogic.Entry(100, "x", h(30).toEpochMilli()))
        val plan = CalendarLogic.plan(desired, mapping, setOf(100L), now)
        assertTrue(plan.ops.any { it is CalendarLogic.Op.Delete && it.key == "etl:1:10" })
        assertTrue(plan.tombstone.isEmpty())
        val ics = CalendarLogic.ics(s, items, emptyList(), filter, now)
        assertTrue(ics.contains("과제11"))
        assertFalse(ics.contains("과제10"))
    }
}
