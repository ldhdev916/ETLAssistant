package kr.snu.etlassistant.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.time.Instant

class AnswerReportTest {

    private val at = Instant.parse("2026-12-01T05:03:00Z") // 14:03 KST

    private fun target(answer: String = "이번 주 마감은 2개예요.", question: String? = "이번 주 마감 알려줘", files: Int = 0, model: String? = "gpt-6.1-sol") =
        AnswerReport.Target("chat-1", 7, answer, question, files, model)

    private fun input(t: AnswerReport.Target = target(), reason: AnswerReport.Reason? = AnswerReport.Reason.HARMFUL, memo: String = "",
                      includeQuestion: Boolean = false, play: Boolean = true, secrets: List<String> = emptyList()) =
        AnswerReport.Input(t, reason, memo, includeQuestion, "0.4.0", play, at, secrets)

    @Test fun buildsSubjectBodyAndAddress() {
        val mail = AnswerReport.build(input(memo = "  말투가 무례해요  "))
        assertEquals("parkym235@gmail.com", mail.to)
        assertEquals(DevContact.EMAIL, mail.to)
        assertEquals("[영민이] AI 답변 신고: 불쾌하거나 해로움", mail.subject)
        val b = mail.body
        assertTrue(b, b.contains("사유: 불쾌하거나 해로움\n"))
        assertTrue(b, b.contains("메모: 말투가 무례해요\n"))
        assertTrue(b, b.contains("앱 버전: 0.4.0 (Google Play)\n"))
        assertTrue(b, b.contains("AI 모델: gpt-6.1-sol\n"))
        assertTrue(b, b.contains("신고 시각: 2026-12-01 14:03 (KST)\n"))
        assertTrue(b, b.contains("[답변]\n이번 주 마감은 2개예요.\n"))
        assertFalse("질문은 체크해야 넣는다", b.contains("이번 주 마감 알려줘"))
        assertFalse(b.contains("[내 질문]"))
    }

    @Test fun directBuildAndUnknownModelAndEmptyMemo() {
        val b = AnswerReport.build(input(t = target(model = null), play = false)).body
        assertTrue(b, b.contains("앱 버전: 0.4.0 (GitHub APK)\n"))
        assertTrue(b, b.contains("AI 모델: 자동 선택(이름 모름)\n"))
        assertTrue(b, b.contains("메모: (없음)\n"))
    }

    @Test fun reasonNotChosenYetStillPreviews() {
        val mail = AnswerReport.build(input(reason = null))
        assertEquals("[영민이] AI 답변 신고", mail.subject)
        assertTrue(mail.body.contains("사유: (고르지 않음)\n"))
    }

    @Test fun everyReasonHasItsLabel() {
        assertEquals(listOf("불쾌하거나 해로움", "위험한 안내", "개인정보가 보임", "사실과 다름", "기타"), AnswerReport.Reason.entries.map { it.label })
        for (r in AnswerReport.Reason.entries) assertTrue(AnswerReport.build(input(reason = r)).subject.endsWith(r.label))
    }

    @Test fun questionOnlyWhenChecked() {
        val b = AnswerReport.build(input(t = target(files = 2), includeQuestion = true)).body
        assertTrue(b, b.contains("[내 질문]\n이번 주 마감 알려줘\n(첨부 2개는 보내지 않았어요)\n"))
        // 질문이 없으면 체크해도 질문 칸이 없다
        val none = AnswerReport.build(input(t = target(question = null), includeQuestion = true)).body
        assertFalse(none.contains("[내 질문]"))
    }

    @Test fun longAnswerIsClippedWithTotal() {
        val long = "가".repeat(2000)
        val b = AnswerReport.build(input(t = target(answer = long))).body
        assertTrue(b, b.contains("[답변 앞부분 1500자 / 전체 2000자]\n"))
        assertTrue(b.contains("가".repeat(1500) + "…"))
        assertFalse(b.contains("가".repeat(1501)))
        val q = AnswerReport.build(input(t = target(question = "나".repeat(800)), includeQuestion = true)).body
        assertTrue(q.contains("나".repeat(500) + "…"))
        assertFalse(q.contains("나".repeat(501)))
        val memo = AnswerReport.build(input(memo = "다".repeat(900))).body
        assertTrue(memo.contains("다".repeat(AnswerReport.MEMO_LIMIT)))
        assertFalse(memo.contains("다".repeat(AnswerReport.MEMO_LIMIT + 1)))
    }

    @Test fun clipDoesNotSplitSurrogatePair() {
        val s = "a".repeat(4) + "😀" + "b"
        assertEquals("aaaa…", AnswerReport.clip(s, 5))
        assertEquals(s, AnswerReport.clip(s, 100))
    }

    @Test fun redactsTokensPathsAndKnownSecrets() {
        val etlToken = "SECRETTOKEN-1234567890"
        val text = "토큰 $etlToken, canvas 1234~AbCdEfGhIjKlMnOpQrStUvWxYz0123, 키 sk-abcdefghijklmnopqrstuv, " +
            "Bearer abcdefgh12345678, 링크 https://myetl.snu.ac.kr/files/1/download?verifier=xyz, " +
            "파일 /data/user/0/kr.snu.etlassistant.phase0/files/workspace/etl-files/12/강의1.pdf 와 " +
            "/storage/emulated/0/Download/etl/hw.pdf"
        val r = AnswerReport.redact(text, listOf(etlToken, "short"))
        assertFalse(r, r.contains(etlToken))
        assertFalse(r, r.contains("AbCdEfGhIjKlMnOpQrStUvWxYz0123"))
        assertFalse(r, r.contains("sk-abcdefghijklmnopqrstuv"))
        assertFalse(r, r.contains("abcdefgh12345678"))
        assertFalse(r, r.contains("verifier=xyz"))
        assertFalse(r, r.contains("/data/user/0"))
        assertFalse(r, r.contains("/storage/emulated"))
        assertTrue(r, r.contains("…/강의1.pdf"))
        assertTrue(r, r.contains("…/hw.pdf"))
        assertTrue(r, r.contains("https://myetl.snu.ac.kr/files/1/download"))
        // 짧은 값은 비밀로 보지 않는다(일반 글자를 지우지 않게)
        assertEquals("short story", AnswerReport.redact("short story", listOf("short")))
        // 보통 답변은 그대로
        assertEquals("회로이론 HW5가 내일 23:59까지예요.", AnswerReport.redact("회로이론 HW5가 내일 23:59까지예요."))
    }

    @Test fun buildRedactsAnswerQuestionAndMemo() {
        val secret = "9999~ZZZZZZZZZZZZZZZZZZZZZZZZ"
        val mail = AnswerReport.build(input(t = target(answer = "답 $secret", question = "질문 $secret"), memo = "메모 $secret",
            includeQuestion = true, secrets = listOf(secret)))
        assertFalse(mail.body, mail.body.contains("ZZZZZZZZ"))
    }

    @Test fun targetPicksNearestQuestionAndModel() {
        val f = File.createTempFile("report", ".json")
        try {
            val m = ChatModel(f)
            m.addUser("첫 질문")
            m.finishAssistant("a1", "첫 답")
            m.addUser("둘째 질문", listOf(Attachment("x.pdf", "application/pdf", 3, "/w/x.pdf")))
            m.finishAssistant("a2", "중간 설명", model = "gpt-6.1-sol")
            m.finishAssistant("a3", "둘째 답")
            val msgs = m.messages
            val t = AnswerReport.target("c", msgs, 3)!!
            assertEquals("중간 설명", t.answer)
            assertEquals("둘째 질문", t.question)
            assertEquals(1, t.questionAttachments)
            assertEquals("gpt-6.1-sol", t.model)
            assertEquals(msgs[3].id, t.messageId)
            assertEquals("둘째 질문", AnswerReport.target("c", msgs, 4)!!.question)
            assertNull(AnswerReport.target("c", msgs, 0)) // 사용자 말은 신고 대상이 아님
            assertNull(AnswerReport.target("c", msgs, 99))
        } finally { f.delete() }
    }

    @Test fun mailtoEncodesKoreanSpacesAndNewlines() {
        val mail = DevContact.Mail(DevContact.EMAIL, "신고 a+b", "첫 줄\n둘째 & 셋째?")
        val uri = mail.mailtoUri()
        assertTrue(uri, uri.startsWith("mailto:parkym235@gmail.com?subject="))
        assertFalse(uri, uri.contains(" "))
        assertFalse(uri, uri.contains("+"))
        assertTrue(uri, uri.contains("%0A"))
        assertTrue(uri, uri.contains("%20"))
        val query = uri.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(setOf("subject", "body"), query.keys)
        // %20만 쓰므로 URLDecoder(+를 공백으로 읽음)로도 원문이 그대로 나온다
        assertEquals("신고 a+b", URLDecoder.decode(query["subject"], "UTF-8"))
        assertEquals("첫 줄\n둘째 & 셋째?", URLDecoder.decode(query["body"], "UTF-8"))
        assertEquals("-._~AZaz09", DevContact.encode("-._~AZaz09"))
    }

    @Test fun clipboardTextAndFeedbackMail() {
        val mail = AnswerReport.build(input())
        assertTrue(mail.asText().startsWith("받는 사람: parkym235@gmail.com\n제목: [영민이] AI 답변 신고: 불쾌하거나 해로움\n\n"))
        val fb = DevContact.feedbackMail("0.4.0", play = false)
        assertEquals(DevContact.EMAIL, fb.to)
        assertTrue(fb.body.startsWith("앱 버전: 0.4.0 (GitHub APK)\n"))
    }

    @Test fun reportedFlagAndModelPersist() {
        val f = File.createTempFile("reported", ".json")
        try {
            val m = ChatModel(f)
            m.addUser("질문")
            m.finishAssistant("a1", "답", model = "gpt-6.1-sol")
            val id = m.messages[1].id
            assertTrue(m.markReported(id))
            assertFalse("사용자 말은 표시하지 않는다", m.markReported(m.messages[0].id))
            assertFalse(m.markReported(12345))
            val loaded = ChatModel(f).also { it.load() }
            assertTrue(loaded.messages[1].reported)
            assertEquals("gpt-6.1-sol", loaded.messages[1].model)
            assertFalse(loaded.messages[0].reported)
            assertNull(loaded.messages[0].model)
            // 표시해도 답은 그대로 남는다
            assertEquals("답", loaded.messages[1].text)
        } finally { f.delete() }
    }
}
