package kr.snu.etlassistant.meal

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.theme.DesignSystemTheme

/** 고르기 화면 공통 문구. */
const val MEAL_PICK_DESC = "고른 식당의 학식 메뉴를 끼니 시각에 알려 드려요. 위치 권한은 쓰지 않아요."

/**
 * 자주 가는 식당 고르기: 구역마다 식당 칩(여러 개 선택). [extra]는 받은 메뉴에만 있는 새 식당(ID, 이름).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealRestaurantPicker(selected: List<String>, onToggle: (String) -> Unit, extra: List<Pair<String, String>> = emptyList()) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val groups = remember(extra) { MealRestaurants.grouped(extra) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((area, list) in groups) {
            Column {
                Text(area.label, style = t.caption1Bold, color = c.foregroundNeutralSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((id, name) in list) {
                        val on = id in selected
                        WantedChip(text = name, isActive = on, onClick = { onToggle(id) },
                            modifier = Modifier.semantics {
                                role = Role.Checkbox
                                this.selected = on
                                stateDescription = if (on) "선택됨" else "선택 안 됨"
                            })
                    }
                }
            }
        }
    }
}

/** 끼니 칩(켜기/끄기, 시각 표시). 시각은 설정 화면에서 바꾼다. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealTimeChips(s: MealSettings, onToggle: (Meal) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in Meal.values()) {
            val on = s.isOn(m)
            WantedChip(text = "${m.label} ${MealText.time(s.minuteOf(m))}", isActive = on, onClick = { onToggle(m) },
                modifier = Modifier.semantics {
                    role = Role.Checkbox
                    selected = on
                    stateDescription = if (on) "알림 켬" else "알림 끔"
                })
        }
    }
}

/** 고른 식당 목록 토글(고른 순서 유지, 목록 순서로 정렬). */
fun toggleRestaurant(list: List<String>, id: String): List<String> {
    val next = if (id in list) list - id else list + id
    val order = MealRestaurants.ALL.map { it.id }
    return next.sortedBy { order.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }
}

// ---- 기존 사용자에게 한 번 묻는 창 ---------------------------------------------------

/** "나중에"를 누르면 다시 묻기까지. */
private const val ASK_AGAIN_MS = 3L * 24 * 3600 * 1000

/** 이번 실행에 학식 알림을 물을 차례인가(고르지도 거절하지도 않았고, "나중에" 기간이 지났음). */
fun mealPromptPending(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean = runCatching {
    val s = MealSettingsStore(context).load()
    s.decision == MealDecision.UNDECIDED && nowMs >= s.askAfter
}.getOrDefault(false)

/**
 * 채팅 화면을 열 때 기존 사용자에게 묻는 창: 식당 고르기 / 나중에 / 안 받을래요. 바깥을 눌러 닫으면 "나중에"와 같다.
 * 고르기는 설정 화면을 연다(거기서 식당을 고르면 켜진다). 고르지 않고 돌아오면 "나중에"처럼 3일 뒤 다시 묻는다.
 */
@Composable
fun MealPrompt() {
    val context = LocalContext.current.applicationContext
    val activity = LocalContext.current
    var handled by rememberSaveable { mutableStateOf(false) }
    val show = remember { mealPromptPending(context) }
    if (!show || handled) return
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val store = remember { MealSettingsStore(context) }
    fun later() {
        store.update { it.copy(askAfter = System.currentTimeMillis() + ASK_AGAIN_MS) }
        handled = true
    }
    AlertDialog(
        onDismissRequest = { later() },
        containerColor = c.backgroundNeutralPrimary,
        title = { Text("학식 메뉴도 알려 드릴까요?", style = t.headline2Bold, color = c.foregroundNeutralPrimary) },
        text = {
            Column {
                Text("자주 가는 식당을 고르면 점심·저녁 시간에 그 식당 메뉴를 알려 드려요. 위치 권한은 쓰지 않아요.",
                    style = t.body2Regular, color = c.foregroundNeutralSecondary)
                Spacer(Modifier.height(8.dp))
                Text("설정 → 학식 알림에서 언제든 바꿀 수 있어요.", style = t.caption1Regular, color = c.foregroundNeutralTertiary)
            }
        },
        confirmButton = {
            WantedTextButton(text = "식당 고르기", onClick = {
                later()
                activity.startActivity(Intent(activity, MealSettingsActivity::class.java))
            })
        },
        dismissButton = {
            Row(Modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WantedTextButton(text = "안 받을래요", onClick = {
                    store.update { it.copy(decision = MealDecision.DECLINED) }
                    handled = true
                })
                WantedTextButton(text = "나중에", onClick = { later() })
            }
        },
    )
}
