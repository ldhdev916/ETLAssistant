package kr.snu.etlassistant.etl

/*
 * 성적 통계 과목별 보기(2026-11-30 사용자 요청 "과목별로 볼 수 있으면"). 순수 함수: 과목 칩 목록, 과목 요약(항목 수, 평균 대비,
 * 위치 추이, 보류 항목 수). 등수를 지어내지 않는다: 위치는 [ScoreStats.position]이 낸 값(파일로 센 정확한 값 또는 어림 범위)만 쓰고,
 * 모르는 칸(내 점수·평균 없음, 평균만 있어 %를 모름)은 뺀다.
 */
object ScoreSummary {
    const val ALL = "all"

    data class Course(val key: String, val name: String)

    /** 같은 과목: eTL 과목 ID가 있으면 ID, 없으면 이름. */
    fun courseKey(e: ScoreStatEntry): String = e.courseId?.let { "id:$it" } ?: "name:${e.courseName.ifBlank { "과목 정보 없음" }}"

    /** 칩에 보일 과목(통계가 있는 과목만, 이름순). */
    fun courses(rows: List<ScoreRow>): List<Course> = rows.groupBy { courseKey(it.entry) }
        .map { (k, list) -> Course(k, list.maxByOrNull { it.entry.fetchedAt }!!.entry.courseName.ifBlank { "과목 정보 없음" }) }
        .sortedBy { it.name }

    /** 저장된 선택이 지금도 있으면 그대로, 없으면 전체. */
    fun selected(saved: String?, courses: List<Course>): String = saved?.takeIf { s -> s == ALL || courses.any { it.key == s } } ?: ALL

    /** 그 과목 카드(날짜순: 먼저 저장된 것부터). */
    fun rowsOf(rows: List<ScoreRow>, key: String): List<ScoreRow> =
        if (key == ALL) rows else rows.filter { courseKey(it.entry) == key }.sortedBy { it.entry.fetchedAt }

    data class Diff(val title: String, val diff: Double) {
        val label: String get() = when {
            kotlin.math.abs(diff) < 0.05 -> "평균과 같음"
            diff > 0 -> "+${ScoreStats.num(diff)}점"
            else -> "−${ScoreStats.num(-diff)}점"
        }
    }

    /** 위치 추이 한 점. [label]은 "상위 13%"(정확) 또는 "상위 약 30~40%"(어림) 그대로. */
    data class Point(val title: String, val at: Long, val label: String, val exact: Boolean)

    data class Summary(val count: Int, val diffs: List<Diff>, val trend: List<Point>, val pending: Int)

    fun of(rows: List<ScoreRow>, pending: Int): Summary {
        val sorted = rows.sortedBy { it.entry.fetchedAt }
        val diffs = sorted.mapNotNull { r ->
            val e = r.entry
            val my = e.myScore ?: return@mapNotNull null
            val mean = e.stats.mean ?: return@mapNotNull null
            Diff(e.title, my - mean)
        }
        val trend = sorted.mapNotNull { r ->
            val e = r.entry
            val pos = ScoreStats.position(e.stats, e.myScore) ?: return@mapNotNull null
            when (pos.kind) {
                ScorePosition.Kind.EXACT -> Point(e.title, e.fetchedAt, "상위 ${pos.topLow}%", true)
                ScorePosition.Kind.QUARTILES, ScorePosition.Kind.NORMAL -> Point(e.title, e.fetchedAt, pos.label, false)
                ScorePosition.Kind.MEAN -> null
            }
        }
        return Summary(rows.size, diffs, trend, pending)
    }
}
