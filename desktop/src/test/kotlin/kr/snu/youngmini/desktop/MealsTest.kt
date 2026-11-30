package kr.snu.youngmini.desktop

import kr.snu.etlassistant.etl.EtlException
import kr.snu.etlassistant.meal.MealException
import kr.snu.etlassistant.meal.MealParser
import kr.snu.etlassistant.meal.MealTestFixture
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZonedDateTime

class MealsTest {
    private val date = LocalDate.parse(MealTestFixture.DATE) // 2026-11-30(월)
    private fun at(hhmm: String) = ZonedDateTime.of(date.atTime(hhmm.take(2).toInt(), hhmm.drop(3).toInt()), Meals.ZONE).toInstant().toEpochMilli()
    private fun menu(d: LocalDate, now: Long) = if (d == date) MealParser.parse(MealTestFixture.HTML, d, now) else throw MealException("그날 메뉴가 없어요")

    private fun on(meals: Meals) = meals.update(JSONObject().put("decision", "ON").put("restaurants", JSONArray(listOf("student_center", "b302"))))

    @Test fun mealNoticeUsesCachedMenuOnceAndRespectsTimeOfChange() {
        val root = Files.createTempDirectory("meals").toFile()
        try {
            var now = at("10:00")
            var calls = 0
            val meals = Meals(root, { d, n -> calls++; menu(d, n) }, { now })
            assertTrue(meals.snapshot().getBoolean("askNow"))
            assertTrue(meals.due().isEmpty()) // 고르기 전에는 보내지 않는다.
            on(meals)
            assertFalse(meals.snapshot().getBoolean("askNow"))
            meals.refresh()
            assertEquals(2, calls) // 오늘·내일
            assertNotNull(meals.cached(date))
            now = at("11:31")
            val sent = meals.due()
            assertEquals(1, sent.size)
            assertTrue(sent[0].title, sent[0].title.startsWith("오늘 점심 · 학생회관식당"))
            assertTrue(sent[0].bigText.contains("원"))
            assertTrue(meals.due().isEmpty()) // 같은 끼니는 한 번만.
            // 다시 열어도 보낸 기록이 남는다.
            assertTrue(Meals(root, { _, _ -> error("no network") }, { now }).due().isEmpty())
            // 받아 둔 오늘 메뉴는 간격(3시간) 안이면 다시 받지 않고, 실패한 내일만 30분 뒤 다시 시도한다.
            meals.refresh(); assertEquals(3, calls)
            meals.refresh(); assertEquals(3, calls)

            // 끼니 시각이 지난 뒤 켠 설정은 그 끼니를 보내지 않는다.
            val other = Files.createTempDirectory("meals-late").toFile()
            try {
                var t = at("11:45")
                val late = Meals(other, { d, n -> menu(d, n) }, { t })
                on(late); late.refresh()
                assertTrue(late.due().isEmpty())
                t = at("17:31")
                assertEquals("오늘 저녁 · 학생회관식당 외 1곳", late.due().single().title)
            } finally { other.deleteRecursively() }
        } finally { root.deleteRecursively() }
    }

    @Test fun missingMenuDeclineLaterAndWeekendsSkipQuietly() {
        val root = Files.createTempDirectory("meals-skip").toFile()
        try {
            var now = at("09:00")
            val meals = Meals(root, { d, n -> menu(d, n) }, { now })
            meals.update(JSONObject().put("later", true))
            assertFalse(meals.snapshot().getBoolean("askNow"))
            now += Meals.LATER_MS
            assertTrue(meals.snapshot().getBoolean("askNow"))
            meals.update(JSONObject().put("decision", "DECLINED"))
            assertFalse(meals.snapshot().getBoolean("askNow"))
            // 고른 식당에 그 끼니 메뉴가 없으면 건너뛴다(자하연 3층 저녁은 안내 문구뿐).
            now = at("09:00")
            meals.update(JSONObject().put("decision", "ON").put("restaurants", JSONArray(listOf("jahayeon_3f"))).put("enabled", JSONObject().put("lunch", false)))
            meals.refresh()
            now = at("17:31")
            assertTrue(meals.due().isEmpty())
            // 받아 두지 못한 날(내일)도 조용히 건너뛴다.
            now = at("17:31") + 86_400_000L
            assertTrue(meals.due().isEmpty())
            assertThrows(IllegalArgumentException::class.java) { meals.update(JSONObject().put("minutes", JSONObject().put("lunch", 1440))) }
            assertThrows(IllegalArgumentException::class.java) { meals.update(JSONObject().put("decision", "MAYBE")) }
        } finally { root.deleteRecursively() }
    }

    @Test fun toolPrefersFavoritesAndFallsBackToStaleMenu() {
        val root = Files.createTempDirectory("meals-tool").toFile()
        try {
            var now = at("08:00")
            var offline = false
            val meals = Meals(root, { d, n -> if (offline) throw MealException("생협 사이트 주소를 찾지 못했어요") else menu(d, n) }, { now })
            on(meals)
            val result = meals.tool(JSONObject().put("meal", "lunch"))
            assertEquals(MealTestFixture.DATE, result.getString("date"))
            val first = result.getJSONArray("restaurants").getJSONObject(0)
            assertEquals("학생회관식당", first.getString("name")); assertTrue(first.getBoolean("favorite"))
            // 오래된 메뉴라도 받지 못하면 그대로 준다.
            offline = true; now = at("23:00")
            assertEquals(MealTestFixture.DATE, meals.tool(JSONObject()).getString("date"))
            assertThrows(EtlException::class.java) { meals.tool(JSONObject().put("date", "tomorrow")) }
            assertThrows(EtlException::class.java) { meals.tool(JSONObject().put("date", "2026-12-25")) }
            // 받기에 실패하면 화면에 알린다.
            meals.refresh(force = true)
            assertFalse(meals.snapshot().isNull("error"))
        } finally { root.deleteRecursively() }
    }

    @Test fun schoolToolsExposeReadOnlyMenuTool() {
        val root = Files.createTempDirectory("meals-spec").toFile()
        val paths = AppPaths(root)
        try {
            val agenda = Agenda(root)
            val materials = Materials(paths, SecretVault(paths.secrets))
            val tools = SchoolTools(materials, SchoolFeatures(paths, materials, agenda), agenda, paths, null, Meals(root, { d, n -> menu(d, n) }))
            val spec = tools.specs().single { it.getString("name") == "snu_menu" }
            assertTrue(spec.getJSONObject("annotations").getBoolean("readOnlyHint"))
            assertFalse("snu_menu" in SchoolTools(materials, SchoolFeatures(paths, materials, agenda), agenda, paths).names())
        } finally { root.deleteRecursively() }
    }
}
