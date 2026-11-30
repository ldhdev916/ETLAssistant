package kr.snu.etlassistant.chat

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.input.textinput.textfield.WantedTextField
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import kr.snu.etlassistant.phase0.R

/** 설정 → 앱 꾸미기 카드 내용: 채팅 화면 제목 입력 + 런처 아이콘 4종 고르기. */
@Composable
internal fun AppLookSettingsContent() {
    val context = LocalContext.current
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val input = AppLook.titleInput(context)
    var icon by remember { mutableStateOf(AppLook.currentIcon(context)) }
    var confirming by remember { mutableStateOf<AppIconChoice?>(null) }

    WantedTextField(
        text = input,
        placeholder = AppLookLogic.DEFAULT_TITLE,
        title = "채팅 화면 제목",
        background = c.backgroundNeutralPrimary,
        onValueChange = { AppLook.saveTitle(context, it) },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    Text(
        "채팅 화면 맨 위에 크게 보이는 이름이에요. 최대 ${AppLookLogic.MAX_TITLE}자, 비워 두면 \"${AppLookLogic.DEFAULT_TITLE}\"로 보여요. 앱 이름과 알림은 그대로예요.",
        style = t.caption1Regular, color = c.foregroundNeutralSecondary,
    )

    Spacer(Modifier.height(20.dp))
    Text("앱 아이콘", style = t.body2Medium, color = c.foregroundNeutralPrimary)
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (choice in AppIconChoice.entries) {
            IconOption(choice, selected = choice == icon, onClick = { if (choice != icon) confirming = choice })
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("홈 화면과 앱 목록의 아이콘만 바뀌어요.", style = t.caption1Regular, color = c.foregroundNeutralSecondary)

    confirming?.let { choice ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text("아이콘을 '${choice.label}'으로 바꿀까요?") },
            text = { Text("런처에 따라 홈 화면 아이콘이 잠깐 사라지거나 다시 놓아야 할 수 있어요. 앱 목록에서는 바로 바뀐 아이콘으로 보여요.") },
            confirmButton = {
                WantedTextButton(text = "바꾸기", onClick = {
                    confirming = null
                    if (AppLook.applyIcon(context, choice)) {
                        icon = choice
                        Toast.makeText(context, "아이콘을 바꿨어요", Toast.LENGTH_SHORT).show()
                    } else {
                        icon = AppLook.currentIcon(context)
                        Toast.makeText(context, "아이콘을 바꾸지 못했어요", Toast.LENGTH_SHORT).show()
                    }
                })
            },
            dismissButton = { WantedTextButton(text = "취소", onClick = { confirming = null }) },
        )
    }
}

@Composable
private fun IconOption(choice: AppIconChoice, selected: Boolean, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val (bg, mark) = iconArt(choice)
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "아이콘 ${choice.label}" }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(60.dp)
                .border(if (selected) 3.dp else 1.dp, if (selected) c.lineBrandPrimary else c.lineNeutralPrimary, RoundedCornerShape(18.dp))
                .padding(4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colorResource(bg)),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(mark), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(6.dp))
        Text(
            choice.label,
            style = if (selected) DesignSystemTheme.typography.caption1Bold else DesignSystemTheme.typography.caption1Regular,
            color = if (selected) c.foregroundNeutralPrimary else c.foregroundNeutralSecondary,
        )
    }
}

private fun iconArt(choice: AppIconChoice): Pair<Int, Int> = when (choice) {
    AppIconChoice.DEFAULT -> R.color.ic_launcher_background to R.drawable.robot_b3_mark
    AppIconChoice.SKY -> R.color.icon_sky_bg to R.drawable.robot_b3_mark_sky
    AppIconChoice.FOREST -> R.color.icon_forest_bg to R.drawable.robot_b3_mark_forest
    AppIconChoice.SUNSET -> R.color.icon_sunset_bg to R.drawable.robot_b3_mark_sunset
}
