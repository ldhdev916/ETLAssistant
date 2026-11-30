package kr.snu.etlassistant.chat

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.mutableStateOf
import kr.snu.etlassistant.phase0.CodexRunner

/**
 * 앱 꾸미기 저장소(prefs `app_look`). 채팅 화면 상단 제목과 런처 아이콘 선택.
 * 제목은 Compose 상태로 들고 있어 설정에서 바꾸면 채팅 화면이 바로 따라온다. 판정은 [AppLookLogic]·[AppIconChoice].
 */
object AppLook {
    private const val PREFS = "app_look"
    private const val KEY_TITLE = "title"
    private const val KEY_ICON = "icon"

    private val titleInput = mutableStateOf<String?>(null)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 설정 입력칸에 보일 저장된 글(비어 있을 수 있음). Compose 안에서 읽으면 바뀔 때 다시 그린다. */
    fun titleInput(context: Context): String {
        titleInput.value?.let { return it }
        val saved = prefs(context).getString(KEY_TITLE, null).orEmpty()
        titleInput.value = saved
        return saved
    }

    /** 채팅 화면 상단에 보일 제목(비면 "영민이"). */
    fun chatTitle(context: Context): String = AppLookLogic.chatTitle(titleInput(context))

    fun saveTitle(context: Context, raw: String) {
        val v = AppLookLogic.clampInput(raw)
        prefs(context).edit().putString(KEY_TITLE, v).apply()
        titleInput.value = v
    }

    /** 지금 런처에 켜진 아이콘. 패키지 관리자의 실제 상태를 우선한다. */
    fun currentIcon(context: Context): AppIconChoice {
        val pm = context.packageManager
        val enabled = AppIconChoice.entries.filter { isEnabled(context, pm, it) }.map { it.alias }
        return AppIconChoice.current(enabled, prefs(context).getString(KEY_ICON, null))
    }

    /**
     * 고른 별칭을 먼저 켜고 나머지를 끈다(런처 항목이 하나도 없는 순간을 만들지 않으려고). DONT_KILL_APP이라 앱은 살아 있지만,
     * 런처에 따라 홈 화면 아이콘이 잠깐 사라지거나 다시 놓아야 할 수 있다(화면에서 미리 안내). 실패하면 false.
     */
    fun applyIcon(context: Context, choice: AppIconChoice): Boolean = runCatching {
        val pm = context.packageManager
        prefs(context).edit().putString(KEY_ICON, choice.id).apply()
        pm.setComponentEnabledSetting(component(context, choice), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (other in AppIconChoice.entries) {
            if (other == choice) continue
            pm.setComponentEnabledSetting(component(context, other), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        true
    }.getOrElse {
        runCatching { CodexRunner.log.line("[app look] icon change failed: ${it.javaClass.simpleName}") }
        false
    }

    private fun component(context: Context, choice: AppIconChoice) = ComponentName(context.packageName, choice.alias)

    private fun isEnabled(context: Context, pm: PackageManager, choice: AppIconChoice): Boolean =
        when (runCatching { pm.getComponentEnabledSetting(component(context, choice)) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> choice == AppIconChoice.DEFAULT // 매니페스트 기본값: 기본만 켜짐
            else -> false
        }
}
