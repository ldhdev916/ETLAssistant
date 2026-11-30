package kr.snu.etlassistant.etl

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 비서 도구 결과에 사용자가 숨긴 과제 적용(2026-11-30, 안드로이드·Windows 공용). */
class HiddenAssignmentsTest {
    private val hidden = HiddenAssignments().with(HiddenAssignment(1, 10, "점수 공개", "과목1", null, 1))
    private fun row(cid: Long, aid: Long, submitted: Boolean = false) =
        JSONObject().put("course_id", cid).put("assignment_id", aid).put("submitted", submitted)
    private fun result() = JSONObject().put("count", 3).put("submitted_count", 2)
        .put("assignments", JSONArray().put(row(1, 10, true)).put(row(1, 11, true)).put(row(2, 10)))

    @Test fun removesHiddenRowsByDefault() {
        val out = hidden.applyToResult(result(), listOf("assignments"), includeHidden = false)
        val rows = out.getJSONArray("assignments")
        assertEquals(2, rows.length())
        assertEquals(listOf(11L, 10L), (0 until rows.length()).map { rows.getJSONObject(it).getLong("assignment_id") })
        assertEquals(1, out.getInt("hidden_count"))
        assertEquals(2, out.getInt("count"))
        assertEquals(1, out.getInt("submitted_count"))
        assertTrue(out.getString("hidden_note").contains("include_hidden"))
    }

    @Test fun includeHiddenMarksRows() {
        val out = hidden.applyToResult(result(), listOf("assignments"), includeHidden = true)
        val rows = out.getJSONArray("assignments")
        assertEquals(3, rows.length())
        assertTrue(rows.getJSONObject(0).getBoolean("hidden"))
        assertFalse(rows.getJSONObject(1).has("hidden"))
        assertEquals(3, out.getInt("count"))
        assertEquals(1, out.getInt("hidden_count"))
        assertFalse(out.has("hidden_note"))
    }

    @Test fun digestArraysAndNoHiddenLeaveResultAlone() {
        val digest = JSONObject().put("upcoming", JSONArray().put(row(1, 10))).put("missing", JSONArray().put(row(1, 10)).put(row(3, 1)))
        val out = hidden.applyToResult(digest, listOf("upcoming", "missing"), includeHidden = false)
        assertEquals(0, out.getJSONArray("upcoming").length())
        assertEquals(1, out.getJSONArray("missing").length())
        assertEquals(2, out.getInt("hidden_count"))
        val untouched = HiddenAssignments().applyToResult(result(), listOf("assignments"), includeHidden = false)
        assertFalse(untouched.has("hidden_count"))
        assertEquals(3, untouched.getJSONArray("assignments").length())
    }
}
