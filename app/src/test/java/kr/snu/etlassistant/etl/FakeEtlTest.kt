package kr.snu.etlassistant.etl

import kr.snu.etlassistant.etl.EtlLogic.str
import kr.snu.etlassistant.notify.SnapshotFetcher
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** 가상 eTL(2026-11-30): 가상 응답이 기존 파서·판정을 그대로 지나가는지, 실제 서버로 나갈 길이 없는지, 끝낼 때 무엇을 지우는지. */
class FakeEtlTest {

    /** 2026-11-30(월) 10:00 KST. */
    private val now: Instant = Instant.parse("2026-11-30T01:00:00Z")

    @Before fun enterDemo() {
        EtlClient.demo = FakeEtl { now }
    }

    @After fun leaveDemo() {
        EtlClient.demo = null
    }

    private fun client() = EtlClient(EtlClient.DEMO_TOKEN)

    private fun expectEtl(kind: String, block: () -> Unit) {
        try {
            block()
            fail("오류가 나야 해요")
        } catch (e: EtlException) {
            assertEquals(kind, e.kind)
        }
    }

    // ---- 가상 응답이 기존 파서를 지난다 ------------------------------------------

    @Test fun coursesAndProfile() {
        val c = client()
        val courses = CourseAssignments.currentCourses(c)
        assertEquals(listOf(101L, 102L, 103L), courses.map { it.optLong("id") })
        assertTrue(courses.all { it.str("name")!!.startsWith("[가상]") })
        assertEquals("가상 학생", c.getObject("/api/v1/users/self").str("name"))
        assertEquals("가상 학생", c.getObject("/api/v1/users/self/profile").str("name"))
        // etl_courses가 읽는 현재 점수, 강의계획서 본문(수강편람 링크 없음 → 수강편람을 묻지 않는다)
        val course = c.getObject("/api/v1/courses/101?include[]=syllabus_body")
        assertNull(TimetableLogic.catalogRef(course.str("syllabus_body")))
        assertEquals(92, course.getJSONArray("enrollments").getJSONObject(0).getInt("computed_current_score"))
    }

    @Test fun snapshotHasEveryStateTheAppShows() {
        val snap = SnapshotFetcher.fetch(client(), now)
        assertEquals(emptyList<String>(), snap.errors)
        val byId = snap.assignments.associateBy { it.assignmentId }
        assertEquals(setOf(1011L, 1012L, 1013L, 1021L, 1022L, 1031L), byId.keys)
        // 24시간 안, 7일 안의 미제출 마감이 늘 있다
        val open = snap.assignments.filter { !it.submitted && it.due != null && it.due.isAfter(now) }
        assertTrue(open.any { Duration.between(now, it.due).toHours() < 24 })
        assertTrue(open.count { Duration.between(now, it.due).toDays() < 7 } >= 3)
        // 누락, 제출, 채점(+점수 분포)
        assertTrue(byId.getValue(1012).missing)
        assertFalse(byId.getValue(1012).submitted)
        assertTrue(byId.getValue(1031).submitted)
        assertNull(byId.getValue(1031).score)
        assertEquals(95.0, byId.getValue(1013).score!!, 0.0)
        assertEquals(78.5, byId.getValue(1013).stats!!.mean!!, 0.0)
        assertEquals(42.0, byId.getValue(1013).stats!!.min!!, 0.0)
        // 제출 점검: 파일이 붙은 정상 제출
        assertEquals(emptyList<String>(), byId.getValue(1031).check!!.problems)
        // 공지: 시험 공지 하나, 휴강·보강 공지 하나
        assertEquals(3, snap.announcements.size)
        val cat = snap.announcements.associate { it.id to Queries.announcementCategory(it.title, it.text) }
        assertEquals(Queries.AnnCategory.EXAM, cat[1010L])
        assertEquals(Queries.AnnCategory.MAKEUP, cat[1020L])
        assertTrue(snap.announcements.first { it.id == 1020L }.text.contains("휴강"))
        assertTrue(snap.announcements.all { !it.postedAt.isAfter(now) && Duration.between(it.postedAt, now).toHours() < 2 })
        assertTrue(snap.announcements.first { it.id == 1010L }.text.contains("12월 7일(월) 14:00~16:00"))
    }

    @Test fun datesFollowToday() {
        // 다른 날에 불러도 같은 모양(오늘 마감 하나, 지난 누락 하나)
        val later = Instant.parse("2027-03-03T05:00:00Z")
        EtlClient.demo = FakeEtl { later }
        val snap = SnapshotFetcher.fetch(client(), later)
        val today = snap.assignments.first { it.assignmentId == 1022L }
        assertEquals(LocalDate.of(2027, 3, 3), today.due!!.atZone(EtlLogic.KST).toLocalDate())
        assertTrue(snap.assignments.first { it.assignmentId == 1012L }.missing)
    }

    @Test fun submissionCheckAndAssignmentDetail() {
        val c = client()
        val live = SubmissionCheck.live(c, 103, 1031, now)
        assertTrue(live.ok)
        assertEquals(listOf("fake-submission-guide.txt"), live.files)
        assertFalse(SubmissionCheck.live(c, 101, 1012, now).submitted)
        val a = c.getObject("/api/v1/courses/101/assignments/1013?include[]=submission")
        assertTrue(Queries.isGraded(a))
        // 과제 설명에 걸린 파일 링크를 기존 링크 파서가 읽는다
        assertEquals(setOf(5102L), Queries.linkedFileUrls(a.str("description"), 101).keys)
    }

    @Test fun filesListSearchAndDownload() {
        val c = client()
        assertEquals(2, c.getAll("/api/v1/courses/101/files?per_page=100").size)
        assertEquals(listOf(5101L), c.getAll("/api/v1/courses/101/files?search_term=RC&per_page=50").map { it.optLong("id") })
        assertEquals(listOf(5102L), c.getAll("/api/v1/courses/102/files?search_term=Submission%2Dguide").map { it.optLong("id") })
        assertEquals(emptyList<JSONObject>(), c.getAll("/api/v1/courses/101/modules?include[]=items&per_page=100"))
        assertEquals(emptyList<JSONObject>(), c.getAll("/api/v1/courses/101/folders?per_page=100"))

        // 기존 다운로드 경로(파일 메타 → url → 내려받기)
        val resolver = FileDownloadResolver(c::getObject, c::getAll) { _, _, _, _ -> throw EtlException("게시판 없음") }
        for (fid in listOf(5101L, 5102L)) {
            val got = resolver.retrieve(fid, FileDownloadResolver.Context(101, null, null, null, null)) { meta ->
                assertFalse(meta.optBoolean("locked_for_user", true))
                val out = ByteArrayOutputStream()
                val d = c.download(meta.getString("url"), out)
                assertEquals(meta.getLong("size"), d.bytes)
                assertEquals(d.bytes, out.size().toLong())
                assertEquals(MessageDigest.getInstance("SHA-256").digest(out.toByteArray()).joinToString("") { "%02x".format(it) }, d.sha256)
                JSONObject().put("name", meta.getString("display_name")).put("head", String(out.toByteArray(), Charsets.ISO_8859_1).take(20))
            }
            if (fid == 5101L) {
                assertEquals("fake-rc-lecture.pdf", got.getString("name"))
                assertTrue(got.getString("head").startsWith("%PDF-1.4"))
            } else {
                assertTrue(got.getString("head").startsWith("FAKE ETL"))
            }
        }
        // 과제 설명의 과목 경로 링크도 받는다
        val out = ByteArrayOutputStream()
        c.download("/courses/101/files/5102/download", out)
        assertTrue(out.toString("UTF-8").contains("Submit a PDF or TXT file"))
    }

    @Test fun samplePdfIsWellFormed() {
        val out = ByteArrayOutputStream()
        client().download("${EtlClient.BASE_URL}/files/5101/download", out)
        val pdf = String(out.toByteArray(), Charsets.US_ASCII)
        assertTrue(pdf.endsWith("%%EOF\n"))
        val xref = pdf.substringAfter("startxref\n").substringBefore('\n').toInt()
        assertTrue(pdf.startsWith("xref", xref))
        // xref에 적힌 위치마다 그 번호의 객체가 시작한다
        val offsets = Regex("(\\d{10}) 00000 n ").findAll(pdf).map { it.groupValues[1].toInt() }.toList()
        assertEquals(5, offsets.size)
        offsets.forEachIndexed { i, o -> assertTrue(pdf.startsWith("${i + 1} 0 obj", o)) }
    }

    @Test fun timetableWithoutCatalog() {
        val w = FakeEtl { now }.weekly(now.toEpochMilli())
        assertEquals("101,102,103", w.ids)
        val monday = TimetableLogic.day(w, LocalDate.of(2026, 11, 30))
        assertEquals(listOf("10:00"), monday.classes.map { it.start })
        assertTrue(monday.classes.single().course.contains("회로이론"))
        assertEquals(1, TimetableLogic.day(w, LocalDate.of(2026, 12, 1)).classes.size)
        assertEquals(0, TimetableLogic.day(w, LocalDate.of(2026, 12, 5)).classes.size)
        // eTL 캘린더 일정은 없다(오류가 아니라 빈 목록)
        assertEquals(emptyList<TimetableLogic.ClassRow>(), Timetable.calendarClasses(client(), w.courses, LocalDate.of(2026, 11, 30)))
        // 저장했다 읽어도 같은 수업
        assertEquals(w.courses, TimetableLogic.fromJson(TimetableLogic.toJson(w))!!.courses)
    }

    // ---- 없는 경로는 오류(실제 서버로 넘기지 않는다) -------------------------------

    @Test fun unknownPathsFailClosed() {
        val c = client()
        for (p in listOf(
            "/api/v1/users/self/todo", "/api/v1/courses/999", "/api/v1/courses/101/quizzes", "/api/v1/files/7777",
            "/api/v1/courses/101/assignments/9999", "/api/v1/courses/101/modules/1/items",
            "/api/v1/courses/101/external_tools/sessionless_launch?id=1&launch_type=course_navigation",
            "/api/v1/courses/101/discussion_topics/1020", "/api/v1/conversations?per_page=30",
        )) {
            try {
                c.get(p)
                fail("$p 는 오류여야 해요")
            } catch (e: EtlException) {
                assertEquals("fake-404", e.kind)
                assertEquals(FakeEtl.MISSING, e.message)
            }
        }
        expectEtl("fake-404") { c.getAll("/api/v1/courses/101/pages?per_page=100") }
        assertEquals(1020L, c.getObject("/api/v1/courses/102/discussion_topics/1020").optLong("id"))
    }

    @Test fun unknownDownloadsFailClosed() {
        val c = client()
        val sink = ByteArrayOutputStream()
        expectEtl("fake-404") { c.download("${EtlClient.BASE_URL}/files/7777/download", sink) }
        expectEtl("fake-404") { c.download("https://example.com/files/5101/download", sink) }
        expectEtl("fake-404") { c.download("https://user@myetl.snu.ac.kr/files/5101/download", sink) }
        expectEtl("fake-404") { c.download("${EtlClient.BASE_URL}/courses/101/pages/x", sink) }
        assertEquals(0, sink.size())
        try {
            c.download("${EtlClient.BASE_URL}/files/5101/download", sink, maxBytes = 10)
            fail()
        } catch (_: EtlException) {
        }
    }

    // ---- 실제 서버로 나갈 길이 없다 ------------------------------------------------

    /** 모든 요청이 응답기로만 가는지 세는 가짜 응답기. */
    private class Recorder : EtlBackend {
        val gets = mutableListOf<String>()
        val downloads = mutableListOf<String>()
        override fun get(pathAndQuery: String): Any {
            gets += pathAndQuery
            return if (pathAndQuery.endsWith("/self")) JSONObject().put("id", 1) else JSONArray().put(JSONObject().put("id", 1))
        }
        override fun download(rawUrl: String, out: OutputStream, maxBytes: Long): EtlClient.Download {
            downloads += rawUrl
            return EtlClient.Download(0, "")
        }
    }

    @Test fun everyRequestGoesToTheBackend() {
        val r = Recorder()
        EtlClient.demo = r
        val c = client()
        c.get("/api/v1/users/self")
        c.getObject("/api/v1/users/self")
        assertEquals(1, c.getAll("/api/v1/courses?per_page=100").size) // 다음 쪽 링크를 따라가지 않는다
        c.download("https://myetl.snu.ac.kr/files/1/download", ByteArrayOutputStream())
        assertEquals(listOf("/api/v1/users/self", "/api/v1/users/self", "/api/v1/courses?per_page=100"), r.gets)
        assertEquals(1, r.downloads.size)
        // /api/v1/ 밖 경로는 가상에서도 거절
        try { c.get("/login/oauth2/token"); fail() } catch (_: EtlException) {}
        assertEquals(3, r.gets.size)
    }

    @Test fun modeAndTokenMustAgree() {
        // 가상 모드에서 실제 토큰으로는 클라이언트를 만들 수 없다(실제 서버로 나갈 수 있는 유일한 길)
        expectEtl("fake-blocked") { EtlClient("real-looking-token-123") }
        assertSame(EtlClient.demo, EtlClient.backendFor(EtlClient.DEMO_TOKEN, EtlClient.demo))
        // 실제 모드에서 자리 표시 토큰은 서버로 보내지 않는다
        EtlClient.demo = null
        expectEtl("fake-blocked") { EtlClient(EtlClient.DEMO_TOKEN) }
        assertNull(EtlClient.backendFor("real-looking-token-123", null))
        EtlClient.requireReal() // 실제 모드에서는 통과
    }

    @Test fun clientMadeBeforeLeavingKeepsItsBackend() {
        // 가상 모드에서 만든 클라이언트는 모드가 바뀌어도 실제 서버로 가지 않는다
        val c = client()
        EtlClient.demo = null
        assertEquals(3, c.getAll(CourseAssignments.COURSES_PATH).size)
        expectEtl("fake-404") { c.get("/api/v1/users/self/todo") }
    }

    @Test fun otherSchoolTransportsAreBlocked() {
        expectEtl("fake-blocked") { EtlClient.requireReal() }
        // 수강편람: 연결을 열기 전에 멈춘다
        val ref = mapOf("openSchyy" to "2026", "openShtmFg" to "U000200002", "openDetaShtmFg" to "U000300001", "sbjtCd" to "X", "ltNo" to "001")
        val got = CatalogClient.fetch(listOf(ref))
        assertEquals(1, got.size)
        assertTrue(got[0].isFailure)
        assertTrue(got[0].exceptionOrNull()!!.message!!.contains("가상 eTL"))
        try { CatalogClient.syllabus(ref); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("가상 eTL")) }
        try {
            CatalogClient.downloadAttachment("https://shine.snu.ac.kr/com/download/noflt/downloadWebFile.action?x=1", ByteArrayOutputStream(), 10)
            fail()
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("가상 eTL"))
        }
        // 게시판(LearningX): 과목 메뉴에 게시판이 없다고 답하고 실행 요청은 보내지 않는다
        val board = BoardClient(client(), "demo")
        try {
            board.boards(101)
            fail()
        } catch (e: EtlException) {
            assertEquals(BoardClient.NO_BOARD, e.message)
        }
    }

    @Test fun schoolLinksAreRecognised() {
        val link = kr.snu.etlassistant.notify.LearningXLink
        for (h in listOf("myetl.snu.ac.kr", "sugang.snu.ac.kr", "SHINE.snu.ac.kr", "snu.ac.kr", "nsso.snu.ac.kr.")) assertTrue(h, link.isSchoolHost(h))
        for (h in listOf(null, "", "example.com", "snu.ac.kr.evil.com", "notsnu.ac.kr", "chatgpt.com", "ocw.mit.edu")) assertFalse(h.toString(), link.isSchoolHost(h))
    }

    // ---- 끝내기: 무엇을 지우고 무엇을 남기는가 --------------------------------------

    @Test fun wipeListCoversDisconnectAndLocalItems() {
        val clear = DemoWipe.CLEAR_PREFS
        // "eTL 연결 해제"가 지우는 저장소
        for (n in listOf("etl_snapshot", "notify_watch", "notify_files", "score_stats", "grade_files", "student_id")) assertTrue(n, n in clear)
        // 가상 모드에서 만든 것: 내 마감, 시간표(직접 넣은 수업 포함), 보강·휴강, 숨김, 알림 기록
        for (n in listOf("my_deadlines", "timetable", "timetable_changes", "hidden_assignments", "course_filter", "notify_history", "pending_notices")) assertTrue(n, n in clear)
        // 실제 토큰 저장소와 설정은 지우지 않는다
        for (n in DemoWipe.KEEP_PREFS + listOf("etl_secure", "demo_mode")) {
            assertFalse(n, n in clear)
            assertFalse(n, n in DemoWipe.REMOVE_KEYS.keys)
        }
        assertEquals(clear.size, clear.toSet().size)
        assertEquals(listOf("completed"), DemoWipe.REMOVE_KEYS["onboarding"])
        assertTrue("pendingThreadDeletes" in DemoWipe.REMOVE_KEYS.getValue("app_settings"))
        // 들어가기를 막는 저장소는 모두 끝낼 때 지우는 저장소다(지워질 수 있는 실제 데이터가 있으면 못 들어간다)
        assertTrue(clear.containsAll(DemoWipe.USER_DATA_PREFS))
    }

    @Test fun wipeFilesRemovesChatsAndWorkspaceButKeepsLogin() {
        val root = Files.createTempDirectory("demo-wipe").toFile()
        try {
            val files = File(root, "files")
            val noBackup = File(root, "no_backup")
            val cache = File(root, "cache")
            fun put(base: File, path: String) = File(base, path).apply { parentFile!!.mkdirs(); writeText("x") }
            put(files, "chats/index.json")
            put(files, "chats/abc.json")
            put(files, "chat.json")
            put(files, "workspace/etl-files/5101-fake-rc-lecture.pdf")
            put(files, "workspace/uploads/a.png")
            put(files, "codex-home/sessions/2026/11/30/rollout-x.jsonl")
            put(files, "codex-home/state.sqlite")
            put(files, "codex-home/config.toml")
            val auth = put(files, "codex-home/auth.json")
            val authTmp = put(files, "codex-home/.auth-1")
            val log = put(files, "phase0.log")
            put(noBackup, "grade-files/a.xlsx")
            put(cache, "ics/youngmin.ics")
            val otherCache = put(cache, "other/keep.bin")

            assertTrue(DemoWipe.hasUserData(files) { true })
            assertEquals(10, DemoWipe.wipeFiles(files, noBackup, cache))

            assertFalse(File(files, "chats").exists())
            assertFalse(File(files, "chat.json").exists())
            assertFalse(File(files, "workspace").exists())
            assertFalse(File(noBackup, "grade-files").exists())
            assertFalse(File(cache, "ics").exists())
            assertEquals(setOf("auth.json", ".auth-1"), File(files, "codex-home").list()!!.toSet())
            assertTrue(auth.exists() && authTmp.exists() && log.exists() && otherCache.exists())
            assertFalse(DemoWipe.hasUserData(files) { true })
            // 다시 불러도 안전하다
            assertEquals(0, DemoWipe.wipeFiles(files, noBackup, cache))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun entryIsRefusedWhenThePhoneHasRealData() {
        val root = Files.createTempDirectory("demo-enter").toFile()
        try {
            // 새 폰: 저장소가 모두 비었고 파일도 없다
            assertFalse(DemoWipe.hasUserData(root) { true })
            // 빈 대화 색인만 있는 것은 데이터가 아니다
            File(root, "chats").mkdirs()
            File(root, "chats/index.json").writeText("[]")
            File(root, "workspace/etl-files").mkdirs()
            assertFalse(DemoWipe.hasUserData(root) { true })
            // 내 마감이 하나라도 있으면 실제로 쓰던 폰
            assertTrue(DemoWipe.hasUserData(root) { it != "my_deadlines" })
            assertTrue(DemoWipe.hasUserData(root) { it != "timetable" })
            // 대화나 받은 파일이 있어도 마찬가지
            File(root, "chats/index.json").writeText("[{\"id\":\"a\"}]")
            assertTrue(DemoWipe.hasUserData(root) { true })
            File(root, "chats/index.json").writeText("[]")
            File(root, "workspace/etl-files/1-a.pdf").writeText("x")
            assertTrue(DemoWipe.hasUserData(root) { true })
        } finally {
            root.deleteRecursively()
        }
    }
}
