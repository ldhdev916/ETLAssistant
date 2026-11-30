package kr.snu.etlassistant.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kr.snu.etlassistant.etl.BoardClient
import kr.snu.etlassistant.etl.BoardSession
import kr.snu.etlassistant.etl.CourseAssignments
import kr.snu.etlassistant.etl.EtlClient
import kr.snu.etlassistant.etl.EtlLogic
import kr.snu.etlassistant.etl.Queries
import kr.snu.etlassistant.etl.ScoreStats
import kr.snu.etlassistant.etl.ScoreStatsParser
import kr.snu.etlassistant.etl.ScoreStatsStore
import kr.snu.etlassistant.etl.TokenStore
import kr.snu.etlassistant.notify.BoardScoreStats
import kr.snu.etlassistant.notify.CourseRef
import kr.snu.etlassistant.notify.SnapshotCache
import kr.snu.etlassistant.notify.SnapshotFetcher
import java.time.Instant
import java.time.ZonedDateTime

/**
 * 디버그 빌드 전용: eTL이 과제 점수 분포(`include[]=score_statistics`)를 주는지 살펴본다(GET만).
 * 저장된 토큰으로 [EtlClient]를 그대로 쓰며, 로그에는 **집계 사실만** 남긴다: 과목별 통계가 있는 과제 수, 나타난 키 이름,
 * 내 점수(submission.score)가 있는지 여부, 통계가 있는 과제 이름. 점수 값·토큰은 남기지 않는다.
 * 최근 120일 공지 중 분포 관련 낱말이 있는 것은 과목과 제목만 남긴다. 기기 안 읽기([ScoreStatsParser])가 받아들이는지와
 * 읽은 칸 이름(min/mean…), eTL 과제와 맞는지·내 점수가 있는지 여부(값 없이)도 남긴다.
 *
 *   adb shell am broadcast -n kr.snu.etlassistant.phase0/kr.snu.etlassistant.debug.ScoreStatsProbeReceiver [--ez all_terms true]
 *   adb shell am broadcast -n …/kr.snu.etlassistant.debug.ScoreStatsProbeReceiver --ez boards true [--es course 제어] [--ez all_terms true]
 *   adb shell am broadcast -n …/kr.snu.etlassistant.debug.ScoreStatsProbeReceiver --ez files true   (성적 파일 xlsx·csv: 개수·열 이름·찾기 결과만)
 *   adb logcat -s ScoreProbe
 */
class ScoreStatsProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val allTerms = intent.getBooleanExtra("all_terms", false)
        val shape = intent.getBooleanExtra("shape", false)
        val boards = intent.getBooleanExtra("boards", false)
        val files = intent.getBooleanExtra("files", false)
        val course = intent.getStringExtra("course")?.trim()?.takeIf { it.isNotEmpty() }
        val app = context.applicationContext
        Thread {
            try {
                if (files) probeFiles(app) else if (boards) probeBoards(app, allTerms, course) else probe(app, allTerms, shape)
            } catch (e: Throwable) {
                Log.i(TAG, "error: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }.start()
    }

    /**
     * 게시판 성적 공지 수집 검증(`--ez boards true`). 성적 통계 화면의 새로고침과 같은 경로로 수집·저장한다.
     * 로그에는 게시판 이름·글 수·글 제목과 읽기 결과만 남기고, 집계 통계(최저·사분위·평균 등) 값은 `--es course <과목명 일부>`로
     * 고른 과목만 남긴다. 토큰·개인별 점수·내 점수는 남기지 않는다. `all_terms`면 지난 학기 중 그 과목도 본다.
     */
    private fun probeBoards(context: Context, allTerms: Boolean, courseFilter: String?) {
        val token = TokenStore(context).load()
        if (token.isNullOrEmpty()) { Log.i(TAG, "토큰 없음"); return }
        val client = EtlClient(token)
        val snapshot = SnapshotFetcher.fetch(client, Instant.now(), announcementDays = 120)
        SnapshotCache(context).save(snapshot)
        fun picked(name: String) = courseFilter != null && name.contains(courseFilter, ignoreCase = true)
        val courses = if (allTerms && courseFilter != null) client.getAll(CourseAssignments.COURSES_PATH)
            .filter { !it.optBoolean("access_restricted_by_date") && picked(it.optString("name")) }
            .map { CourseRef(it.optLong("id"), it.optString("name")) } else snapshot.courses
        val names = courses.associate { it.id to it.name }
        val boardClient = BoardClient(client, BoardSession.ownerOf(token))
        val result = BoardScoreStats.fetch(courses, snapshot.assignments, snapshot.takenAt,
            { cid -> boardClient.boards(cid).also { r ->
                val list = r.optJSONArray("boards")
                val titles = (0 until (list?.length() ?: 0)).mapNotNull { list?.optJSONObject(it) }
                    .joinToString { "${it.optLong("board_id")}:${it.optString("title")}${if (it.optBoolean("anonymous")) "(익명)" else ""}" }
                Log.i(TAG, "게시판 목록 · ${names[cid]} · $titles")
            } },
            { cid, bid, page -> boardClient.posts(cid, bid, page, "").also { r ->
                Log.i(TAG, "게시글 목록 · course=$cid board=$bid page=$page count=${r.optJSONArray("posts")?.length()} last=${r.opt("last_page")}")
            } },
            { cid, bid, pid -> boardClient.post(cid, bid, pid, structuredText = true).also { p ->
                val r = ScoreStatsParser.parse(p.optString("title"), p.optString("text"))
                Log.i(TAG, "게시글 읽기 · ${p.optString("title")} · confident=${r.confident} reason=${r.reason}")
            } })
        ScoreStatsStore(context).addNew(result.entries)
        Log.i(TAG, "게시판 통계=${result.entries.size} 오류=${result.errors.size}")
        result.errors.forEach { Log.i(TAG, it) }
        result.entries.filter { picked(it.courseName) }.forEach { e ->
            Log.i(TAG, "게시판 집계 · ${e.courseName} · ${e.title} · ${ScoreStats.statsText(e.stats)}")
        }
    }

    /**
     * 성적 파일 처리 검증(`--ez files true`): 공지 120일·게시판의 성적 글 첨부(xlsx·csv)를 앱과 같은 경로로 받아 읽고 저장한다(처리 기록 무시).
     * 로그에는 파일 수, 열 이름(시험 키), 인원 수 여부 없이 찾기 결과(FOUND/NOT_FOUND/…)와 후보 수만 남긴다. 점수·학번·이름은 남기지 않는다.
     */
    private fun probeFiles(context: Context) {
        val token = TokenStore(context).load()
        if (token.isNullOrEmpty()) { Log.i(TAG, "토큰 없음"); return }
        val client = EtlClient(token)
        val snapshot = kr.snu.etlassistant.notify.SnapshotFetcher.fetch(client, java.time.Instant.now(), announcementDays = 120)
        val annFiles = snapshot.announcements.flatMap { a -> a.gradeFiles.map { kr.snu.etlassistant.etl.GradeFileSource(a.courseId, a.courseName, "ann", a.id, null, a.title) to it } }
        val board = kr.snu.etlassistant.notify.BoardScoreStats.fetch(kr.snu.etlassistant.etl.BoardClient(client, kr.snu.etlassistant.etl.BoardSession.ownerOf(token)),
            snapshot.courses, snapshot.assignments, snapshot.takenAt)
        Log.i(TAG, "성적 파일 · 공지 ${annFiles.size}개 · 게시판 ${board.files.size}개 · 학번 직접 입력 필요=${kr.snu.etlassistant.notify.StudentIdStore(context).needsManual}")
        val saved = kr.snu.etlassistant.notify.GradeFileSync.process(context, token, annFiles + board.files, snapshot.assignments, snapshot.takenAt,
            limit = 20, force = true) { src, r -> Log.i(TAG, "파일 · ${src.courseName} · ${src.type} · ${kr.snu.etlassistant.notify.GradeFileSync.probe(r)}") }
        Log.i(TAG, "저장 ${saved.size}개(내 점수 ${saved.count { it.myScore != null }}개) · 보류 ${kr.snu.etlassistant.notify.GradeFileStore(context).pending().size}개")
    }

    private fun probe(context: Context, allTerms: Boolean, shape: Boolean) {
        val token = TokenStore(context).load()
        if (token.isNullOrEmpty()) { Log.i(TAG, "토큰 없음"); return }
        val client = EtlClient(token)
        val all = client.getAll(CourseAssignments.COURSES_PATH)
        val courses = if (allTerms) all.filter { !it.optBoolean("access_restricted_by_date", false) } else EtlLogic.currentCourses(all)
        Log.i(TAG, "courses=${courses.size} (all=${all.size}, allTerms=$allTerms)")
        val keyTotals = sortedMapOf<String, Int>()
        var withStats = 0
        val mapped = mutableListOf<kr.snu.etlassistant.notify.AssignmentItem>()
        var graded = 0
        for (c in courses) {
            val cid = c.optLong("id")
            val name = c.optString("name")
            val term = c.optJSONObject("term")?.optString("name").orEmpty()
            val list = try {
                client.getAll("/api/v1/courses/$cid/assignments?include[]=submission&include[]=score_statistics&order_by=due_at&per_page=100")
            } catch (e: Exception) {
                Log.i(TAG, "[$term] $name: 실패 ${e.javaClass.simpleName}"); continue
            }
            mapped += kr.snu.etlassistant.notify.SnapshotFetcher.mapAssignments(cid, name, list, Instant.now())
            val stats = list.filter { it.has("score_statistics") && !it.isNull("score_statistics") }
            val gradedHere = list.count { a -> a.optJSONObject("submission")?.let { s -> s.has("score") && !s.isNull("score") } == true }
            graded += gradedHere
            withStats += stats.size
            val keys = sortedSetOf<String>()
            stats.forEach { a -> a.optJSONObject("score_statistics")?.keys()?.forEach { keys += it; keyTotals[it] = (keyTotals[it] ?: 0) + 1 } }
            Log.i(TAG, "[$term] $name: assignments=${list.size} graded(mine)=$gradedHere stats=${stats.size} keys=$keys")
            for (a in stats) {
                val s = a.optJSONObject("submission")
                val mine = s != null && s.has("score") && !s.isNull("score")
                Log.i(TAG, "   · ${a.optString("name")} | myScore=${if (mine) "있음" else "없음"} | points_possible=${if (a.isNull("points_possible")) "없음" else "있음"}")
            }
        }
        Log.i(TAG, "합계: graded(mine)=$graded withStats=$withStats keys=$keyTotals")

        // 공지: 최근 120일(현재 학기 과목만, 한 번에 최대 10과목씩).
        val cur = EtlLogic.currentCourses(all)
        val now = Instant.now()
        val kst = { t: Instant -> ZonedDateTime.ofInstant(t, EtlLogic.KST).toLocalDate().toString() }
        val names = cur.associate { it.optLong("id") to it.optString("name") }
        var annTotal = 0
        var hits = 0
        cur.chunked(10).forEach { chunk ->
            val ctx = chunk.joinToString("&") { "context_codes[]=course_${it.optLong("id")}" }
            val items = try {
                client.getAll("/api/v1/announcements?$ctx&start_date=${kst(now.minusSeconds(120L * 86400))}&end_date=${kst(now.plusSeconds(86400))}&per_page=50")
            } catch (e: Exception) { Log.i(TAG, "공지 실패 ${e.javaClass.simpleName}"); emptyList() }
            annTotal += items.size
            for (a in items) {
                val title = a.optString("title")
                val text = title + "\n" + EtlLogic.htmlToText(a.optString("message"), 20000)
                val found = KEYWORDS.filter { it.containsMatchIn(text) }.map { it.pattern }
                val img = Regex("<img", RegexOption.IGNORE_CASE).containsMatchIn(a.optString("message"))
                val cid = a.optString("context_code").substringAfterLast('_').toLongOrNull()
                if (found.isNotEmpty()) {
                    hits++
                    Log.i(TAG, "공지 · ${names[cid] ?: cid} · $title | 낱말=$found | 이미지=${if (img) "있음" else "없음"}")
                }
                // 기기 안 읽기(ScoreStatsParser): 받아들이는지, 항목·칸 이름, eTL 과제와 맞는지(점수 값은 남기지 않는다).
                val full = ScoreStatsParser.textFromHtml(a.optString("message"))
                if (Queries.mayHaveScoreStats(title, full)) {
                    val r = ScoreStatsParser.parse(title, full)
                    val item = kr.snu.etlassistant.notify.AnnouncementItem(a.optLong("id"), cid ?: 0, names[cid] ?: "", title, now, null, "", true, r)
                    val entries = kr.snu.etlassistant.notify.ScoreStatsAuto.entries(item, mapped, now.toEpochMilli())
                    Log.i(TAG, "읽기 · ${names[cid] ?: cid} · $title | confident=${r.confident}" + (r.reason?.let { " ($it)" } ?: "") +
                        " | 항목=" + r.items.joinToString("; ") { "${it.label ?: "-"}${it.section?.let { s -> "/${s}분반" } ?: ""}:${it.fieldNames}" } +
                        " | 저장 대상=${entries.size} 과제 맞춤=${entries.count { it.assignmentId != null }} 내 점수 있음=${entries.count { it.myScore != null }}")
                    // shape=true: 분포 낱말이 있는 줄의 모양만(숫자는 #으로 가림) 남겨 형식을 본다.
                    // 분포 낱말이 있는 줄만, 숫자는 #으로, 주소·메일이 있는 줄은 뺀다.
                    if (shape) full.split('\n').filter { l -> (KEYWORDS.any { it.containsMatchIn(l) } || '|' in l) && '@' !in l && "http" !in l }.take(25)
                        .forEach { l -> Log.i(TAG, "   모양: " + l.replace(Regex("\\d"), "#").take(160)) }
                }
            }
        }
        Log.i(TAG, "공지 합계: $annTotal 개 중 분포 관련 $hits 개")
    }

    private companion object {
        const val TAG = "ScoreProbe"
        val KEYWORDS = listOf("Q0", "Q1", "Q2", "Q3", "Q4", "average", "deviation", "평균", "표준편차", "히스토그램", "분포", "중앙값", "median", "mean", "std", "사분위", "최고점", "최저점")
            .map { Regex(Regex.escape(it), RegexOption.IGNORE_CASE) }
    }
}
