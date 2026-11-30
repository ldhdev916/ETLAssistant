package kr.snu.etlassistant.meal

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 학식 메뉴 화면(2026-11-30): 서랍 → "학식", 학식 알림을 누를 때, 설정 → 학식 알림 → 오늘 메뉴 보기.
 * 오늘/내일, 아침/점심/저녁을 고르고 자주 가는 식당을 먼저, 그다음 다른 식당을 보인다. 받아 둔 메뉴를 바로 보이고 오래됐으면 뒤에서 새로 받는다.
 */
class MealActivity : AppCompatActivity() {
    private var date by mutableStateOf(LocalDate.now(MealAlarm.zone))
    private var meal by mutableStateOf(defaultMeal())
    private var menus by mutableStateOf<Map<LocalDate, DayMenu>>(emptyMap())
    private var loading by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var settings by mutableStateOf(MealSettings())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyIntent(intent)
        setContent { Screen() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyIntent(intent)
    }

    private fun applyIntent(i: Intent?) {
        val today = LocalDate.now(MealAlarm.zone)
        i?.getStringExtra(EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { !it.isBefore(today) && !it.isAfter(today.plusDays(1)) }?.let { date = it }
        Meal.parse(i?.getStringExtra(EXTRA_MEAL))?.let { meal = it }
    }

    override fun onStart() {
        super.onStart()
        settings = MealSettingsStore(this).load()
        val cache = MealCache(this)
        val today = LocalDate.now(MealAlarm.zone)
        menus = listOf(today, today.plusDays(1)).mapNotNull { d -> cache.load(d)?.let { d to it } }.toMap()
        load(date, force = false)
    }

    private fun load(d: LocalDate, force: Boolean) {
        if (loading) return
        val cached = menus[d]
        val today = LocalDate.now(MealAlarm.zone)
        if (!force && cached != null && !MealPlan.needsFetch(cached, d, today, System.currentTimeMillis(), 0L)) return
        loading = true
        error = null
        Thread {
            val result = runCatching {
                if (force) {
                    MealRefresh.refresh(this, force = true, dates = listOf(d)).lastError?.let { throw MealException(it) }
                    MealCache(this).load(d) ?: throw MealException("메뉴를 받지 못했어요")
                } else MealRefresh.get(this, d)
            }
            runOnUiThread {
                loading = false
                result.onSuccess { menus = menus + (d to it) }
                result.onFailure { e -> error = (e as? MealException)?.message ?: "메뉴를 받지 못했어요(${e.javaClass.simpleName})" }
            }
        }.start()
    }

    @Composable
    private fun Screen() {
        DesignSystemTheme {
            val c = DesignSystemTheme.colors
            val t = DesignSystemTheme.typography
            val today = LocalDate.now(MealAlarm.zone)
            val menu = menus[date]
            val favorites = settings.restaurants
            val all = menu?.restaurants.orEmpty().filter { it.entry(meal) != null }
            val fav = favorites.mapNotNull { id -> all.firstOrNull { it.id == id } }
            val others = all.filter { it.id !in favorites }
            Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary).systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "뒤로", tint = c.foregroundNeutralPrimary) }
                    Text("학식", style = t.title2Bold, color = c.foregroundNeutralPrimary, modifier = Modifier.padding(start = 4.dp).weight(1f))
                    if (loading) WantedCircularProgressIndicator()
                    else IconButton(onClick = { load(date, force = true) }) { Icon(Icons.Outlined.Refresh, contentDescription = "메뉴 새로 받기", tint = c.foregroundNeutralSecondary) }
                    IconButton(onClick = { startActivity(Intent(this@MealActivity, MealSettingsActivity::class.java)) }) {
                        Icon(Icons.Outlined.Settings, contentDescription = "학식 알림 설정", tint = c.foregroundNeutralSecondary)
                    }
                }
                Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in listOf(today, today.plusDays(1))) {
                        WantedChip(text = "${MealText.dayLabel(d, today)} ${d.monthValue}/${d.dayOfMonth}(${"월화수목금토일"[d.dayOfWeek.value - 1]})", isActive = date == d,
                            onClick = { date = d; load(d, force = false) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in Meal.values()) WantedChip(text = m.label, isActive = meal == m, onClick = { meal = m })
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (favorites.isEmpty() || settings.decision != MealDecision.ON) item {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceNeutralSecondary)
                            .clickable { startActivity(Intent(this@MealActivity, MealSettingsActivity::class.java)) }.padding(16.dp)) {
                            Text("자주 가는 식당을 고르면 끼니 시각에 메뉴를 알려 드려요", style = t.body2Medium, color = c.foregroundNeutralPrimary)
                            Text("눌러서 고르기", style = t.caption1Regular, color = c.foregroundBrandPrimary)
                        }
                    }
                    error?.let { e -> item { Text(e, style = t.caption1Regular, color = c.foregroundNegativePrimary, modifier = Modifier.padding(horizontal = 8.dp)) } }
                    if (menu != null && all.isEmpty()) item {
                        Text(if (menu.restaurants.isEmpty()) "이날 메뉴가 아직 올라오지 않았어요" else "${meal.label} 메뉴가 있는 식당이 없어요",
                            style = t.body1Medium, color = c.foregroundNeutralSecondary, modifier = Modifier.padding(8.dp))
                    }
                    if (menu == null && error == null) item {
                        Text("메뉴를 받는 중이에요", style = t.body1Medium, color = c.foregroundNeutralSecondary, modifier = Modifier.padding(8.dp))
                    }
                    if (fav.isNotEmpty()) {
                        item { SectionTitle("자주 가는 식당") }
                        items(fav, key = { "f:" + it.id }) { RestaurantCard(it, it.entry(meal)!!) }
                    }
                    if (others.isNotEmpty()) {
                        item { SectionTitle(if (fav.isEmpty()) "식당" else "다른 식당") }
                        items(others, key = { "o:" + it.id }) { RestaurantCard(it, it.entry(meal)!!) }
                    }
                    if (menu != null) item {
                        val at = Instant.ofEpochMilli(menu.fetchedAt).atZone(MealAlarm.zone)
                        Text("출처: ${MealClient.SOURCE} · ${at.format(DateTimeFormatter.ofPattern("M/d HH:mm"))}에 받음 · (#)는 주메뉴에 고기가 없다는 생협 표기예요",
                            style = t.caption1Regular, color = c.foregroundNeutralTertiary, modifier = Modifier.padding(8.dp))
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    @Composable
    private fun SectionTitle(text: String) {
        Text(text, style = DesignSystemTheme.typography.caption1Bold, color = DesignSystemTheme.colors.foregroundNeutralSecondary,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp))
    }

    @Composable
    private fun RestaurantCard(r: RestaurantMenu, e: MealEntry) {
        val c = DesignSystemTheme.colors
        val t = DesignSystemTheme.typography
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceNeutralSecondary).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.name, style = t.body1Bold, color = c.foregroundNeutralPrimary, modifier = Modifier.weight(1f))
                Text(MealRestaurants.area(r.id).label, style = t.caption1Regular, color = c.foregroundNeutralTertiary)
            }
            val time = listOfNotNull(e.hours?.let { "운영 $it" }, e.busy?.let { "혼잡 $it" }).joinToString(" · ")
            if (time.isNotEmpty()) Text(time, style = t.caption1Regular, color = c.foregroundNeutralSecondary)
            Spacer(Modifier.height(8.dp))
            for (i in e.items) {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(i.name + if (i.noMeat) " (#)" else "", style = t.body2Regular, color = c.foregroundNeutralPrimary, modifier = Modifier.weight(1f))
                    i.price?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(MealText.price(it), style = t.body2Medium, color = c.foregroundNeutralSecondary)
                    }
                }
            }
            for (n in e.notes) Text(n, style = t.caption1Regular, color = c.foregroundNeutralTertiary)
        }
    }

    companion object {
        /** NotificationPoster의 학식 알림 엑스트라와 같은 이름. */
        const val EXTRA_DATE = "meal_date"
        const val EXTRA_MEAL = "meal_key"

        /** 지금 시각에 맞는 끼니: 10시 전 아침, 15시 전 점심, 그 뒤 저녁. */
        fun defaultMeal(now: LocalTime = LocalTime.now(MealAlarm.zone)): Meal = when {
            now.isBefore(LocalTime.of(10, 0)) -> Meal.BREAKFAST
            now.isBefore(LocalTime.of(15, 0)) -> Meal.LUNCH
            else -> Meal.DINNER
        }

        fun intent(context: Context): Intent = Intent(context, MealActivity::class.java)
    }
}
