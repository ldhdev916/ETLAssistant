package kr.snu.etlassistant.meal

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 서울대 생협 학식 메뉴(2026-11-30). 안드로이드 API에 의존하지 않는다(Windows 백엔드도 그대로 컴파일한다).
 * 원본: `https://snuco.snu.ac.kr/foodmenu/?date=YYYY-MM-DD`의 `table.menu-table`([MealParser]).
 */
enum class Meal(val key: String, val label: String) {
    BREAKFAST("breakfast", "아침"),
    LUNCH("lunch", "점심"),
    DINNER("dinner", "저녁");

    companion object {
        /** `breakfast`/`아침`/`조식` 같은 값. 모르면 null. */
        fun parse(raw: String?): Meal? {
            val s = raw?.trim()?.lowercase()?.ifEmpty { null } ?: return null
            return when (s) {
                "breakfast", "아침", "조식", "morning" -> BREAKFAST
                "lunch", "점심", "중식", "noon" -> LUNCH
                "dinner", "저녁", "석식", "evening" -> DINNER
                else -> null
            }
        }
    }
}

/** 메뉴 한 줄. [price]는 원(없으면 null), [noMeat]은 생협 표기 `(#)`(주메뉴 기준 NO MEAT). */
data class MenuItem(val name: String, val price: Int?, val noMeat: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("price", price ?: JSONObject.NULL).put("no_meat", noMeat)

    companion object {
        fun fromJson(o: JSONObject) = MenuItem(
            o.optString("name"),
            if (o.isNull("price")) null else o.optInt("price"),
            o.optBoolean("no_meat", false),
        )
    }
}

/** 한 식당의 한 끼. [hours]는 운영 시간(코너가 여럿이면 ", "로 이음), [notes]는 `※` 안내·품절 안내 같은 글. */
data class MealEntry(
    val items: List<MenuItem>,
    val hours: String? = null,
    val busy: String? = null,
    val notes: List<String> = emptyList(),
) {
    val hasMenu: Boolean get() = items.isNotEmpty()

    fun toJson(): JSONObject = JSONObject()
        .put("items", JSONArray(items.map { it.toJson() }))
        .put("hours", hours ?: JSONObject.NULL)
        .put("busy", busy ?: JSONObject.NULL)
        .put("notes", JSONArray(notes))

    companion object {
        fun fromJson(o: JSONObject): MealEntry {
            val items = o.optJSONArray("items") ?: JSONArray()
            val notes = o.optJSONArray("notes") ?: JSONArray()
            return MealEntry(
                (0 until items.length()).mapNotNull { items.optJSONObject(it)?.let(MenuItem::fromJson) },
                if (o.isNull("hours")) null else o.optString("hours").ifEmpty { null },
                if (o.isNull("busy")) null else o.optString("busy").ifEmpty { null },
                (0 until notes.length()).map { notes.optString(it) },
            )
        }
    }
}

data class RestaurantMenu(val id: String, val name: String, val phone: String?, val meals: Map<Meal, MealEntry>) {
    fun entry(meal: Meal): MealEntry? = meals[meal]?.takeIf { it.hasMenu }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("phone", phone ?: JSONObject.NULL)
        .put("meals", JSONObject().also { o -> meals.forEach { (m, e) -> o.put(m.key, e.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): RestaurantMenu {
            val meals = o.optJSONObject("meals") ?: JSONObject()
            return RestaurantMenu(
                o.optString("id"), o.optString("name"),
                if (o.isNull("phone")) null else o.optString("phone").ifEmpty { null },
                Meal.values().mapNotNull { m -> meals.optJSONObject(m.key)?.let { m to MealEntry.fromJson(it) } }.toMap(),
            )
        }
    }
}

/** 하루치 메뉴. [fetchedAt]은 받은 시각(epoch millis). 식당이 하나도 없으면 그날 메뉴가 올라오지 않은 것이다. */
data class DayMenu(val date: LocalDate, val restaurants: List<RestaurantMenu>, val fetchedAt: Long) {
    fun restaurant(id: String): RestaurantMenu? = restaurants.firstOrNull { it.id == id }

    /** 어느 식당이든 그 끼니 메뉴가 있는가. */
    fun hasAny(meal: Meal): Boolean = restaurants.any { it.entry(meal) != null }

    fun toJson(): JSONObject = JSONObject()
        .put("date", date.toString())
        .put("fetchedAt", fetchedAt)
        .put("restaurants", JSONArray(restaurants.map { it.toJson() }))

    companion object {
        fun fromJson(raw: String?): DayMenu? = runCatching {
            val o = JSONObject(raw ?: return null)
            val arr = o.optJSONArray("restaurants") ?: JSONArray()
            DayMenu(
                LocalDate.parse(o.getString("date")),
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(RestaurantMenu::fromJson) },
                o.optLong("fetchedAt"),
            )
        }.getOrNull()
    }
}

/**
 * 생협 식당 목록(2026-11-30 생협 페이지의 13곳)과 고르기 화면의 구역 묶음. 구역은 대략적인 위치로 묶은 것이다.
 * 목록에 없는 식당이 새로 생기면 이름 그대로 `n:{이름}` ID로 받아들이고 "그 밖" 구역에 둔다.
 */
object MealRestaurants {
    enum class Area(val label: String) {
        STUDENT_CENTER("학생회관 주변"),
        JAHAYEON("자하연·인문대 쪽"),
        ENGINEERING("공대 쪽"),
        DORM("기숙사 쪽"),
        OTHER("그 밖"),
    }

    data class Info(val id: String, val name: String, val area: Area, val aliases: List<String> = emptyList())

    val ALL: List<Info> = listOf(
        Info("student_center", "학생회관식당", Area.STUDENT_CENTER, listOf("학생회관")),
        Info("cafeteria3", "3식당", Area.STUDENT_CENTER, listOf("제3식당", "75-1동식당")),
        Info("dure_midam", "두레미담", Area.STUDENT_CENTER),
        Info("jahayeon_2f", "자하연식당 2층", Area.JAHAYEON),
        Info("jahayeon_3f", "자하연식당 3층", Area.JAHAYEON),
        Info("art", "예술계식당", Area.JAHAYEON),
        Info("b302", "302동식당", Area.ENGINEERING),
        Info("b301", "301동식당", Area.ENGINEERING),
        Info("eng_snack", "공대간이식당", Area.ENGINEERING),
        Info("b220", "220동식당", Area.ENGINEERING),
        Info("dorm", "기숙사식당", Area.DORM, listOf("919동식당")),
        Info("dongwon", "동원관식당", Area.OTHER),
        Info("burger", "버거운버거", Area.OTHER),
    )

    private fun key(name: String): String = name.replace(Regex("\\s+"), "").lowercase()

    private val byKey: Map<String, Info> = ALL.flatMap { i -> (listOf(i.name) + i.aliases).map { key(it) to i } }.toMap()

    /** "* 220동식당 (887-1123)" → 이름 "220동식당", 전화 "887-1123". */
    fun split(raw: String): Pair<String, String?> {
        val s = raw.replace(' ', ' ').trim().trimStart('*', ' ').trim()
        val m = Regex("^(.*?)\\s*\\(([0-9][0-9\\-]{5,})\\)\\s*$").find(s)
        return if (m != null) m.groupValues[1].trim() to m.groupValues[2] else s to null
    }

    /** 안정적인 식당 ID. 목록에 있으면 그 ID, 없으면 `n:{공백 뺀 이름}`. */
    fun idFor(name: String): String = byKey[key(name)]?.id ?: "n:${key(name)}"

    fun info(id: String): Info? = ALL.firstOrNull { it.id == id }

    fun area(id: String): Area = info(id)?.area ?: Area.OTHER

    fun name(id: String, fallback: String? = null): String = info(id)?.name ?: fallback ?: id.removePrefix("n:")

    /** 고르기 화면: 구역마다 식당(목록 순서). [extra]는 받은 메뉴에만 있는 새 식당(이름 순, "그 밖"에 붙는다). */
    fun grouped(extra: List<Pair<String, String>> = emptyList()): List<Pair<Area, List<Pair<String, String>>>> {
        val known = ALL.map { Triple(it.area, it.id, it.name) }
        val more = extra.filter { (id, _) -> info(id) == null }.distinctBy { it.first }.sortedBy { it.second }.map { Triple(Area.OTHER, it.first, it.second) }
        return Area.values().mapNotNull { a ->
            (known + more).filter { it.first == a }.map { it.second to it.third }.takeIf { it.isNotEmpty() }?.let { a to it }
        }
    }

    /** 이름 일부로 찾기(비서 도구). "학관"·"302" 같은 줄임도 받는다. */
    fun matches(id: String, name: String, query: String): Boolean {
        val q = key(query).ifEmpty { return true }
        if (q == id.lowercase()) return true
        val names = listOf(name) + (info(id)?.let { listOf(it.name) + it.aliases }.orEmpty())
        if (names.any { key(it).contains(q) }) return true
        return q == "학관" && id == "student_center"
    }
}
