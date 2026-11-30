package kr.snu.youngmini.desktop

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.time.Instant

/** 사용자가 고른 eTL 과제 숨기기(2026-11-30): 목록·마감·새 과제/변경 알림에서 빠지고 성적은 그대로, 다시 켜도 지난 알림이 몰려오지 않는다. */
class HiddenAssignmentsAgendaTest {
    @Test fun hiddenAssignmentLeavesListsAndDeadlineAlertsButKeepsGrades() {
        val root=Files.createTempDirectory("youngmini-hidden").toFile();var now=1800000000000L
        try {
            val agenda=Agenda(root){now};val course=Course(10,"전기에너지변환","2026-2",true)
            fun a(id:Long,due:Long,score:Any=JSONObject.NULL)=JSONObject().put("id",id).put("name","과제$id").put("due_at",Instant.ofEpochMilli(due).toString())
                .put("submission",JSONObject().put("score",score).put("workflow_state",if(score==JSONObject.NULL)"unsubmitted" else "graded"))
            fun notices()=agenda.snapshot().getJSONArray("notices").let {n->(0 until n.length()).map {n.getJSONObject(it).getString("title")}}
            val far=now+30L*86400000
            agenda.ingest(course,listOf(a(20,far),a(21,far)),emptyList())
            agenda.hideAssignment("10:20")
            val snap=agenda.snapshot()
            assertEquals(listOf("10:21"),(0 until snap.getJSONArray("academic").length()).map {snap.getJSONArray("academic").getJSONObject(it).getString("id")})
            assertEquals("10:20",snap.getJSONArray("hiddenAssignments").getJSONObject(0).getString("id"))
            assertEquals("과제20",snap.getJSONArray("hiddenAssignments").getJSONObject(0).getString("title"))
            // 숨긴 과제의 마감 변경은 알리지 않고, 다른 과제의 변경은 알린다.
            now+=1000;agenda.ingest(course,listOf(a(20,far+3600000),a(21,far+3600000)),emptyList())
            assertEquals(listOf("과제 변경 · 전기에너지변환"),notices())
            // 성적은 숨겨도 알린다.
            now+=1000;agenda.ingest(course,listOf(a(20,far+3600000,9),a(21,far+3600000)),emptyList())
            assertTrue(notices().contains("성적 · 전기에너지변환"))
            // 마감 알림 시점이 지나도 숨긴 과제는 알리지 않지만 키는 기록해, 다시 보이게 해도 지난 알림이 몰려오지 않는다.
            val before=notices().size
            now=far+3600000-60000;agenda.ingest(course,listOf(a(20,far+3600000,9),a(21,far+3600000)),emptyList())
            val deadlineTitles=notices().drop(before)
            assertEquals(1,deadlineTitles.size)
            agenda.unhideAssignment("10:20");agenda.tick()
            assertEquals(before+1,notices().size)
            assertEquals(0,agenda.snapshot().getJSONArray("hiddenAssignments").length())
            // 재시작해도 숨김은 남는다.
            agenda.hideAssignment("10:21");assertTrue(Agenda(root){now}.hidden().has(10,21))
        } finally{root.deleteRecursively()}
    }
}
