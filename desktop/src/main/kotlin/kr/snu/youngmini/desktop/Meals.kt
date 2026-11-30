package kr.snu.youngmini.desktop

import kr.snu.etlassistant.etl.EtlException
import kr.snu.etlassistant.meal.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 학식 메뉴 알림(Windows). 사양은 Android와 같다(공용 `kr.snu.etlassistant.meal`):
 * - 메뉴는 미리 받아 `meal.json`에 날짜별로 두고(어제~3일 뒤), 끼니 시각에는 받아 둔 메뉴만으로 알린다(알림 시각에 받지 않음).
 * - 고르기 전(UNDECIDED)·"안 받을래요"(DECLINED)·식당 없음·켠 끼니 없음이면 보내지 않는다.
 * - 방해 금지는 적용하지 않는다(끼니마다 사용자가 직접 정한 시각, Android와 같음). 그 끼니 메뉴가 없으면 조용히 건너뛴다.
 * 생협 사이트 접속 규칙(HTTPS, 이 호스트만, 리다이렉트 안 따라감, 사설망 거부, 쿠키·토큰 없음)은 [MealClient]가 지킨다.
 */
class Meals(
    root: File,
    private val fetcher: (LocalDate, Long) -> DayMenu = { date, now -> MealClient.fetch(date, now) },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    data class Result(val fetched: Int, val failed: Int, val lastError: String?)

    private val file = File(root, "meal.json")
    private val data = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    private val refreshLock = Any()
    @Volatile var fetching = false
        private set
    var onChange: () -> Unit = {}

    init {
        for (k in listOf("days", "attempts", "fired")) if (!data.has(k)) data.put(k, JSONObject())
    }

    @Synchronized fun settings(): MealSettings = MealSettings.fromJson(data.optJSONObject("settings")?.toString())

    /**
     * 설정 바꾸기(화면에서 온 값만, 모두 선택). decision=ON|DECLINED|UNDECIDED, restaurants=[id], enabled/minutes={breakfast,lunch,dinner},
     * weekends, later=true면 3일 뒤 다시 묻기.
     */
    @Synchronized fun update(o: JSONObject) {
        val old = settings()
        var s = old
        if (o.has("decision")) s = s.copy(decision = MealDecision.valueOf(o.getString("decision")))
        if (o.has("restaurants")) {
            val a = o.getJSONArray("restaurants")
            val ids = (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() }.distinct()
            require(ids.size <= 40 && ids.all { it.length <= 80 && it.none { c -> c < ' ' } })
            s = s.copy(restaurants = ids)
        }
        o.optJSONObject("enabled")?.let { en ->
            s = s.copy(enabled = Meal.values().associateWith { m -> if (en.has(m.key)) en.getBoolean(m.key) else s.isOn(m) })
        }
        o.optJSONObject("minutes")?.let { mi ->
            s = s.copy(minutes = Meal.values().associateWith { m ->
                if (mi.has(m.key)) mi.getInt(m.key).also { require(it in 0..1439) } else s.minuteOf(m)
            })
        }
        if (o.has("weekends")) s = s.copy(weekends = o.getBoolean("weekends"))
        if (o.optBoolean("later")) s = s.copy(askAfter = clock() + LATER_MS)
        if (s == old) return
        data.put("settings", s.toJson())
        // 바꾼 순간보다 앞선 끼니는 보내지 않는다(11:45에 점심 11:30을 켜면 바로 오지 않게; Android의 다음 알람 예약과 같은 결과).
        data.put("armedAt", clock())
        commit()
    }

    @Synchronized fun cached(date: LocalDate): DayMenu? =
        DayMenu.fromJson(data.getJSONObject("days").optJSONObject(date.toString())?.toString())?.takeIf { it.date == date }

    @Synchronized private fun lastAttempt(date: LocalDate) = data.getJSONObject("attempts").optLong(date.toString())

    @Synchronized private fun markAttempt(date: LocalDate, now: Long) { data.getJSONObject("attempts").put(date.toString(), now); commit() }

    @Synchronized private fun save(menu: DayMenu, today: LocalDate) {
        val days = data.getJSONObject("days")
        days.put(menu.date.toString(), menu.toJson())
        for (k in listOf("days", "attempts")) {
            val o = data.getJSONObject(k)
            o.keys().asSequence().toList().forEach { key ->
                val d = runCatching { LocalDate.parse(key) }.getOrNull()
                if (d == null || d.isBefore(today.minusDays(1)) || d.isAfter(today.plusDays(3))) o.remove(key)
            }
        }
        data.remove("error")
        commit()
    }

    /** 오늘·내일(또는 [dates]) 메뉴를 필요하면 받는다([MealPlan.needsFetch]). [force]면 시도 간격을 무시한다(새로고침). */
    fun refresh(force: Boolean = false, dates: List<LocalDate>? = null): Result = synchronized(refreshLock) {
        val now = Instant.ofEpochMilli(clock())
        val today = now.atZone(ZONE).toLocalDate()
        var fetched = 0
        var failed = 0
        var lastError: String? = null
        val wanted = (dates ?: MealPlan.prefetchDates(now, ZONE)).filter { force || MealPlan.needsFetch(cached(it), it, today, clock(), lastAttempt(it)) }
        if (wanted.isEmpty()) return@synchronized Result(0, 0, null)
        fetching = true
        onChange()
        try {
            for (d in wanted) {
                val at = clock()
                markAttempt(d, at)
                try {
                    save(fetcher(d, at), today)
                    fetched++
                } catch (e: MealException) {
                    failed++
                    lastError = e.message
                } catch (e: Exception) {
                    failed++
                    lastError = "메뉴를 받지 못했어요. 인터넷 연결을 확인해 주세요."
                }
            }
        } finally {
            fetching = false
            synchronized(this) { if (lastError != null && fetched == 0) data.put("error", lastError) else data.remove("error"); commit() }
        }
        Result(fetched, failed, lastError)
    }

    /** 한 날짜: 받아 둔 메뉴가 충분히 새로우면 그것, 아니면 받는다(비서 도구·화면). 받지 못하면 오래된 메뉴라도 준다. */
    fun get(date: LocalDate): DayMenu {
        val today = Instant.ofEpochMilli(clock()).atZone(ZONE).toLocalDate()
        val old = cached(date)
        if (old != null && !MealPlan.needsFetch(old, date, today, clock(), 0L)) return old
        return synchronized(refreshLock) {
            try {
                val at = clock()
                markAttempt(date, at)
                fetcher(date, at).also { save(it, today) }
            } catch (e: MealException) {
                old ?: throw e
            }
        }
    }

    /** 비서 도구 `snu_menu`(읽기 전용). */
    fun tool(args: JSONObject): JSONObject = try {
        val today = Instant.ofEpochMilli(clock()).atZone(ZONE).toLocalDate()
        val date = MealToolLogic.date(args.optString("date", ""), today)
        val meal = MealToolLogic.meal(args.optString("meal", ""))
        MealToolLogic.result(get(date), meal, args.optString("restaurant", "").ifBlank { null }, settings().restaurants)
    } catch (e: MealException) {
        throw EtlException(e.message ?: "학식 메뉴를 받지 못했어요")
    }

    /** 지금 보낼 끼니 알림(받아 둔 메뉴만). 보냈거나 메뉴가 없어 건너뛴 끼니는 기록해 다시 보지 않는다. */
    @Synchronized fun due(): List<MealText.Text> {
        val s = settings()
        if (!s.active) return emptyList()
        val now = Instant.ofEpochMilli(clock())
        val fired = data.getJSONObject("fired")
        val armedAt = data.optLong("armedAt")
        val slots = MealPlan.due(s, now, ZONE, fired.keySet()).filter { it.at.toEpochMilli() >= armedAt }
        if (slots.isEmpty()) return emptyList()
        val today = now.atZone(ZONE).toLocalDate()
        val out = slots.mapNotNull { slot ->
            fired.put(slot.key, now.toEpochMilli())
            MealText.notice(slot.meal, cached(slot.date), s.restaurants, today)
        }
        fired.keys().asSequence().toList().forEach { if (now.toEpochMilli() - fired.optLong(it) > 14 * 86_400_000L) fired.remove(it) }
        commit()
        return out
    }

    /** 화면에 보낼 상태: 설정, 식당 묶음, 오늘·내일 받아 둔 메뉴, 지금 물어볼지. */
    @Synchronized fun snapshot(): JSONObject {
        val s = settings()
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate()
        val days = listOf(today, today.plusDays(1)).map { d ->
            JSONObject().put("date", d.toString()).put("label", MealText.dayLabel(d, today)).put("menu", cached(d)?.toJson() ?: JSONObject.NULL)
        }
        val extra = days.flatMap { day -> cached(LocalDate.parse(day.getString("date")))?.restaurants.orEmpty().map { it.id to it.name } }
        val groups = JSONArray(MealRestaurants.grouped(extra).map { (area, rows) ->
            JSONObject().put("area", area.label).put("restaurants", JSONArray(rows.map { (id, name) -> JSONObject().put("id", id).put("name", name) }))
        })
        return JSONObject()
            .put("settings", s.toJson())
            .put("active", s.active)
            .put("summary", MealText.summary(s))
            .put("askNow", s.decision == MealDecision.UNDECIDED && s.askAfter <= now)
            .put("groups", groups)
            .put("days", JSONArray(days))
            .put("fetching", fetching)
            .put("error", data.optString("error").ifBlank { null } ?: JSONObject.NULL)
            .put("source", MealClient.SOURCE)
    }

    private fun commit() {
        atomicWrite(file, data.toString().toByteArray(Charsets.UTF_8))
        onChange()
    }

    companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
        const val LATER_MS = 3 * 86_400_000L
    }
}
