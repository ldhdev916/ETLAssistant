package kr.snu.etlassistant.meal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class MealParserTest {
    private val date = LocalDate.parse(MealTestFixture.DATE)
    private val menu = MealParser.parse(MealTestFixture.HTML, date, 1000L)

    @Test fun readsAllRestaurantsWithStableIds() {
        assertEquals(13, menu.restaurants.size)
        assertEquals(
            listOf("student_center", "jahayeon_3f", "jahayeon_2f", "art", "dure_midam", "dongwon", "dorm", "cafeteria3", "b302", "b301", "burger", "eng_snack", "b220"),
            menu.restaurants.map { it.id },
        )
        val sc = menu.restaurant("student_center")!!
        assertEquals("학생회관식당", sc.name)
        assertEquals("880-5543", sc.phone)
        assertEquals("220동식당", menu.restaurant("b220")!!.name) // 앞의 "* " 제거
        assertEquals(date, menu.date)
        assertEquals(1000L, menu.fetchedAt)
    }

    @Test fun parsesItemsPricesHoursAndNoMeat() {
        val lunch = menu.restaurant("student_center")!!.entry(Meal.LUNCH)!!
        assertEquals(listOf("핫커리치킨텐더", "콩나물밥&양념장", "병천식순대국밥"), lunch.items.map { it.name })
        assertEquals(listOf(6000, 3000, 6000), lunch.items.map { it.price })
        assertEquals(listOf(false, true, false), lunch.items.map { it.noMeat })
        assertEquals("11:00~14:30", lunch.hours)
        assertEquals("11:50~12:20", lunch.busy)
        assertEquals("08:00~10:00", menu.restaurant("student_center")!!.entry(Meal.BREAKFAST)!!.hours)
    }

    @Test fun emptyAndNoteOnlyCellsHaveNoMenu() {
        // 자하연 3층 저녁은 "※ 저녁 단체예약문의"뿐, 아침은 빈 칸.
        val j3 = menu.restaurant("jahayeon_3f")!!
        assertNull(j3.entry(Meal.DINNER))
        assertNull(j3.entry(Meal.BREAKFAST))
        assertTrue(j3.meals.getValue(Meal.DINNER).notes.single().contains("단체예약"))
        // 동원관 저녁은 빈 칸.
        assertNull(menu.restaurant("dongwon")!!.entry(Meal.DINNER))
        // 기숙사의 &nbsp; 줄은 메뉴가 아니다.
        assertEquals(listOf("목살김치찌개"), menu.restaurant("dorm")!!.entry(Meal.LUNCH)!!.items.map { it.name })
    }

    @Test fun buffetNotesAndCornerHours() {
        val j3 = menu.restaurant("jahayeon_3f")!!.entry(Meal.LUNCH)!!
        assertTrue(j3.items.any { it.name == "메추리알장조림" && it.price == null })
        // 두 줄에 걸친 꺾쇠 안내는 메모 하나.
        assertTrue(j3.notes.any { it.startsWith("뷔페 특성상") && it.endsWith("양해 부탁드립니다") })
        assertFalse(j3.items.any { it.name.contains("양해") })
        val art = menu.restaurant("art")!!.entry(Meal.LUNCH)!!
        assertEquals("11:30~14:00, 11:30~13:00", art.hours)
        assertEquals(6500, art.items.first().price)
        // ※ 뒤에 공백이 없어도 시간으로 읽는다(두레미담).
        assertEquals("11:00~14:00", menu.restaurant("dure_midam")!!.entry(Meal.LUNCH)!!.hours)
    }

    @Test fun dualPriceUsesFirst() {
        val e = MealParser.entry("한입버거운시그니처버거 : 9,900원 / 12,400원\n화이트어니언치킨버거 : 5,900 / 8,400원\n세트 = 16,700원")
        assertEquals(listOf("한입버거운시그니처버거", "화이트어니언치킨버거", "세트"), e.items.map { it.name })
        assertEquals(listOf(9900, 5900, 16700), e.items.map { it.price })
    }

    @Test fun closedLinesAreNotes() {
        val e = MealParser.entry("금일 휴무\n※ 운영시간 : 11:00~14:00")
        assertFalse(e.hasMenu)
        assertEquals(listOf("금일 휴무"), e.notes)
    }

    @Test fun rejectsOtherDateAndMissingTable() {
        try {
            MealParser.parse(MealTestFixture.HTML, date.plusDays(1), 0L); fail()
        } catch (e: MealException) {
            assertTrue(e.message!!.contains("다른 날"))
        }
        try {
            MealParser.parse("<html><body>점검 중</body></html>", date, 0L); fail()
        } catch (e: MealException) {
            assertTrue(e.message!!.contains("메뉴 표"))
        }
    }

    @Test fun jsonRoundTrip() {
        val back = DayMenu.fromJson(menu.toJson().toString())
        assertNotNull(back)
        assertEquals(menu, back)
    }

    @Test fun restaurantNamesNormalize() {
        assertEquals("cafeteria3" to "3식당", MealRestaurants.idFor("3식당") to MealRestaurants.split("3식당 (880-5545)").first)
        assertEquals("cafeteria3", MealRestaurants.idFor("제3식당"))
        assertEquals("n:새식당", MealRestaurants.idFor("새 식당"))
        assertEquals("새식당", MealRestaurants.name("n:새식당"))
        assertEquals(MealRestaurants.Area.OTHER, MealRestaurants.area("n:새식당"))
        assertTrue(MealRestaurants.matches("student_center", "학생회관식당", "학관"))
        assertTrue(MealRestaurants.matches("b302", "302동식당", "302"))
        assertFalse(MealRestaurants.matches("b301", "301동식당", "302"))
        val groups = MealRestaurants.grouped(listOf("n:새식당" to "새식당"))
        assertEquals(MealRestaurants.Area.values().toList(), groups.map { it.first })
        assertEquals("n:새식당", groups.last().second.last().first)
        assertEquals(13, groups.sumOf { it.second.size } - 1)
    }

    @Test fun unescapesEntities() {
        assertEquals("A&B <C> D", MealParser.text("A&amp;B &lt;C&gt;&nbsp;D"))
        assertEquals("가\n나", MealParser.text("가<br />나"))
    }
}
