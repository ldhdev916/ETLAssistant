package kr.snu.etlassistant.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareIntentLogicTest {
    private val send = ShareIntentLogic.ACTION_SEND
    private val multi = ShareIntentLogic.ACTION_SEND_MULTIPLE
    private val own = ShareIntentLogic.ownAuthority("kr.snu.etlassistant.phase0")
    private val ownPlay = ShareIntentLogic.ownAuthority("io.github.manig235.youngmini")

    @Test fun singleFile() {
        val c = ShareIntentLogic.parse(send, listOf("content://com.android.providers.downloads/1"), null, null, own)!!
        assertEquals(listOf("content://com.android.providers.downloads/1"), c.uris)
        assertEquals(0, c.dropped)
        assertNull(c.text)
    }

    @Test fun multipleFilesAreCappedAndDeduplicated() {
        val uris = (1..7).map { "content://media/external/$it" } + "content://media/external/1"
        val c = ShareIntentLogic.parse(multi, uris, null, null, own)!!
        assertEquals(AttachmentLogic.MAX_PENDING, c.uris.size)
        assertEquals(7 - AttachmentLogic.MAX_PENDING, c.dropped)
    }

    @Test fun textAndLinksGoToInput() {
        assertEquals("https://example.com/a", ShareIntentLogic.parse(send, emptyList(), " https://example.com/a ", null, own)!!.text)
        assertEquals("기사 제목\nhttps://n.news/1", ShareIntentLogic.parse(send, listOf(null), "https://n.news/1", "기사 제목", own)!!.text)
        // 제목이 본문에 이미 있으면 겹쳐 쓰지 않는다
        assertEquals("기사 제목 https://n.news/1", ShareIntentLogic.parse(send, emptyList(), "기사 제목 https://n.news/1", "기사 제목", own)!!.text)
        // 파일과 함께 온 제목만은 넣지 않는다
        assertNull(ShareIntentLogic.parse(send, listOf("content://x/1"), null, "메일 제목", own)!!.text)
        assertEquals(ShareIntentLogic.MAX_TEXT_CHARS, ShareIntentLogic.parse(send, emptyList(), "가".repeat(9000), null, own)!!.text!!.length)
    }

    @Test fun rejectsFileUrisOwnProviderAndOtherActions() {
        val c = ShareIntentLogic.parse(multi, listOf("file:///data/data/kr.snu.etlassistant.phase0/files/a", "content://kr.snu.etlassistant.phase0.files/w/b",
            "CONTENT://KR.SNU.ETLASSISTANT.phase0.files/x", "content://other.app/ok"), null, null, own)!!
        assertEquals(listOf("content://other.app/ok"), c.uris)
        assertNull(ShareIntentLogic.parse("android.intent.action.VIEW", listOf("content://x/1"), "t", null, own))
        assertNull(ShareIntentLogic.parse(null, emptyList(), "t", null, own))
        val empty = ShareIntentLogic.parse(send, emptyList(), "  ", null, own)!!
        assertEquals(emptyList<String>(), empty.uris)
        assertNull(empty.text)
    }

    @Test fun ownProviderWithUserInfoIsRejected() {
        // 시스템은 "0@주소이름"의 0@을 사용자 번호로 읽고 떼어 낸다. 앞부분 문자열 비교로는 빠져나가던 주소.
        val sneaky = listOf(
            "content://0@kr.snu.etlassistant.phase0.files/w/secret",
            "content://10@KR.SNU.Etlassistant.Phase0.FILES/w/secret",
            "content://a@b@kr.snu.etlassistant.phase0.files/w/secret",
            "content://0%40kr.snu.etlassistant.phase0.files/w/secret",
            "content://kr.snu.etlassistant.phase0.files?x=1",
            "content://kr.snu.etlassistant.phase0.files",
        )
        val c = ShareIntentLogic.parse(multi, sneaky + "content://0@com.other.app.files/ok", null, null, own)!!
        assertEquals(listOf("content://0@com.other.app.files/ok"), c.uris)
    }

    @Test fun ownProviderMixedCaseIsRejected() {
        assertEquals(emptyList<String>(), ShareIntentLogic.parse(send, listOf("content://Kr.Snu.EtlAssistant.Phase0.Files/w/a"), null, null, own)!!.uris)
        assertEquals(emptyList<String>(), ShareIntentLogic.parse(send, listOf("content://0@IO.GITHUB.manig235.youngmini.files/w/a"), null, null, ownPlay)!!.uris)
    }

    @Test fun foreignAuthoritiesAreKept() {
        val foreign = listOf(
            "content://com.android.providers.media.documents/document/1",
            "content://com.google.android.apps.docs.storage/document/acc%3D1",
            // 이름이 비슷할 뿐 다른 앱의 제공자
            "content://kr.snu.etlassistant.phase0.files.evil/x",
            "content://kr.snu.etlassistant.other.files/x",
        )
        assertEquals(foreign, ShareIntentLogic.parse(multi, foreign, null, null, own)!!.uris)
        // 각 빌드는 자기 주소 이름만 막는다
        assertEquals(listOf("content://kr.snu.etlassistant.phase0.files/w/a"),
            ShareIntentLogic.parse(send, listOf("content://kr.snu.etlassistant.phase0.files/w/a"), null, null, ownPlay)!!.uris)
        assertEquals("io.github.manig235.youngmini.files", ownPlay)
    }
}
