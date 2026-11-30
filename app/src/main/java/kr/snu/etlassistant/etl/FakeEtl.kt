package kr.snu.etlassistant.etl

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 가상 eTL(2026-11-30, 심사·체험용). 학교 계정 없이 앱을 써 볼 수 있게, 기기 안에서 만든 가상 과목·과제·공지·파일·시간표를
 * [EtlClient]의 네트워크 자리에서 돌려준다(iOS `ETLKit/FakeEtl.swift`와 같은 내용: 과목 101~103, 과제 1011~1031, 파일 5101·5102).
 *
 * - **네트워크를 쓰지 않는다.** 등록하지 않은 경로는 오류이고 실제 서버로 넘기지 않는다.
 * - 응답 모양은 Canvas API 그대로라서 기존 파서·판정·비서 도구가 그대로 돈다.
 * - 주소는 실제 eTL과 같은 모양(`https://myetl.snu.ac.kr/…`)이다. 기존 파서가 eTL 주소만 받아들이기 때문이며,
 *   그 주소로 나가는 연결은 [EtlClient]가 열지 않고 화면은 링크를 열지 않는다.
 * - 날짜는 부를 때의 오늘(KST)을 기준으로 만든다: 오늘 마감, 내일·2일·3일 뒤 마감, 지난 누락 과제, 채점된 과제.
 *   하루가 지나면 마감도 하루씩 밀린다(체험용이라 그대로 둔다).
 */
class FakeEtl(private val now: () -> Instant = Instant::now) : EtlBackend {

    private val today: LocalDate get() = now().atZone(EtlLogic.KST).toLocalDate()

    /** [days]일 뒤(음수면 전) [hour]:[minute] KST. */
    private fun at(days: Long, hour: Int, minute: Int): String =
        today.plusDays(days).atTime(hour, minute).atZone(EtlLogic.KST).toInstant().toString()

    private fun due(days: Long): String = at(days, 23, 59)

    /** 공지 올린 시각: 이번 시각 정각의 10분 전(조회마다 초 단위로 바뀌지 않게). */
    private fun posted(): String = now().truncatedTo(ChronoUnit.HOURS).minusSeconds(600).toString()

    private fun dayLabel(d: LocalDate): String = "${d.monthValue}월 ${d.dayOfMonth}일(${"월화수목금토일"[d.dayOfWeek.value - 1]})"

    fun courses(): List<JSONObject> = COURSES.map { (id, name) ->
        JSONObject().put("id", id).put("name", name).put("course_code", "FAKE-$id")
            .put("workflow_state", "available").put("access_restricted_by_date", false)
            .put("html_url", "$ORIGIN/courses/$id")
            .put("syllabus_body", "<p>가상 eTL 테스트 강의입니다. 매주 강의와 과제, 기말시험이 있습니다. 실제 학교 자료가 아닙니다.</p>")
            .put("enrollments", JSONArray().put(JSONObject().put("type", "student").put("enrollment_state", "active").put("computed_current_score", 92)))
    }

    private fun submission(assignmentId: Long): JSONObject {
        val submitted = assignmentId == 1031L || assignmentId == 1013L
        val graded = assignmentId == 1013L
        // 제출 시각은 날짜 기준으로 고정한다(조회마다 달라지면 제출 확인 알림이 되풀이된다).
        val submittedAt = if (graded) at(-5, 15, 0) else at(-1, 15, 0)
        return JSONObject().put("assignment_id", assignmentId).put("user_id", 1)
            .put("workflow_state", if (graded) "graded" else if (submitted) "submitted" else "unsubmitted")
            .put("submission_type", if (submitted) "online_upload" else JSONObject.NULL)
            .put("submitted_at", if (submitted) submittedAt else JSONObject.NULL)
            .put("late", false).put("missing", assignmentId == 1012L).put("attempt", if (submitted) 1 else 0)
            .put("score", if (graded) 95 else JSONObject.NULL).put("grade", if (graded) "95" else JSONObject.NULL)
            .put("graded_at", if (graded) at(-3, 10, 0) else JSONObject.NULL)
            .put("submission_comments", JSONArray()).put("submission_history", JSONArray())
            .put("attachments", if (submitted) JSONArray().put(file(5102)) else JSONArray())
    }

    fun assignments(courseId: Long): List<JSONObject> {
        val seeds: List<Triple<Long, String, Long>> = when (courseId) {
            101L -> listOf(Triple(1011L, "RC 회로 과제", 1L), Triple(1012L, "지난 주 복습", -2L), Triple(1013L, "기초 회로 연습", -4L))
            102L -> listOf(Triple(1022L, "힙 구현 연습", 0L), Triple(1021L, "그래프 탐색 실습", 3L))
            103L -> listOf(Triple(1031L, "에세이 초안", 2L))
            else -> emptyList()
        }
        return seeds.map { (id, name, days) ->
            val a = JSONObject().put("id", id).put("course_id", courseId).put("name", name).put("published", true)
                .put("due_at", due(days)).put("points_possible", 100).put("locked_for_user", false)
                .put("created_at", at(days - 7, 9, 0)).put("updated_at", at(days - 7, 9, 0))
                .put("submission_types", JSONArray().put("online_upload")).put("allowed_extensions", JSONArray().put("pdf").put("txt"))
                .put("html_url", "$ORIGIN/courses/$courseId/assignments/$id")
                .put("description", "<p>가상 과제: 강의자료를 읽고 풀이를 정리하세요. <a href=\"$ORIGIN/courses/$courseId/files/5102/download\">제출 안내</a></p>")
                .put("submission", submission(id))
            // 서울대 eTL처럼 최저·최고·평균만 준다(채점된 과제 하나).
            if (id == 1013L) a.put("score_statistics", JSONObject().put("min", 42).put("max", 100).put("mean", 78.5))
            a
        }
    }

    fun announcements(): List<JSONObject> = COURSES.map { (cid, _) ->
        val (title, message) = when (cid) {
            101L -> "[가상] 기말시험 안내" to
                "가상 테스트 공지입니다. 기말시험은 ${dayLabel(today.plusDays(7))} 14:00~16:00, 301동 101호입니다. 범위는 8~14주차이며 계산기를 지참하세요."
            102L -> {
                // 다음 화요일(자료구조 수업 요일) 휴강, 그 이틀 뒤 보강.
                val off = today.plusDays(((2 - today.dayOfWeek.value + 7) % 7).let { if (it == 0) 7 else it }.toLong())
                "[가상] 휴강 및 보강 안내" to
                    "가상 테스트 공지입니다. ${dayLabel(off)} 수업은 휴강합니다. 보강은 ${dayLabel(off.plusDays(2))} 18:00~19:30, 가상강의실 2에서 진행합니다."
            }
            else -> "[가상] 이번 주 강의 안내" to
                "가상 테스트 공지입니다. 이번 주에는 에세이 초안을 서로 읽고 의견을 나눕니다. 초안을 한 부 인쇄해 오세요."
        }
        JSONObject().put("id", cid * 10).put("context_code", "course_$cid").put("title", title)
            .put("posted_at", posted()).put("html_url", "$ORIGIN/courses/$cid/discussion_topics/${cid * 10}")
            .put("message", "<p>$message</p>")
    }

    /** 가상 시간표(수강편람을 묻지 않는다). */
    fun weekly(nowMs: Long): TimetableLogic.Weekly {
        val rows = COURSES.mapIndexed { i, (id, name) ->
            TimetableLogic.CourseMeetings(id, name, listOf(TimetableLogic.Meeting("월화수"[i].toString(), "10:00", "11:30", "가상강의실 ${i + 1}")), "테스트교수", 3.0)
        }
        return TimetableLogic.Weekly(COURSES.joinToString(",") { it.first.toString() }, nowMs, rows, emptyList())
    }

    private fun content(id: Long): ByteArray? = when (id) {
        5102L -> "FAKE ETL - Submission guide\nSubmit a PDF or TXT file. Include your reasoning and check that the file is not empty.\n".toByteArray(Charsets.UTF_8)
        5101L -> PDF
        else -> null
    }

    private fun file(id: Long): JSONObject? {
        val bytes = content(id) ?: return null
        val name = if (id == 5101L) "fake-rc-lecture.pdf" else "fake-submission-guide.txt"
        return JSONObject().put("id", id).put("display_name", name).put("filename", name).put("size", bytes.size)
            .put("content-type", if (id == 5101L) "application/pdf" else "text/plain").put("locked_for_user", false).put("hidden_for_user", false)
            .put("url", "$ORIGIN/files/$id/download").put("created_at", at(-2, 9, 0)).put("updated_at", at(-1, 9, 0))
    }

    override fun get(pathAndQuery: String): Any {
        val path = pathAndQuery.substringBefore('?')
        if (!path.startsWith("/api/v1/")) throw missing()
        val query = pathAndQuery.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.map {
            decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
        }
        val parts = path.removePrefix("/api/v1/").split('/').filter { it.isNotEmpty() }
        if (parts == listOf("users", "self") || parts == listOf("users", "self", "profile")) {
            return JSONObject().put("id", 1).put("name", "가상 학생").put("short_name", "가상 학생")
        }
        if (parts == listOf("courses")) return JSONArray(courses())
        if (parts == listOf("announcements")) {
            val selected = query.filter { it.first == "context_codes[]" }.map { it.second }.toSet()
            return JSONArray(announcements().filter { selected.isEmpty() || it.optString("context_code") in selected })
        }
        if (parts == listOf("calendar_events")) return JSONArray()
        if (parts.size == 2 && parts[0] == "files") return parts[1].toLongOrNull()?.let(::file) ?: throw missing()
        if (parts.size >= 2 && parts[0] == "courses") {
            val cid = parts[1].toLongOrNull() ?: throw missing()
            val course = courses().firstOrNull { it.optLong("id") == cid } ?: throw missing()
            val tail = parts.drop(2)
            if (tail.isEmpty()) return course
            if (tail == listOf("assignments")) return JSONArray(assignments(cid))
            if (tail.size >= 2 && tail[0] == "assignments") {
                val aid = tail[1].toLongOrNull()
                val a = assignments(cid).firstOrNull { it.optLong("id") == aid } ?: throw missing()
                if (tail.size == 2) return a
                if (tail.drop(2) == listOf("submissions", "self")) return submission(a.optLong("id"))
            }
            if (tail == listOf("files")) {
                val term = query.firstOrNull { it.first == "search_term" }?.second.orEmpty()
                return JSONArray(listOf(file(5101)!!, file(5102)!!).filter { term.isEmpty() || it.optString("display_name").contains(term, ignoreCase = true) })
            }
            if (tail.size == 2 && tail[0] == "files") return tail[1].toLongOrNull()?.let(::file) ?: throw missing()
            if (tail.size == 2 && tail[0] == "discussion_topics") {
                return announcements().firstOrNull { it.optString("context_code") == "course_$cid" && it.optLong("id") == tail[1].toLongOrNull() } ?: throw missing()
            }
            if (tail == listOf("folders") || tail == listOf("modules") || tail == listOf("tabs")) return JSONArray()
        }
        throw missing()
    }

    override fun download(rawUrl: String, out: OutputStream, maxBytes: Long): EtlClient.Download {
        val url = try { URL(URL("$ORIGIN/"), rawUrl) } catch (_: Exception) { throw missing() }
        if (!EtlClient.sameOrigin(url.toString(), ORIGIN)) throw missing()
        val id = FILE_PATH.matchEntire(url.path)?.groupValues?.get(1)?.toLongOrNull() ?: throw missing()
        val data = content(id) ?: throw missing()
        if (data.size > maxBytes) throw EtlException("가상 파일이 크기 제한을 넘어요")
        out.write(data)
        return EtlClient.Download(data.size.toLong(), MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })
    }

    private fun missing() = EtlException(MISSING, "fake-404")

    private fun decode(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }

    companion object {
        /** 응답 속 주소의 앞부분. 기존 파서가 eTL 주소만 받아들여서 같은 모양을 쓴다(연결은 열지 않는다). */
        const val ORIGIN = EtlClient.BASE_URL
        const val MISSING = "가상 eTL에 해당 자료가 없어요. 실제 eTL에는 요청하지 않았어요."

        private val COURSES = listOf(101L to "[가상] 회로이론", 102L to "[가상] 자료구조", 103L to "[가상] 글쓰기")
        private val FILE_PATH = Regex("(?:/courses/\\d+)?/files/(\\d+)/download")

        /** 한 쪽짜리 샘플 PDF(ASCII만 써서 글자 수가 곧 바이트 위치다). */
        private val PDF: ByteArray by lazy {
            val stream = "BT /F1 14 Tf 40 760 Td (FAKE ETL - RC Circuits) Tj 0 -25 Td (Time constant: tau = R * C.) Tj 0 -25 Td (Charging: V = V0 times [1 - exp[-t/tau]].) Tj ET"
            val objects = listOf(
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
                "<< /Length ${stream.length} >>\nstream\n$stream\nendstream",
            )
            val pdf = StringBuilder("%PDF-1.4\n")
            val offsets = mutableListOf<Int>()
            objects.forEachIndexed { i, o ->
                offsets += pdf.length
                pdf.append("${i + 1} 0 obj\n$o\nendobj\n")
            }
            val xref = pdf.length
            pdf.append("xref\n0 6\n0000000000 65535 f \n")
            offsets.forEach { pdf.append("%010d 00000 n \n".format(it)) }
            pdf.append("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
            pdf.toString().toByteArray(Charsets.US_ASCII)
        }
    }
}
