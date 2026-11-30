package kr.snu.etlassistant.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AppLookLogicTest {

    @Test fun blankTitleFallsBackToDefault() {
        assertEquals("영민이", AppLookLogic.chatTitle(null))
        assertEquals("영민이", AppLookLogic.chatTitle(""))
        assertEquals("영민이", AppLookLogic.chatTitle("   \n\t "))
        assertEquals("영민이", AppLookLogic.chatTitle("\u0007\u0000"))
    }

    @Test fun titleIsTrimmedAndSpacesCollapsed() {
        assertEquals("민지 비서", AppLookLogic.chatTitle("  민지   비서  "))
        assertEquals("민지 비서", AppLookLogic.chatTitle("민지\n비서"))
        assertEquals("민지", AppLookLogic.chatTitle("민\u0007지"))
    }

    @Test fun titleIsLimitedToTenVisibleCharacters() {
        assertEquals("가나다라마바사아자차", AppLookLogic.chatTitle("가나다라마바사아자차카타"))
        assertEquals(10, AppLookLogic.length(AppLookLogic.chatTitle("abcdefghijklmnop")))
        // 서로게이트 쌍 이모지는 한 글자로 센다(반쪽으로 잘리지 않는다).
        val emoji = "😀"
        val title = AppLookLogic.chatTitle(emoji.repeat(12))
        assertEquals(10, AppLookLogic.length(title))
        assertEquals(emoji.repeat(10), title)
        // 결합 문자(é = e + U+0301)도 한 글자.
        assertEquals(1, AppLookLogic.length("é"))
        // 자른 뒤 끝에 남은 공백은 뗀다.
        assertEquals("가나다라마바사아자", AppLookLogic.chatTitle("가나다라마바사아자 차카"))
    }

    @Test fun clampInputKeepsTypingSpacesButLimitsLength() {
        assertEquals("민지 ", AppLookLogic.clampInput("민지 "))
        assertEquals(" 민지", AppLookLogic.clampInput(" 민지"))
        assertEquals("민지 비서", AppLookLogic.clampInput("민지\n\n비서"))
        assertEquals("abcdefghij", AppLookLogic.clampInput("abcdefghijk"))
    }

    @Test fun iconIdsAndAliasesRoundTrip() {
        for (icon in AppIconChoice.entries) {
            assertEquals(icon, AppIconChoice.fromId(icon.id))
            assertEquals(icon, AppIconChoice.fromAlias(icon.alias))
        }
        assertEquals(AppIconChoice.DEFAULT, AppIconChoice.fromId(null))
        assertEquals(AppIconChoice.DEFAULT, AppIconChoice.fromId("unknown"))
        assertNull(AppIconChoice.fromAlias("kr.snu.etlassistant.chat.ChatScreenActivity"))
        // 기본 별칭은 예전 런처 액티비티 이름 그대로여야 업데이트 뒤에도 홈 화면 아이콘이 남는다.
        assertEquals("kr.snu.etlassistant.chat.ChatActivity", AppIconChoice.DEFAULT.alias)
        assertEquals(AppIconChoice.entries.size, AppIconChoice.entries.map { it.id }.toSet().size)
        assertEquals(AppIconChoice.entries.size, AppIconChoice.entries.map { it.alias }.toSet().size)
    }

    @Test fun currentIconPrefersActualComponentState() {
        val sky = AppIconChoice.SKY.alias
        val def = AppIconChoice.DEFAULT.alias
        assertEquals(AppIconChoice.SKY, AppIconChoice.current(listOf(sky), saved = "default"))
        assertEquals(AppIconChoice.FOREST, AppIconChoice.current(emptyList(), saved = "forest"))
        // 바꾸는 도중 강제 종료로 둘이 켜져 있으면 저장한 선택, 그게 꺼져 있으면 켜진 것 중 첫째.
        assertEquals(AppIconChoice.SKY, AppIconChoice.current(listOf(def, sky), saved = "sky"))
        assertEquals(AppIconChoice.DEFAULT, AppIconChoice.current(listOf(def, sky), saved = "sunset"))
    }

    /** 매니페스트의 activity-alias가 enum과 맞는지(이름·대상·기본 켜짐) 확인한다. */
    @Test fun manifestDeclaresEveryAlias() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
        val aliases = Regex("""<activity-alias(.*?)</activity-alias>""", RegexOption.DOT_MATCHES_ALL).findAll(manifest).map { it.groupValues[1] }.toList()
        assertEquals(AppIconChoice.entries.size, aliases.size)
        for (icon in AppIconChoice.entries) {
            val block = aliases.single { "android:name=\"${icon.alias}\"" in it }
            assertEquals(true, "android:targetActivity=\"kr.snu.etlassistant.chat.ChatScreenActivity\"" in block)
            assertEquals(true, "android.intent.category.LAUNCHER" in block)
            assertEquals(true, "android:label=\"@string/app_name\"" in block)
            assertEquals(true, "android:enabled=\"${icon == AppIconChoice.DEFAULT}\"" in block)
        }
        // 실제 액티비티에는 런처 필터가 없어야 한다(있으면 아이콘이 둘 보인다).
        val real = Regex("""<activity\s+android:name="kr.snu.etlassistant.chat.ChatScreenActivity"[^>]*/>""").find(manifest)
        assertEquals(true, real != null)
    }
}
