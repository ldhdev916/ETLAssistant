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
        // 생협 페이지의 PHP식 이스케이프(addslashes)
        assertEquals("버거운's \"세트\" a\\b", MealParser.text("버거운\\'s \\\"세트\\\" a\\\\b"))
    }

    @Test fun fixtureRowsFromRealPage() {
        // 2026-11-30 페이지에도 있던 두 줄: 콜론 없는 운영시간, 이스케이프된 따옴표.
        assertEquals("11:30~13:30", menu.restaurant("b301")!!.entry(Meal.LUNCH)!!.hours)
        assertEquals("<버거운's 실속세트 메뉴>", menu.restaurant("burger")!!.entry(Meal.LUNCH)!!.items.first().name)
        assertEquals("11:00~18:30", menu.restaurant("eng_snack")!!.entry(Meal.LUNCH)!!.hours)
    }

    /** 2026-12-01 실제 페이지(https://snuco.snu.ac.kr/foodmenu/?date=2026-12-01)에서 문제가 된 칸만 줄인 것. */
    private val dec1 = """
<input type="date" name="date" class="datetime" value="2026-12-01">
<table class="menu-table"><tbody>
<tr>
  <td class="title">
  301동식당 (889-8955)  </td>
  <td class="breakfast"></td>
  <td class="lunch">&lt;식사&gt;<br />
중국식볶음밥&amp;자장소스 : 6,500원<br />
※ 운영시간 11:30~13:30<br />
<br />
&lt;TAKE-OUT&gt;<br />
헬스팩 : 6,000원<br />
※ 운영시간 : 10:30~16:00<br />
<br />
&lt;301동1층${' '} 교직원전용식당&gt;<br />
뚝배기김치우동&amp;유부초밥&amp;돈가스:${' '} 9,000원<br />
※ 교직원이용시간 : 11:30~12:15<br />
※ 학생 및 대학원생 이용시간${' '} 12:15~13:30</td>
  <td class="dinner"></td>
</tr>
<tr>
  <td class="title">
  * 버거운버거 (878-9288)  </td>
  <td class="breakfast"></td>
  <td class="lunch">&lt;버거운\'s 실속세트 메뉴&gt;<br />
<br />
한입떡말이 세트 - 눈꽃치즈떡볶이 + 김말이 10조각 = 6,900원<br />
<br />
쉬림프치즈베이크 : 5.900원 / 8,400원<br />
&lt; 위 메뉴외에도 다양한 메뉴가 준비되어 있습니다&gt;<br />
<br />
※ 운영시간 : 학기중 평일, 주말 09 ~ 20시 / 라스트오더 19시:40분&lt;버거운\'s 실속세트 메뉴&gt;<br />
<br />
한입떡말이 세트 - 눈꽃치즈떡볶이 + 김말이 10조각 = 6,900원<br />
<br />
쉬림프치즈베이크 : 5.900원 / 8,400원<br />
&lt; 위 메뉴외에도 다양한 메뉴가 준비되어 있습니다&gt;<br />
<br />
※ 운영시간 : 학기중 평일, 주말 09 ~ 20시 / 라스트오더 19시:40분</td>
  <td class="dinner"></td>
</tr>
<tr>
  <td class="title">
  * 공대간이식당 (889-8956)  </td>
  <td class="breakfast"></td>
  <td class="lunch">호구세트 : 8,3000 원<br />
※ 운영시간 : 11 : 00 ~ 18 : 30</td>
  <td class="dinner"></td>
</tr>
<tr>
  <td class="title">
  * 220동식당 (887-1123)  </td>
  <td class="breakfast"></td>
  <td class="lunch">유부우동 : 5,500원<br />
※ 운영 시간 9 : 30 ~ 19 : 00<br />
※ 라스트 오더 18 : 45</td>
  <td class="dinner"></td>
</tr>
</tbody></table>
""".trimIndent()

    @Test fun realPageQuirksOf20261201() {
        val m = MealParser.parse(dec1, LocalDate.parse("2026-12-01"), 0L)
        // 콜론 없는 "※ 운영시간 11:30~13:30"의 시작 시각이 잘리지 않는다(예전 "30~13:30").
        val b301 = m.restaurant("b301")!!.entry(Meal.LUNCH)!!
        assertEquals("11:30~13:30, 10:30~16:00", b301.hours)
        assertEquals(9000, b301.items.single { it.name.startsWith("뚝배기김치우동") }.price)
        // 이용시간 안내는 메모로 남고, 줄 안의 줄바꿈 없는 공백(NBSP)은 한 칸으로.
        assertEquals(listOf("교직원이용시간 : 11:30~12:15", "학생 및 대학원생 이용시간 12:15~13:30"), b301.notes)
        assertTrue(b301.items.any { it.name == "<301동1층 교직원전용식당>" })

        val burger = m.restaurant("burger")!!.entry(Meal.LUNCH)!!
        // 역슬래시가 남지 않는다(예전 "<버거운\'s 실속세트 메뉴>").
        assertEquals("<버거운's 실속세트 메뉴>", burger.items.first().name)
        assertFalse(burger.items.any { it.name.contains('\\') })
        // 시간 줄 끝에 붙은 다음 머리글은 떼고, 두 번 붙어 온 메뉴판은 한 번만.
        assertEquals("학기중 평일, 주말 09~20시 / 라스트오더 19시:40분", burger.hours)
        assertEquals(listOf("<버거운's 실속세트 메뉴>", "한입떡말이 세트 - 눈꽃치즈떡볶이 + 김말이 10조각", "쉬림프치즈베이크"), burger.items.map { it.name })
        // "5.900원 / 8,400원" → 앞 값(마침표 자릿수 구분).
        assertEquals(listOf(null, 6900, 5900), burger.items.map { it.price })
        assertEquals(listOf("위 메뉴외에도 다양한 메뉴가 준비되어 있습니다"), burger.notes)

        val snack = m.restaurant("eng_snack")!!.entry(Meal.LUNCH)!!
        assertEquals("11:00~18:30", snack.hours)
        // 틀린 값("8,3000 원")을 엉뚱하게 3,000원으로 읽지 않고 줄 그대로 둔다.
        assertEquals(MenuItem("호구세트 : 8,3000 원", null), snack.items.single())

        val b220 = m.restaurant("b220")!!.entry(Meal.LUNCH)!!
        assertEquals("9:30~19:00", b220.hours)
        assertEquals(listOf("라스트 오더 18 : 45"), b220.notes)
    }

    @Test fun hoursLabelWithoutColonNeedsATime() {
        // 콜론 없는 머리말 뒤가 시각이 아니면 시간으로 보지 않는다.
        val e = MealParser.entry("김밥 : 3,000원\n※ 운영시간 변경 안내\n※ 혼잡시간 12:00 ~ 12:30")
        assertNull(e.hours)
        assertEquals("12:00~12:30", e.busy)
        assertEquals(listOf("운영시간 변경 안내"), e.notes)
    }

    @Test fun differentItemsAreNotCollapsed() {
        val e = MealParser.entry("A : 1,000원\nB : 2,000원\nA : 1,000원\nC : 3,000원")
        assertEquals(listOf("A", "B", "A", "C"), e.items.map { it.name })
    }
}
