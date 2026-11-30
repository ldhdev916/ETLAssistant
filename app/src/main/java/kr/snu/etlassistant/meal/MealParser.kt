package kr.snu.etlassistant.meal

import java.time.LocalDate

/** 학식 메뉴를 받거나 읽지 못했다. 메시지는 사용자·비서에게 그대로 보일 수 있다(주소의 쿼리·개인 정보는 넣지 않는다). */
class MealException(message: String) : Exception(message)

/**
 * 생협 식단 페이지(HTML)를 읽는다(2026-11-30 구조).
 *
 * ```
 * <input type="date" name="date" ... value="2026-11-30">
 * <table class="menu-table"><tbody>
 *   <tr><td class="title">학생회관식당 (880-5543)</td>
 *       <td class="breakfast">무쇠고기국백반 : 3,000원<br />…<br />※ 운영시간 : 08:00~10:00</td>
 *       <td class="lunch">…</td><td class="dinner">…</td></tr>
 * ```
 * 칸 안은 `<br />`로 줄을 나눈다. `이름 : 6,000원`은 메뉴, `※ 운영시간`·`※ 혼잡시간`은 시간, 그 밖의 `※`·`<…>` 안내와 휴무 문구는 메모다.
 * 뷔페 반찬처럼 값 없는 줄도 메뉴로 둔다. 페이지가 다른 날짜를 보여 주면(사이트가 날짜를 무시) 잘못된 메뉴를 알리지 않게 오류로 본다.
 */
object MealParser {
    private val TABLE = Regex("<table[^>]*class=\"[^\"]*menu-table[^\"]*\"[^>]*>(.*?)</table>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ROW = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CELL = Regex("<td[^>]*class=\"([^\"]*)\"[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val DATE_INPUT = Regex("<input[^>]*name=\"date\"[^>]*>", RegexOption.IGNORE_CASE)
    private val VALUE = Regex("value=\"(\\d{4}-\\d{2}-\\d{2})\"")
    private const val NUM = "([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{3,6})"
    private val PRICED = Regex("^(.*?)\\s*[:=]?\\s*$NUM\\s*원\\s*$")
    /** "버거 : 9,900원 / 12,400원"(단품/세트) → 앞 값. */
    private val DUAL = Regex("^(.*?)\\s*[:=]\\s*$NUM\\s*원?\\s*/\\s*$NUM\\s*원\\s*$")
    private val CLOSED = Regex("휴무|휴점|휴업|운영\\s*(하지|안|중단)|미운영|운영없음|방학\\s*중|공휴일")

    fun parse(html: String, requested: LocalDate, fetchedAt: Long): DayMenu {
        val shown = DATE_INPUT.find(html)?.value?.let { VALUE.find(it)?.groupValues?.get(1) }
        if (shown != null && shown != requested.toString()) throw MealException("요청한 날짜와 다른 날의 메뉴가 왔어요")
        val table = TABLE.find(html)?.groupValues?.get(1) ?: throw MealException("메뉴 표를 찾지 못했어요(생협 페이지가 바뀌었을 수 있어요)")
        val restaurants = ROW.findAll(table).mapNotNull { row ->
            val cells = CELL.findAll(row.groupValues[1]).associate { it.groupValues[1].trim().lowercase() to it.groupValues[2] }
            val title = cells["title"]?.let { text(it) }?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            if (title == "식당") return@mapNotNull null // 머리글
            val (name, phone) = MealRestaurants.split(title.lines().joinToString(" ") { it.trim() })
            if (name.isEmpty()) return@mapNotNull null
            val meals = Meal.values().mapNotNull { m -> cells[m.key]?.let { m to entry(text(it)) } }.toMap()
            RestaurantMenu(MealRestaurants.idFor(name), name, phone, meals)
        }.distinctBy { it.id }.toList()
        return DayMenu(requested, restaurants, fetchedAt)
    }

    /** 칸 하나 → 한 끼. */
    fun entry(cell: String): MealEntry {
        val items = mutableListOf<MenuItem>()
        val hours = mutableListOf<String>()
        val busy = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var pendingNote: StringBuilder? = null
        for (raw in cell.lines()) {
            val line = raw.replace(Regex("\\s+"), " ").trim()
            if (line.isEmpty()) continue
            // "<뷔페 특성상 … 조기품절" + "가능성이 … 양해 부탁드립니다>"처럼 꺾쇠 안내가 여러 줄로 이어진다.
            pendingNote?.let { sb ->
                sb.append(' ').append(line)
                if (line.endsWith(">")) { notes += sb.toString().trim('<', '>', ' '); pendingNote = null }
                continue
            }
            when {
                line.startsWith("※") -> {
                    val body = line.removePrefix("※").trim()
                    val value = body.substringAfter(':', "").trim()
                    when {
                        body.startsWith("운영시간") && value.isNotEmpty() -> hours += value.replace(Regex("\\s*~\\s*"), "~")
                        body.startsWith("혼잡시간") && value.isNotEmpty() -> busy += value.replace(Regex("\\s*~\\s*"), "~")
                        else -> notes += body
                    }
                }
                line.startsWith("<") && !line.contains('>') -> pendingNote = StringBuilder(line)
                line.startsWith("<") && line.endsWith(">") && line.length > 16 -> notes += line.trim('<', '>', ' ')
                else -> {
                    val m = DUAL.find(line) ?: PRICED.find(line)
                    if (m == null && CLOSED.containsMatchIn(line)) { notes += line; continue }
                    val name = (m?.groupValues?.get(1) ?: line).trim().trimEnd(':', '=').trim()
                    val price = m?.groupValues?.get(2)?.replace(",", "")?.toIntOrNull()
                    val noMeat = name.contains("(#)")
                    val clean = name.replace("(#)", "").replace(Regex("\\s+"), " ").trim()
                    if (clean.isNotEmpty() || price != null) items += MenuItem(clean.ifEmpty { "메뉴" }, price, noMeat)
                }
            }
        }
        pendingNote?.let { notes += it.toString().trim('<', '>', ' ') }
        return MealEntry(items, hours.distinct().joinToString(", ").ifEmpty { null }, busy.distinct().joinToString(", ").ifEmpty { null }, notes)
    }

    /** 칸 HTML → 줄 글(`<br>`은 줄바꿈, 다른 태그는 버리고 엔티티는 풂). */
    fun text(html: String): String = unescape(
        html.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("[\\r\\n]+(?=[^\\n])"), "\n")
            .replace(Regex("<[^>]+>"), "")
    ).lines().joinToString("\n") { it.trim() }

    private fun unescape(s: String): String = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> when (e) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
                else -> m.value
            }
        }
    }
}
