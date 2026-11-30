package kr.snu.etlassistant.meal

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class MealPlanTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant()
    private val on = MealSettings(decision = MealDecision.ON, restaurants = listOf("student_center", "dorm"))

    @Test fun defaultsAndActive() {
        val d = MealSettings()
        assertFalse(d.isOn(Meal.BREAKFAST))
        assertTrue(d.isOn(Meal.LUNCH) && d.isOn(Meal.DINNER))
        assertEquals(7 * 60 + 30, d.minuteOf(Meal.BREAKFAST))
        assertEquals(11 * 60 + 30, d.minuteOf(Meal.LUNCH))
        assertEquals(17 * 60 + 30, d.minuteOf(Meal.DINNER))
        assertFalse(d.active) // 고르기 전
        assertFalse(on.copy(restaurants = emptyList()).active)
        assertFalse(on.copy(decision = MealDecision.DECLINED).active)
        assertFalse(on.copy(enabled = Meal.values().associateWith { false }).active)
        assertTrue(on.active)
    }

    @Test fun settingsJsonRoundTripAndBadInput() {
        val s = on.copy(minutes = on.minutes + (Meal.LUNCH to 12 * 60), weekends = true, askAfter = 5L)
        assertEquals(s, MealSettings.fromJson(s.toJson().toString()))
        assertEquals(MealSettings(), MealSettings.fromJson("not json"))
        assertEquals(MealSettings(), MealSettings.fromJson(null))
        val partial = MealSettings.fromJson("""{"decision":"ON","restaurants":["b302"],"minutes":{"lunch":9999}}""")
        assertEquals(1439, partial.minuteOf(Meal.LUNCH))
        assertTrue(partial.isOn(Meal.DINNER))
    }

    @Test fun nextAtSkipsWeekendsUnlessAsked() {
        // 2026-11-27(금) 18:00 → 다음은 월요일 11:30.
        val fri = at(2026, 11, 27, 18)
        assertEquals(at(2026, 11, 30, 11, 30), MealPlan.nextAt(on, fri, zone))
        assertEquals(at(2026, 11, 28, 11, 30), MealPlan.nextAt(on.copy(weekends = true), fri, zone))
        // 평일 낮: 점심 지나면 저녁.
        assertEquals(at(2026, 11, 30, 17, 30), MealPlan.nextAt(on, at(2026, 11, 30, 11, 30), zone))
        assertNull(MealPlan.nextAt(MealSettings(), fri, zone))
    }

    @Test fun dueWithinGraceAndNotFired() {
        val lunch = at(2026, 11, 30, 11, 30)
        assertEquals(listOf(Meal.LUNCH), MealPlan.due(on, lunch, zone, emptySet()).map { it.meal })
        assertEquals(listOf(Meal.LUNCH), MealPlan.due(on, lunch.plusSeconds(89 * 60), zone, emptySet()).map { it.meal })
        assertTrue(MealPlan.due(on, lunch.plusSeconds(91 * 60), zone, emptySet()).isEmpty()) // 너무 늦음
        assertTrue(MealPlan.due(on, lunch.minusSeconds(60), zone, emptySet()).isEmpty())
        assertTrue(MealPlan.due(on, lunch, zone, setOf("meal:2026-11-30:lunch")).isEmpty())
        assertEquals("meal:2026-11-30:lunch", MealPlan.due(on, lunch, zone, emptySet()).single().key)
        // 아침을 켜고 07:30 직후
        val bf = on.copy(enabled = on.enabled + (Meal.BREAKFAST to true))
        assertEquals(listOf(Meal.BREAKFAST), MealPlan.due(bf, at(2026, 11, 30, 7, 31), zone, emptySet()).map { it.meal })
        // 주말이면 없음
        assertTrue(MealPlan.due(on, at(2026, 11, 29, 11, 31), zone, emptySet()).isEmpty())
    }

    @Test fun needsFetchRules() {
        val today = LocalDate.of(2026, 11, 30)
        val now = 10_000_000_000L
        val menu = MealParser.parse(MealTestFixture.HTML, today, now - 3600_000L)
        assertTrue(MealPlan.needsFetch(null, today, today, now, 0L))
        assertFalse(MealPlan.needsFetch(menu, today, today, now, 0L)) // 1시간 전 → 아직 새로움
        assertTrue(MealPlan.needsFetch(menu.copy(fetchedAt = now - 4 * 3600_000L), today, today, now, 0L))
        assertFalse(MealPlan.needsFetch(menu.copy(fetchedAt = now - 4 * 3600_000L), today.plusDays(1), today, now, 0L)) // 앞날은 12시간
        val empty = DayMenu(today, emptyList(), now - 2 * 3600_000L)
        assertTrue(MealPlan.needsFetch(empty, today, today, now, 0L)) // 비었으면 1시간
        // 실패 직후 30분은 다시 시도하지 않는다.
        assertFalse(MealPlan.needsFetch(null, today, today, now, now - 60_000L))
        assertTrue(MealPlan.needsFetch(null, today, today, now, now - 31 * 60_000L))
    }

    @Test fun noticeTextOnlySelectedWithMenu() {
        val today = LocalDate.of(2026, 11, 30)
        val menu = MealParser.parse(MealTestFixture.HTML, today, 0L)
        val t = MealText.notice(Meal.LUNCH, menu, listOf("student_center", "dongwon"), today)
        assertNotNull(t)
        assertEquals("오늘 점심 · 학생회관식당 외 1곳", t!!.title)
        assertEquals("핫커리치킨텐더 6,000원 · 콩나물밥&양념장(고기 없음) 3,000원 · 병천식순대국밥 6,000원", t.text)
        assertTrue(t.bigText.startsWith("학생회관식당 · 11:00~14:30\n"))
        assertTrue(t.bigText.contains("\n\n동원관식당 · 11:00~14:00\n낙지연포탕 6,000원"))
        // 동원관은 저녁이 없어 학생회관만.
        assertEquals("오늘 저녁 · 학생회관식당", MealText.notice(Meal.DINNER, menu, listOf("dongwon", "student_center"), today)!!.title)
        // 고른 식당 모두 그 끼니가 없으면 보내지 않는다.
        assertNull(MealText.notice(Meal.DINNER, menu, listOf("dongwon", "jahayeon_3f"), today))
        assertNull(MealText.notice(Meal.LUNCH, null, listOf("student_center"), today))
        assertNull(MealText.notice(Meal.LUNCH, DayMenu(today, emptyList(), 0L), listOf("student_center"), today))
        // 뷔페는 값 있는 메뉴 먼저, 꺾쇠 머리글은 뺀다.
        val j3 = MealText.shortItems(menu.restaurant("jahayeon_3f")!!.entry(Meal.LUNCH)!!)
        assertEquals(listOf("뚝배기추어탕", "차돌버터솥밥&명란무침", "메추리알장조림", "느타리버섯볶음"), j3.map { it.name })
        assertEquals("내일 점심 · 학생회관식당", MealText.notice(Meal.LUNCH, menu, listOf("student_center"), today.minusDays(1))!!.title)
    }

    @Test fun summaryLine() {
        assertEquals("꺼짐", MealText.summary(MealSettings()))
        assertEquals("식당을 골라 주세요", MealText.summary(on.copy(restaurants = emptyList())))
        assertEquals("학생회관식당 외 1곳 · 점심 11:30 · 저녁 17:30", MealText.summary(on))
        assertEquals("켠 끼니가 없어요", MealText.summary(on.copy(enabled = Meal.values().associateWith { false })))
    }

    @Test fun toolArgsAndResult() {
        val today = LocalDate.of(2026, 11, 30)
        assertEquals(today, MealToolLogic.date(null, today))
        assertEquals(today.plusDays(1), MealToolLogic.date("tomorrow", today))
        assertEquals(LocalDate.of(2026, 12, 2), MealToolLogic.date("2026-12-02", today))
        assertThrows { MealToolLogic.date("2026-12-31", today) }
        assertThrows { MealToolLogic.date("next week", today) }
        assertEquals(Meal.DINNER, MealToolLogic.meal("저녁"))
        assertNull(MealToolLogic.meal(""))
        assertThrows { MealToolLogic.meal("brunch") }

        val menu = MealParser.parse(MealTestFixture.HTML, today, 0L)
        val r = MealToolLogic.result(menu, Meal.LUNCH, null, listOf("dorm"))
        val rows = r.getJSONArray("restaurants")
        assertEquals("기숙사식당", rows.getJSONObject(0).getString("name")) // 자주 가는 식당 먼저
        assertTrue(rows.getJSONObject(0).getBoolean("favorite"))
        assertTrue(rows.getJSONObject(0).getJSONObject("meals").has("lunch"))
        assertFalse(rows.getJSONObject(0).getJSONObject("meals").has("dinner"))
        assertEquals("월", r.getString("weekday"))
        val one = MealToolLogic.result(menu, null, "302", emptyList())
        assertEquals(1, one.getJSONArray("restaurants").length())
        assertTrue(one.has("hint"))
        val none = MealToolLogic.result(menu, Meal.DINNER, "자하연식당 3층", emptyList())
        assertEquals(0, none.getJSONArray("restaurants").length())
        assertTrue(none.has("note"))
        val spec: JSONObject = MealToolLogic.spec()
        assertEquals("snu_menu", spec.getString("name"))
        assertTrue(spec.getJSONObject("annotations").getBoolean("readOnlyHint"))
    }

    private fun assertThrows(block: () -> Unit) {
        try { block() } catch (_: MealException) { return }
        throw AssertionError("MealException expected")
    }
}
