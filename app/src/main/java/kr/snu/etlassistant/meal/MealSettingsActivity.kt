package kr.snu.etlassistant.meal

import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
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
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.input.input.control.CheckBoxState
import com.wanted.android.wanted.design.input.input.control.CheckBoxStyle
import com.wanted.android.wanted.design.input.input.control.WantedCheckBox
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import kr.snu.etlassistant.chat.NotifyUiFormat
import java.time.LocalDate

/**
 * 설정 → 학식 알림(2026-11-30). 켜기, 자주 가는 식당(여러 개), 끼니마다 켜기·시각, 주말. 바꾸면 바로 저장하고 예약을 맞춘다.
 * 식당을 고르면 자동으로 켜진다(채팅 화면의 "식당 고르기"에서 들어온 경우).
 * 아래 "완료"(2026-11-30 사용자 요청)를 누르면 닫힌다. 바꿀 때마다 바로 저장하므로 고른 것이 그대로 남고, 뒤로 가기도 그대로 된다.
 */
class MealSettingsActivity : AppCompatActivity() {
    private val store by lazy { MealSettingsStore(this) }
    private var settings by mutableStateOf(MealSettings())
    private var extra by mutableStateOf<List<Pair<String, String>>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Screen() }
    }

    override fun onStart() {
        super.onStart()
        settings = store.load()
        val cache = MealCache(this)
        val today = LocalDate.now(MealAlarm.zone)
        extra = listOfNotNull(cache.load(today), cache.load(today.plusDays(1)))
            .flatMap { d -> d.restaurants.map { it.id to it.name } }
            .filter { MealRestaurants.info(it.first) == null }
            .distinctBy { it.first }
    }

    private fun save(next: MealSettings) {
        val wasActive = settings.active
        settings = next
        store.save(next)
        if (next.active && !wasActive) MealScheduler.refreshSoon(this)
    }

    private fun pickTime(meal: Meal) {
        val m = settings.minuteOf(meal)
        TimePickerDialog(this, { _, h, min ->
            save(settings.copy(minutes = settings.minutes + (meal to h * 60 + min)))
        }, m / 60, m % 60, DateFormat.is24HourFormat(this)).show()
    }

    @Composable
    private fun Screen() {
        DesignSystemTheme {
            val c = DesignSystemTheme.colors
            val t = DesignSystemTheme.typography
            val s = settings
            val on = s.decision == MealDecision.ON
            val is24h = DateFormat.is24HourFormat(this)
            Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary).systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "뒤로", tint = c.foregroundNeutralPrimary) }
                    Text("학식 알림", style = t.title2Bold, color = c.foregroundNeutralPrimary, modifier = Modifier.padding(start = 4.dp))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                    Text(MEAL_PICK_DESC + " 메뉴는 서울대 생협 사이트에서 미리 받아 둬요(보내는 것은 날짜뿐이에요).",
                        style = t.caption1Regular, color = c.foregroundNeutralSecondary)
                    Spacer(Modifier.height(16.dp))
                    Card {
                        SwitchLine("학식 알림 받기", if (on) MealText.summary(s) else "꺼짐", on) { v ->
                            save(s.copy(decision = if (v) MealDecision.ON else MealDecision.DECLINED))
                        }
                        if (on && s.restaurants.isEmpty()) {
                            Text("아래에서 식당을 하나 이상 골라 주세요.", style = t.caption1Regular, color = c.foregroundCautionaryPrimary)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Card {
                        Text("자주 가는 식당", style = t.body1Medium, color = c.foregroundNeutralPrimary)
                        Spacer(Modifier.height(2.dp))
                        Text("여러 곳을 고를 수 있어요. 고른 식당 중 그 끼니 메뉴가 있는 곳만 알려 드려요.", style = t.caption1Regular, color = c.foregroundNeutralSecondary)
                        Spacer(Modifier.height(12.dp))
                        MealRestaurantPicker(s.restaurants, onToggle = { id ->
                            val list = toggleRestaurant(s.restaurants, id)
                            // 식당을 새로 고르면 켠 것으로 본다.
                            val decision = if (list.size > s.restaurants.size) MealDecision.ON else s.decision
                            save(s.copy(restaurants = list, decision = decision))
                        }, extra = extra)
                    }
                    Spacer(Modifier.height(12.dp))
                    Card {
                        Text("알림 시각", style = t.body1Medium, color = c.foregroundNeutralPrimary)
                        Spacer(Modifier.height(2.dp))
                        Text("메뉴가 없는 날(휴무·방학)은 알리지 않아요. 방해 금지 시간과 상관없이 정한 시각에 와요.", style = t.caption1Regular, color = c.foregroundNeutralSecondary)
                        for (m in Meal.values()) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    SwitchLine(m.label, null, s.isOn(m)) { v -> save(s.copy(enabled = s.enabled + (m to v))) }
                                }
                            }
                            if (s.isOn(m)) {
                                WantedChip(text = NotifyUiFormat.formatTime(s.minuteOf(m), is24h) + " · 바꾸기", isActive = true, onClick = { pickTime(m) })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        SwitchLine("주말에도 받기", "주말에 메뉴가 있는 식당만 알려 드려요", s.weekends) { v -> save(s.copy(weekends = v)) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Card {
                        Row(
                            Modifier.fillMaxWidth().clickable { startActivity(Intent(this@MealSettingsActivity, MealActivity::class.java)) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("오늘 메뉴 보기", style = t.body1Medium, color = c.foregroundNeutralPrimary, modifier = Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.foregroundNeutralSecondary)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("출처: ${MealClient.SOURCE}", style = t.caption1Regular, color = c.foregroundNeutralTertiary)
                    Spacer(Modifier.height(24.dp))
                }
                // 뒤로 가기 말고도 분명히 끝낼 수 있게(첫 실행 안내의 "다음"과 같은 모양). 고를 때마다 이미 저장했으므로 닫기만 한다.
                WantedButton(
                    text = "완료",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    type = ButtonType.PRIMARY,
                    size = ButtonSize.LARGE,
                    variant = ButtonVariant.SOLID,
                    onClick = { finish() },
                )
            }
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DesignSystemTheme.colors.surfaceNeutralSecondary).padding(16.dp),
        content = content,
    )
}

@Composable
private fun SwitchLine(title: String, desc: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = t.body1Medium, color = c.foregroundNeutralPrimary)
            if (desc != null) {
                Spacer(Modifier.height(2.dp))
                Text(desc, style = t.caption1Regular, color = c.foregroundNeutralSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        WantedCheckBox(
            onCheckedChange = onChange,
            style = CheckBoxStyle.Switch,
            checkState = if (checked) CheckBoxState.Checked else CheckBoxState.Unchecked,
        )
    }
}
