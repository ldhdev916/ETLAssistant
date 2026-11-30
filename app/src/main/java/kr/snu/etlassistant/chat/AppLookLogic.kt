package kr.snu.etlassistant.chat

import java.text.BreakIterator

/**
 * 앱 꾸미기의 순수 로직(Android 의존 없음, 단위 테스트용).
 * - 채팅 화면 상단 제목: 사용자가 입력한 글을 다듬는다. 바뀌는 것은 이 제목뿐이고 런처 이름·알림·캘린더·비서 호칭은 "영민이" 그대로다.
 * - 런처 아이콘: 아이콘 ID ↔ 매니페스트 activity-alias 이름.
 */
object AppLookLogic {
    const val DEFAULT_TITLE = "영민이"
    /** 제목 최대 길이(글자 = 사용자에게 보이는 한 글자, 이모지 하나도 한 글자). */
    const val MAX_TITLE = 10

    /** 화면에 보일 제목. 앞뒤 공백을 떼고 안쪽 연속 공백·줄바꿈은 한 칸으로, 제어 문자는 뺀다. 비면 "영민이". */
    fun chatTitle(raw: String?): String {
        val cleaned = clean(raw ?: "").trim()
        if (cleaned.isEmpty()) return DEFAULT_TITLE
        return take(cleaned, MAX_TITLE).trim().ifEmpty { DEFAULT_TITLE }
    }

    /** 입력 중인 글을 저장할 모양. 공백은 그대로 두고(입력 중 띄어쓰기) 제어 문자를 빼고 길이만 자른다. */
    fun clampInput(raw: String): String = take(clean(raw, keepEdgeSpaces = true), MAX_TITLE)

    /** 보이는 글자 수(grapheme 기준). */
    fun length(text: String): Int {
        val bi = BreakIterator.getCharacterInstance().apply { setText(text) }
        var n = 0
        while (bi.next() != BreakIterator.DONE) n++
        return n
    }

    private fun take(text: String, max: Int): String {
        val bi = BreakIterator.getCharacterInstance().apply { setText(text) }
        var end = 0
        repeat(max) {
            val next = bi.next()
            if (next == BreakIterator.DONE) return text
            end = next
        }
        return text.substring(0, end)
    }

    private fun clean(text: String, keepEdgeSpaces: Boolean = false): String {
        val sb = StringBuilder()
        var lastSpace = false
        for (ch in text) {
            val space = ch.isWhitespace()
            // 제어 문자(줄바꿈 제외)는 버리고, 공백류(줄바꿈 포함)는 한 칸으로 모은다. ZWJ(U+200D)·변형 선택자는 이모지에 필요해 남긴다.
            if (!space && Character.getType(ch) == Character.CONTROL.toInt()) continue
            if (space) {
                if (!lastSpace) sb.append(' ')
                lastSpace = true
            } else {
                sb.append(ch)
                lastSpace = false
            }
        }
        return if (keepEdgeSpaces) sb.toString() else sb.toString().trim()
    }
}

/** 런처 아이콘 색 변형. [alias]는 AndroidManifest.xml의 activity-alias 이름(기본은 예전 런처 액티비티 이름 그대로). */
enum class AppIconChoice(val id: String, val label: String, val alias: String) {
    DEFAULT("default", "기본", "kr.snu.etlassistant.chat.ChatActivity"),
    SKY("sky", "하늘", "kr.snu.etlassistant.chat.LauncherSky"),
    FOREST("forest", "숲", "kr.snu.etlassistant.chat.LauncherForest"),
    SUNSET("sunset", "노을", "kr.snu.etlassistant.chat.LauncherSunset");

    companion object {
        fun fromId(id: String?): AppIconChoice = entries.firstOrNull { it.id == id } ?: DEFAULT
        fun fromAlias(alias: String?): AppIconChoice? = entries.firstOrNull { it.alias == alias }

        /**
         * 실제로 켜진 별칭들에서 현재 아이콘을 고른다. 켜진 것이 없거나(있을 수 없지만) 여럿이면(바꾸는 도중 강제 종료)
         * 저장해 둔 선택을, 그것도 켜져 있지 않으면 켜진 것 중 첫째를 쓴다.
         */
        fun current(enabledAliases: Collection<String>, saved: String?): AppIconChoice {
            val on = entries.filter { it.alias in enabledAliases }
            val pref = fromId(saved)
            return when {
                on.size == 1 -> on[0]
                on.isEmpty() -> pref
                pref in on -> pref
                else -> on[0]
            }
        }
    }
}
