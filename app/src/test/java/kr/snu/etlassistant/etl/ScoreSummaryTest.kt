package kr.snu.etlassistant.etl

import org.junit.Assert.*
import org.junit.Test

class ScoreSummaryTest {
    private fun row(id: String, cid: Long?, course: String, title: String, at: Long, stats: ScoreStatistics, my: Double?) =
        ScoreRow(ScoreStatEntry(id, ScoreSource.MANUAL, cid, course, null, title, stats, my, null, at), listOf(id), listOf(ScoreSource.MANUAL))

    private val rows = listOf(
        row("a", 1, "2026-2 선형대수(001)", "기말고사", 300, ScoreStatistics(min = 0.0, max = 100.0, count = 10, mean = 60.0, exact = ExactRank(80.0, 1, 1)), 80.0),
        row("b", 1, "2026-2 선형대수(001)", "중간고사", 100, ScoreStatistics(min = 0.0, q1 = 40.0, median = 50.0, q3 = 70.0, max = 100.0, mean = 52.0), 75.0),
        row("c", 1, "2026-2 선형대수(001)", "퀴즈 1", 200, ScoreStatistics(mean = 8.0, max = 10.0), 7.0),
        row("d", 1, "2026-2 선형대수(001)", "퀴즈 2", 250, ScoreStatistics(mean = 6.0), null),
        row("e", 2, "2026-2 일반물리", "중간고사", 150, ScoreStatistics(mean = 50.0), 50.0),
        row("f", null, "직접 넣은 과목", "시험", 10, ScoreStatistics(mean = 1.0), null),
    )

    @Test fun coursesAndSelection() {
        val courses = ScoreSummary.courses(rows)
        assertEquals(listOf("id:1", "id:2", "name:직접 넣은 과목"), courses.map { it.key })
        assertEquals("id:2", ScoreSummary.selected("id:2", courses))
        assertEquals(ScoreSummary.ALL, ScoreSummary.selected("id:9", courses)) // 사라진 과목은 전체로
        assertEquals(ScoreSummary.ALL, ScoreSummary.selected(null, courses))
        assertEquals(rows, ScoreSummary.rowsOf(rows, ScoreSummary.ALL))
        assertEquals(listOf("중간고사", "퀴즈 1", "퀴즈 2", "기말고사"), ScoreSummary.rowsOf(rows, "id:1").map { it.entry.title })
    }

    @Test fun summaryUsesOnlyKnownValuesInDateOrder() {
        val s = ScoreSummary.of(ScoreSummary.rowsOf(rows, "id:1"), pending = 2)
        assertEquals(4, s.count)
        assertEquals(2, s.pending)
        // 내 점수와 평균이 둘 다 있는 항목만.
        assertEquals(listOf("중간고사" to "+23점", "퀴즈 1" to "−1점", "기말고사" to "+20점"), s.diffs.map { it.title to it.label })
        // 위치: 사분위 어림(범위) → 평균만 있는 퀴즈는 % 모름이라 뺌 → 파일로 센 정확한 값.
        assertEquals(listOf("중간고사", "기말고사"), s.trend.map { it.title })
        assertFalse(s.trend[0].exact)
        assertTrue(s.trend[0].label.startsWith("상위 약"))
        assertEquals("상위 20%", s.trend[1].label)
        assertTrue(s.trend[1].exact)
        assertEquals("평균과 같음", ScoreSummary.of(ScoreSummary.rowsOf(rows, "id:2"), 0).diffs.single().label)
        assertTrue(ScoreSummary.of(ScoreSummary.rowsOf(rows, "id:2"), 0).trend.isEmpty())
    }
}
