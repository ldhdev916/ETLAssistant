package kr.snu.etlassistant.notify

import kr.snu.etlassistant.etl.BoardClient
import kr.snu.etlassistant.etl.EtlAuthException
import kr.snu.etlassistant.etl.EtlException
import kr.snu.etlassistant.etl.Queries
import kr.snu.etlassistant.etl.ScoreStatEntry
import kr.snu.etlassistant.etl.ScoreStatsParser
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** 성적 화면에서 현재 학기 게시판의 성적 공지를 읽는다. 본문은 데이터로만 파싱하며 실행하지 않는다. */
object BoardScoreStats {
    /** [files]: 성적 글에 붙은 xlsx·csv(받기·읽기는 [GradeFileSync]). */
    data class Result(val entries: List<ScoreStatEntry>, val errors: List<String>,
                      val files: List<Pair<kr.snu.etlassistant.etl.GradeFileSource, kr.snu.etlassistant.etl.GradeFileRef>> = emptyList())
    private val CANDIDATE = Regex("성적|점수|채점|통계|분포|결과|\\bgrades?\\b|\\bscores?\\b|\\bresults?\\b|\\bQ[123]\\b", RegexOption.IGNORE_CASE)
    private val NOTICE_BOARD = Regex("공지|notice|announcement", RegexOption.IGNORE_CASE)
    private const val MAX_PAGES = 10
    private const val MAX_POSTS = 40
    /** 받아 둔 과제 목록이 이보다 오래됐으면 화면을 열 때 새로 받는다(내 일정 화면과 같은 기준). */
    const val SNAPSHOT_MAX_AGE_MS = 3 * 3600_000L
    /** 공지 120일분·게시판을 다시 훑는 간격. 게시판은 과목마다 여러 요청이 들어 화면을 열 때마다 하지 않는다. */
    const val SCAN_INTERVAL_MS = 6 * 3600_000L

    /** 성적 통계 화면을 열 때 뒤에서 새로 받을지. 수동 새로고침은 이 판정 없이 언제나 받는다. */
    fun shouldAutoRefresh(cachedAt: Long?, scannedAt: Long?, now: Long): Boolean =
        cachedAt == null || now - cachedAt > SNAPSHOT_MAX_AGE_MS || scannedAt == null || now - scannedAt > SCAN_INTERVAL_MS || scannedAt > now

    fun fetch(client: BoardClient, courses: List<CourseRef>, assignments: List<AssignmentItem>, now: Instant): Result =
        fetch(courses, assignments, now, client::boards, { cid, bid, page -> client.posts(cid, bid, page, "") },
            { cid, bid, pid -> client.post(cid, bid, pid, structuredText = true) })

    /** 의존성을 함수로 받아 페이지 이동·일부 실패·게시판 출처 구분을 네트워크 없이 검증한다. */
    internal fun fetch(
        courses: List<CourseRef>, assignments: List<AssignmentItem>, now: Instant,
        boards: (Long) -> JSONObject,
        posts: (Long, Long, Int) -> JSONObject,
        post: (Long, Long, Long) -> JSONObject,
    ): Result {
        val entries = mutableListOf<ScoreStatEntry>()
        val errors = mutableListOf<String>()
        val files = mutableListOf<Pair<kr.snu.etlassistant.etl.GradeFileSource, kr.snu.etlassistant.etl.GradeFileRef>>()
        for (course in courses) {
            try {
                val list = boards(course.id).optJSONArray("boards") ?: JSONArray()
                // 과목마다 본문은 [MAX_POSTS]개, 게시판마다 목록은 [MAX_PAGES]쪽까지. 넘치면 일부만 읽었다고 알린다.
                var budget = MAX_POSTS
                var partial = false
                for (i in 0 until list.length()) {
                    val board = list.optJSONObject(i) ?: continue
                    val bid = board.optLong("board_id").takeIf { it > 0 } ?: continue
                    if (budget <= 0) { partial = true; break }
                    // 익명 토론 게시판에도 교수·조교가 공지로 고정한 성적 글이 있다. 그 밖의 학생 글은 읽지 않는다.
                    val noticeBoard = !board.optBoolean("anonymous") && NOTICE_BOARD.containsMatchIn(board.optString("title"))
                    try {
                        var page = 1
                        val seen = mutableSetOf<Long>()
                        pages@ while (true) {
                            val response = posts(course.id, bid, page)
                            val items = response.optJSONArray("posts") ?: JSONArray()
                            if (items.length() == 0) break
                            for (j in 0 until items.length()) {
                                val item = items.optJSONObject(j) ?: continue
                                if (!noticeBoard && !item.optBoolean("notice")) continue
                                val pid = item.optLong("post_id").takeIf { it > 0 } ?: continue
                                if (!seen.add(pid) || !candidate(item)) continue
                                if (budget <= 0) { partial = true; break@pages }
                                budget--
                                try {
                                    val body = post(course.id, bid, pid)
                                    entries += parse(course, bid, pid, body, assignments, now)
                                    kr.snu.etlassistant.etl.GradeFiles.fromBoard(body.optJSONArray("attachments")).forEach { f ->
                                        files += kr.snu.etlassistant.etl.GradeFileSource(course.id, course.name, "board", pid, bid, body.optString("title")) to f
                                    }
                                } catch (e: EtlAuthException) { throw e
                                } catch (_: EtlException) { errors += "${course.name}: 성적 게시글을 읽지 못했어요" }
                            }
                            val last = response.optInt("last_page", page)
                            if (page >= last) break
                            if (page >= MAX_PAGES) { partial = true; break }
                            page++
                        }
                    } catch (e: EtlAuthException) { throw e
                    } catch (_: EtlException) { errors += "${course.name}: 게시판을 읽지 못했어요" }
                }
                if (partial) errors += "${course.name}: 성적 게시글이 많아 일부만 확인했어요"
            } catch (e: EtlAuthException) { throw e
            } catch (e: EtlException) {
                if (e.kind != "no-board") errors += "${course.name}: 게시판을 읽지 못했어요"
            }
        }
        return Result(entries.distinctBy { it.id }, errors.distinct(), files.distinctBy { (s, f) -> s.tag + f.fileId })
    }

    internal fun candidate(p: JSONObject): Boolean =
        !p.optBoolean("secret") && !p.optBoolean("reply") &&
            (CANDIDATE.containsMatchIn(p.optString("title")) || ScoreStatsParser.examKey(p.optString("title")) != null)

    internal fun parse(course: CourseRef, bid: Long, pid: Long, post: JSONObject, assignments: List<AssignmentItem>, now: Instant): List<ScoreStatEntry> {
        val title = post.optString("title")
        val text = post.optString("text")
        if (!Queries.mayHaveScoreStats(title, text)) return emptyList()
        val announcement = AnnouncementItem(pid, course.id, course.name, title, now, null, text,
            scoreStats = true, parsedStats = ScoreStatsParser.parse(title, text))
        return ScoreStatsAuto.entries(announcement, assignments, now.toEpochMilli()).map { e ->
            e.copy(id = "board:${course.id}:$bid:$pid:${e.id.substringAfter("ann:$pid:")}",
                sourceAnnouncementId = null, sourceBoardId = bid, sourcePostId = pid)
        }
    }
}
