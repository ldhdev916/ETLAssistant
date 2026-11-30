package kr.snu.etlassistant.chat

/**
 * 개발자 연락처(2026-12-01). 메일 주소는 Play 스토어 연락처와 같고, 답변 신고([AnswerReport])와
 * 설정 → 앱 정보 → "건의사항 · 오류 제보"의 "메일 보내기"가 함께 쓴다. 앱은 메일을 직접 보내지 않고
 * 이용자의 메일 앱을 연다(`ACTION_SENDTO`, [AnswerReportUi]의 `openMail`).
 *
 * android.* 없이 시험한다.
 */
object DevContact {
    /** 신고·문의 메일 받는 곳(스토어 공개 연락처). 주소를 바꿀 때는 여기 한 곳만 고친다. */
    const val EMAIL = "parkym235@gmail.com"

    /** 건의사항·오류 제보용 카카오톡 오픈채팅(메일 앱이 없을 때도 안내한다). */
    const val OPEN_CHAT_URL = "https://open.kakao.com/o/sR3ebBYi"

    /** 메일 한 통(받는 사람·제목·본문). 앱은 이 내용을 메일 앱에 채워 줄 뿐 보내지 않는다. */
    data class Mail(val to: String, val subject: String, val body: String) {
        /** RFC 6068 `mailto:` 주소. 줄바꿈은 안드로이드 메일 앱이 잘 읽는 `%0A`로 둔다. */
        fun mailtoUri(): String = "mailto:$to?subject=${encode(subject)}&body=${encode(body)}"

        /** 메일 앱이 없을 때 클립보드에 넣는 글(받는 사람과 제목을 앞에 붙인다). */
        fun asText(): String = "받는 사람: $to\n제목: $subject\n\n$body"
    }

    /** 배포 경로 이름(신고·문의 본문에 버전과 함께 적는다). */
    fun distLabel(play: Boolean): String = if (play) "Google Play" else "GitHub APK"

    /** 설정의 "건의사항 · 오류 제보" → "메일 보내기". 본문에는 앱 버전만 미리 적는다. */
    fun feedbackMail(version: String, play: Boolean): Mail = Mail(
        to = EMAIL,
        subject = "[영민이] 건의사항 · 오류 제보",
        body = "앱 버전: $version (${distLabel(play)})\n\n여기에 내용을 적어 주세요.\n",
    )

    /** UTF-8 퍼센트 인코딩. 영문·숫자와 `-._~`만 그대로 두고 공백은 `%20`(`+`가 아님)으로 바꾼다. */
    internal fun encode(s: String): String {
        val out = StringBuilder(s.length * 3)
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '.' || ch == '_' || ch == '~') out.append(ch)
            else out.append('%').append(HEX[c shr 4]).append(HEX[c and 0x0f])
        }
        return out.toString()
    }

    private const val HEX = "0123456789ABCDEF"
}
