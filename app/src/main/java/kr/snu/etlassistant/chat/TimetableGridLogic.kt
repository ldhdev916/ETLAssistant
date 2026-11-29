package kr.snu.etlassistant.chat

import kr.snu.etlassistant.etl.TimetableLogic

/** 시간·요일·겹치는 수업의 배치. 화면 크기와 독립적이라 단위 테스트로 검증한다. */
object TimetableGridLogic {
    data class Block(
        val course: TimetableLogic.CourseMeetings,
        val meeting: TimetableLogic.Meeting,
        val startMinute: Int,
        val endMinute: Int,
        val lane: Int = 0,
        val lanes: Int = 1,
    ) {
        val duration: Int get() = endMinute - startMinute
    }

    data class Grid(val days: List<String>, val startHour: Int, val endHour: Int, val blocks: List<Block>)

    private fun minutes(time: String): Int = time.take(2).toInt() * 60 + time.takeLast(2).toInt()

    fun build(courses: List<TimetableLogic.CourseMeetings>): Grid {
        val valid = courses.flatMap { course ->
            course.meetings.mapNotNull { meeting ->
                if (meeting.day.length != 1 || meeting.day[0] !in TimetableLogic.WEEKDAYS) return@mapNotNull null
                val start = TimetableLogic.normTime(meeting.start) ?: return@mapNotNull null
                val end = TimetableLogic.normTime(meeting.end) ?: return@mapNotNull null
                if (start >= end) return@mapNotNull null
                Block(course, meeting.copy(start = start, end = end), minutes(start), minutes(end))
            }
        }.distinctBy { listOf(it.course.courseId, it.meeting.day, it.startMinute, it.endMinute) }
        val dayCount = maxOf(5, (valid.maxOfOrNull { TimetableLogic.WEEKDAYS.indexOf(it.meeting.day) } ?: 4) + 1)
        val days = TimetableLogic.WEEKDAYS.take(dayCount).map { it.toString() }
        val positioned = mutableListOf<Block>()
        days.forEach { day ->
            val group = mutableListOf<Block>()
            var groupEnd = -1
            fun flush() {
                val ends = mutableListOf<Int>()
                val assigned = group.map { block ->
                    val free = ends.indexOfFirst { it <= block.startMinute }
                    val lane = if (free >= 0) free else ends.size.also { ends += 0 }
                    ends[lane] = block.endMinute
                    block.copy(lane = lane)
                }
                positioned += assigned.map { it.copy(lanes = ends.size) }
                group.clear()
            }
            valid.filter { it.meeting.day == day }
                .sortedWith(compareBy({ it.startMinute }, { it.endMinute }, { it.course.courseId }))
                .forEach { block ->
                    if (group.isNotEmpty() && block.startMinute >= groupEnd) flush()
                    if (group.isEmpty()) groupEnd = block.endMinute else groupEnd = maxOf(groupEnd, block.endMinute)
                    group += block
                }
            if (group.isNotEmpty()) flush()
        }
        return Grid(
            days,
            minOf(9, valid.minOfOrNull { it.startMinute / 60 } ?: 9),
            maxOf(18, valid.maxOfOrNull { (it.endMinute + 59) / 60 } ?: 18).coerceAtMost(24),
            positioned,
        )
    }

    /**
     * 수강편람 강의실 "동-호"를 "N동 M호"로 읽기 쉽게 바꾼다.
     *
     * 서울대 동번호·호실 목록(정보화본부 무선랜 현황, 관악·연건 약 5천 줄)을 보면
     * - 하이픈이 붙은 동은 모두 "숫자-한 자리"다(10-1, 15-1, 25-1, 43-1, 43-2, 59-1, 71-2, 105-2, 125-1, 140-2, 152-1 …).
     * - 호실은 101, 1251, B101, M201, L301, 301A, B1 처럼 두 글자 이상이고, 가지 호실은 "101-2", "210-A"처럼 뒤에 한 자리가 붙는다.
     * 그래서 두 번째 조각이 숫자 한 자리일 때만 동 번호의 일부로 본다.
     * "5-101-2" → 5동 101-2호, "43-1-101" → 43-1동 101호, "43-1" → 43-1동.
     */
    fun roomLabel(raw: String?): String {
        val room = TimetableLogic.cleanRoom(raw) ?: return "등록된 강의실 정보가 없어요"
        val parts = room.split('-').map { it.trim() }
        if (parts.size < 2 || !parts[0].matches(BUILDING)) return room
        val wing = parts[1].matches(WING)
        val building = if (wing) "${parts[0]}-${parts[1]}" else parts[0]
        val rest = parts.drop(if (wing) 2 else 1)
        if (rest.isEmpty()) return "${building}동"
        val roomNo = rest.joinToString("-")
        return if (roomNo.matches(ROOM)) "${building}동 ${roomNo}호" else room
    }

    private val BUILDING = Regex("\\d{1,3}")
    private val WING = Regex("\\d")
    private val ROOM = Regex("[A-Za-z]?\\d{1,4}[A-Za-z]?(-[0-9A-Za-z]{1,2})?")
}
