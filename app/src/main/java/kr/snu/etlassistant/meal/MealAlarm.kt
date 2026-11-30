package kr.snu.etlassistant.meal

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import kr.snu.etlassistant.notify.Channel
import kr.snu.etlassistant.notify.DeadlineAlarm
import kr.snu.etlassistant.notify.Notice
import kr.snu.etlassistant.notify.NoticeDelivery
import kr.snu.etlassistant.notify.NotifySchedule
import kr.snu.etlassistant.notify.NotifySettingsStore
import kr.snu.etlassistant.notify.NotifyState
import kr.snu.etlassistant.notify.NotifyStateStore
import kr.snu.etlassistant.notify.Plan
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 끼니 알람. 다음 끼니 시각에 알람 하나만 건다(정확한 알람 허용이면 정확히, 아니면 부정확, [DeadlineAlarm]과 같은 규칙).
 * 수신기는 받아 둔 메뉴([MealCache])만 읽어 알림을 게시하고, 메뉴 받기는 별도 작업([MealScheduler.refreshSoon])으로 넘긴다.
 */
object MealAlarm {
    private const val REQUEST_CODE = 43
    private const val PREFS = "meal_alarm"
    private const val KEY_TARGET = "target"

    val zone: ZoneId get() = ZoneId.of("Asia/Seoul")

    /** 다음 알람을 다시 맞춘다. 늦어서 아직 안 보낸 끼니(유예 시간 안)가 있으면 바로 수신기를 부른다. */
    @Synchronized
    fun rearm(context: Context, now: Instant = Instant.now()) {
        val app = context.applicationContext
        val s = MealSettingsStore(app).load()
        if (!s.active) {
            schedule(app, null)
            return
        }
        val fired = NotifyStateStore(app).load().fired.keys
        if (MealPlan.due(s, now, zone, fired).isNotEmpty()) app.sendBroadcast(Intent(app, MealAlarmReceiver::class.java))
        schedule(app, MealPlan.nextAt(s, now, zone))
    }

    @SuppressLint("ScheduleExactAlarm")
    @Synchronized
    private fun schedule(app: Context, at: Instant?) {
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (at == null) {
            prefs.edit().remove(KEY_TARGET).commit()
            am.cancel(pendingIntent(app))
            return
        }
        prefs.edit().putLong(KEY_TARGET, at.toEpochMilli()).commit()
        val request = NotifySchedule.nextAlarm(System.currentTimeMillis(), at.toEpochMilli(), DeadlineAlarm.canScheduleExact(app))
        if (request.exact) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, request.atMillis, pendingIntent(app))
                return
            } catch (_: SecurityException) {
                // 확인과 호출 사이에 특별 접근이 거둬질 수 있다.
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, request.atMillis, pendingIntent(app))
    }

    private fun pendingIntent(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, REQUEST_CODE, Intent(app, MealAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 보낼 끼니의 알림 계획(순수에 가깝게: 캐시를 읽는 함수를 받는다). 메뉴가 없으면 기록만 하고 보내지 않는다. */
    internal fun plan(s: MealSettings, state: NotifyState, now: Instant, menuOf: (java.time.LocalDate) -> DayMenu?): Plan {
        val today = now.atZone(zone).toLocalDate()
        val notices = mutableListOf<Notice>()
        val silent = mutableListOf<String>()
        for (slot in MealPlan.due(s, now, zone, state.fired.keys)) {
            val t = MealText.notice(slot.meal, menuOf(slot.date), s.restaurants, today)
            if (t == null) { silent += slot.key; continue }
            notices += Notice(
                channel = Channel.MEAL, title = t.title, text = t.text, bigText = t.bigText,
                tag = slot.key, firedKeys = listOf(slot.key), mealDate = slot.date.toString(), mealKey = slot.meal.key,
            )
        }
        return Plan(notices, silent)
    }

    /** 수신기: 받아 둔 메뉴로 게시 → 다음 알람. 네트워크·위젯 갱신 없음. */
    internal fun onFired(context: Context, now: Instant = Instant.now()) {
        val app = context.applicationContext
        val s = MealSettingsStore(app).load()
        if (s.active) {
            val cache = MealCache(app)
            NoticeDelivery.deliver(app, NotifySettingsStore(app).load(), now) { state -> plan(s, state, now, cache::load) }
        }
        if (!Thread.currentThread().isInterrupted) {
            schedule(app, MealPlan.nextAt(s, now, zone))
            // 다음 끼니 전에 메뉴를 새로 받아 둔다(미룰 수 있는 작업).
            runCatching { MealScheduler.refreshSoon(app, needNetwork = false) }
        }
    }
}

class MealAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val done = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val wakeLock = context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "youngmin:meal")
        runCatching { wakeLock?.acquire(9_000L) }
        fun finish() {
            if (done.compareAndSet(false, true)) {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                pending.finish()
            }
        }
        lateinit var timeout: Runnable
        val thread = Thread({
            try {
                runCatching { MealAlarm.onFired(context.applicationContext) }
            } finally {
                handler.removeCallbacks(timeout)
                finish()
            }
        }, "meal-delivery")
        timeout = Runnable { thread.interrupt(); finish() }
        handler.postDelayed(timeout, 8_000L)
        thread.start()
    }
}
