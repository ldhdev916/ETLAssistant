package kr.snu.etlassistant.meal

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** 학식 알림 설정(앱 내부 SharedPreferences `meal_settings`). */
class MealSettingsStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("meal_settings", Context.MODE_PRIVATE)

    fun load(): MealSettings = MealSettings.fromJson(prefs.getString(KEY, null))

    /** 저장하고 알림 예약을 다시 맞춘다. */
    fun save(s: MealSettings) {
        prefs.edit().putString(KEY, s.toJson().toString()).commit()
        runCatching { MealScheduler.apply(app) }
    }

    fun update(block: (MealSettings) -> MealSettings) = save(block(load()))

    private companion object {
        const val KEY = "settings"
    }
}

/**
 * 받아 둔 메뉴(앱 내부 SharedPreferences `meal_cache`, 날짜마다 JSON). 어제~3일 뒤만 남긴다.
 * 알림 수신기는 이것만 읽는다(네트워크 없음).
 */
class MealCache(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("meal_cache", Context.MODE_PRIVATE)

    @Synchronized fun load(date: LocalDate): DayMenu? = DayMenu.fromJson(prefs.getString("day:$date", null))?.takeIf { it.date == date }

    @Synchronized fun lastAttempt(date: LocalDate): Long = prefs.getLong("attempt:$date", 0L)

    @Synchronized fun markAttempt(date: LocalDate, nowMs: Long) { prefs.edit().putLong("attempt:$date", nowMs).apply() }

    @Synchronized fun save(menu: DayMenu, today: LocalDate) {
        val e = prefs.edit().putString("day:${menu.date}", menu.toJson().toString())
        // 오래된 날짜 정리.
        for (k in prefs.all.keys) {
            val d = runCatching { LocalDate.parse(k.substringAfter(':')) }.getOrNull() ?: continue
            if (d.isBefore(today.minusDays(1)) || d.isAfter(today.plusDays(3))) e.remove(k)
        }
        e.commit()
    }

    @Synchronized fun clear() { prefs.edit().clear().apply() }
}

/** 메뉴 받기(네트워크). 알림 수신기에서는 부르지 않는다. */
object MealRefresh {
    data class Result(val fetched: Int, val failed: Int, val lastError: String?)

    private val zone: ZoneId get() = ZoneId.of("Asia/Seoul")

    /**
     * 오늘·내일 메뉴를 필요하면 받는다([MealPlan.needsFetch]). [force]면 시도 간격을 무시한다(화면의 새로고침).
     * 끝나면 알람을 다시 맞춘다.
     */
    fun refresh(context: Context, force: Boolean = false, dates: List<LocalDate>? = null, now: Instant = Instant.now()): Result {
        val app = context.applicationContext
        val cache = MealCache(app)
        val today = now.atZone(zone).toLocalDate()
        var fetched = 0
        var failed = 0
        var lastError: String? = null
        for (d in dates ?: MealPlan.prefetchDates(now, zone)) {
            val nowMs = System.currentTimeMillis()
            if (!force && !MealPlan.needsFetch(cache.load(d), d, today, nowMs, cache.lastAttempt(d))) continue
            cache.markAttempt(d, nowMs)
            try {
                cache.save(MealClient.fetch(d, nowMs), today)
                fetched++
            } catch (e: MealException) {
                failed++
                lastError = e.message
                log("[meal] $d 받기 실패: ${e.message}")
            } catch (e: Exception) {
                failed++
                lastError = "메뉴를 받지 못했어요(${e.javaClass.simpleName})"
                log("[meal] $d 받기 실패: ${e.javaClass.simpleName}")
            }
        }
        if (fetched > 0) log("[meal] 메뉴 ${fetched}일치 받음")
        runCatching { MealAlarm.rearm(app) }
        return Result(fetched, failed, lastError)
    }

    /** 한 날짜: 캐시가 충분히 새로우면 그것, 아니면 받는다(비서 도구·화면). 받지 못하면 오래된 캐시라도 준다. */
    fun get(context: Context, date: LocalDate, now: Instant = Instant.now()): DayMenu {
        val app = context.applicationContext
        val cache = MealCache(app)
        val cached = cache.load(date)
        val today = now.atZone(zone).toLocalDate()
        if (cached != null && !MealPlan.needsFetch(cached, date, today, System.currentTimeMillis(), 0L)) return cached
        return try {
            val nowMs = System.currentTimeMillis()
            cache.markAttempt(date, nowMs)
            MealClient.fetch(date, nowMs).also { cache.save(it, today) }
        } catch (e: MealException) {
            cached ?: throw e
        }
    }

    private fun log(s: String) = runCatching { kr.snu.etlassistant.phase0.CodexRunner.log.line(s) }
}

/** 메뉴 미리 받기 작업. 네트워크 제약 없이 예약한다(삼성 앱 얼림 등으로 CONNECTED 작업이 아예 안 도는 문제, NotifyScheduler 참고). */
class MealRefreshWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        if (!MealSettingsStore(applicationContext).load().active) return Result.success()
        val r = MealRefresh.refresh(applicationContext)
        return if (r.failed > 0 && r.fetched == 0 && runAttemptCount < 2) Result.retry() else Result.success()
    }
}

/**
 * 학식 알림 예약: 메뉴 미리 받기(6시간마다) + 다음 끼니 알람. 설정이 바뀔 때·앱 시작·재부팅·시각 변경 때 부른다(멱등).
 * 꺼져 있으면 둘 다 거둔다.
 */
object MealScheduler {
    private const val PERIODIC = "meal-refresh"
    private const val SOON = "meal-refresh-soon"

    fun apply(context: Context) {
        val app = context.applicationContext
        val wm = WorkManager.getInstance(app)
        if (MealSettingsStore(app).load().active) {
            val req = PeriodicWorkRequestBuilder<MealRefreshWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
                .setConstraints(Constraints.NONE)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(SOON)
        }
        MealAlarm.rearm(app)
    }

    /** 곧 한 번 받기(앱을 열 때·설정을 바꿀 때·알림 뒤). 앱이 앞에 있으면 네트워크가 될 때 돈다. */
    fun refreshSoon(context: Context, needNetwork: Boolean = true) {
        val app = context.applicationContext
        if (!MealSettingsStore(app).load().active) return
        val req = OneTimeWorkRequestBuilder<MealRefreshWorker>()
            .setConstraints(if (needNetwork) Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build() else Constraints.NONE)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(SOON, ExistingWorkPolicy.KEEP, req)
    }
}
