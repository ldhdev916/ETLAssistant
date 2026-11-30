package kr.snu.etlassistant.etl

import org.json.JSONArray
import org.json.JSONObject

/*
 * 사용자가 고른 eTL 과제 숨기기(2026-11-30, 사용자 요청: 점수 알림용 과제·나와 관계없는 과제가 내 일정·알림에 계속 뜬다).
 * - 자동으로 거르지 않는다. submission_types·제목 같은 판단은 하지 않고 사용자가 고른 과제만 숨긴다(사용자 결정: "위양성이 최악").
 * - 기기 안에만 저장하고(과목 ID + 과제 ID), eTL에는 아무것도 보내지 않는다.
 * - 빠지는 곳: 내 일정·마감 알림·제시간 알람·누락 표시·브리핑·일정 위젯·캘린더 넣기·.ics·새 과제/마감 변경 알림.
 *   성적 알림·성적 통계·제출 직후 점검은 그대로 둔다(점수 확인용 과제를 숨겨도 성적은 봐야 한다).
 * - 비서 도구는 기본 목록에서 빼고 `hidden_count`를 붙이며, `include_hidden=true`면 `hidden: true`로 함께 준다([applyToResult]).
 * 안드로이드·Windows 백엔드가 함께 쓴다(android.* 없음).
 */

/** 숨긴 과제 하나. 이름·과목·마감은 "숨긴 과제" 목록을 그릴 때만 쓰는 기록이다(과제가 바뀌면 [HiddenAssignments.refresh]로 맞춘다). */
data class HiddenAssignment(
    val courseId: Long,
    val assignmentId: Long,
    val name: String,
    val courseName: String,
    /** 마감(epoch ms), 없으면 null. */
    val due: Long?,
    val hiddenAt: Long,
) {
    val key: String get() = HiddenAssignments.key(courseId, assignmentId)
}

data class HiddenAssignments(val items: Map<String, HiddenAssignment> = emptyMap()) {
    val size: Int get() = items.size
    fun isEmpty(): Boolean = items.isEmpty()

    fun has(courseId: Long, assignmentId: Long): Boolean = courseId > 0 && key(courseId, assignmentId) in items

    /** 숨기기. eTL 과제(과목 ID > 0)만 받는다. 이미 숨겼으면 기록만 새로 맞춘다(숨긴 시각은 그대로). */
    fun with(item: HiddenAssignment): HiddenAssignments {
        if (item.courseId <= 0 || item.assignmentId <= 0) return this
        val old = items[item.key]
        return HiddenAssignments(items + (item.key to (old?.let { item.copy(hiddenAt = it.hiddenAt) } ?: item)))
    }

    fun without(courseId: Long, assignmentId: Long): HiddenAssignments = HiddenAssignments(items - key(courseId, assignmentId))

    /**
     * 지금 받아 둔 과제로 이름·과목·마감 기록을 맞춘다([current]: 과목 ID, 과제 ID, 이름, 과목명, 마감). 바뀐 게 없으면 같은 값.
     * 목록에 없는 과제(eTL에서 사라짐)의 숨김 기록은 남겨 둔다.
     */
    fun refresh(current: List<HiddenAssignment>): HiddenAssignments {
        if (items.isEmpty()) return this
        var changed = false
        val out = items.toMutableMap()
        for (c in current) {
            val old = out[c.key] ?: continue
            val next = old.copy(name = c.name, courseName = c.courseName, due = c.due)
            if (next != old) { out[c.key] = next; changed = true }
        }
        return if (changed) HiddenAssignments(out) else this
    }

    /** "숨긴 과제" 목록에 보일 것: [currentKeys](지금 받아 둔 과제)에 있는 것만, 마감순(없으면 끝). */
    fun listed(currentKeys: Set<String>): List<HiddenAssignment> =
        items.values.filter { it.key in currentKeys }.sortedWith(compareBy({ it.due ?: Long.MAX_VALUE }, { it.courseName }, { it.name }))

    fun toJson(): String = JSONObject().put("version", 1).put("items", JSONArray().also { arr ->
        items.values.sortedBy { it.hiddenAt }.forEach { h ->
            arr.put(JSONObject().put("course_id", h.courseId).put("assignment_id", h.assignmentId).put("name", h.name)
                .put("course", h.courseName).put("due", h.due ?: JSONObject.NULL).put("hidden_at", h.hiddenAt))
        }
    }).toString()

    /**
     * 비서 도구 결과에 숨김을 적용한다. [arrays]의 각 배열에서 `course_id`+`assignment_id` 행을 찾아
     * [includeHidden]이면 `hidden: true`를 붙이고, 아니면 뺀다. 결과에 `hidden_count`(이 결과에서 숨김에 걸린 행 수)를 넣는다.
     * 뺀 만큼 `count`를 줄이고 `submitted_count`가 있으면 남은 행으로 다시 센다. 숨긴 과제가 없으면 그대로 둔다.
     */
    fun applyToResult(out: JSONObject, arrays: List<String>, includeHidden: Boolean): JSONObject {
        if (items.isEmpty()) return out
        var hiddenRows = 0
        var removed = 0
        for (name in arrays) {
            val arr = out.optJSONArray(name) ?: continue
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i)
                val hit = row != null && has(row.optLong("course_id"), row.optLong("assignment_id"))
                if (hit) hiddenRows++
                when {
                    !hit -> kept.put(arr.opt(i))
                    includeHidden -> kept.put(row!!.put("hidden", true))
                    else -> removed++
                }
            }
            out.put(name, kept)
        }
        out.put("hidden_count", hiddenRows)
        if (removed > 0) {
            if (out.has("count")) out.put("count", (out.optInt("count") - removed).coerceAtLeast(0))
            if (out.has("submitted_count")) {
                val rows = arrays.mapNotNull { out.optJSONArray(it) }.flatMap { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
                out.put("submitted_count", rows.count { it.optBoolean("submitted") })
            }
        }
        if (hiddenRows > 0 && !includeHidden) {
            out.put("hidden_note", "사용자가 숨긴 과제 ${hiddenRows}개는 뺐어요. 보려면 include_hidden=true.")
        }
        return out
    }

    companion object {
        fun key(courseId: Long, assignmentId: Long) = "$courseId:$assignmentId"

        fun fromJson(s: String?): HiddenAssignments = try {
            val arr = JSONObject(s ?: throw IllegalArgumentException()).optJSONArray("items") ?: JSONArray()
            val out = mutableMapOf<String, HiddenAssignment>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cid = o.optLong("course_id").takeIf { it > 0 } ?: continue
                val aid = o.optLong("assignment_id").takeIf { it > 0 } ?: continue
                val h = HiddenAssignment(cid, aid, o.optString("name"), o.optString("course"),
                    if (o.isNull("due")) null else o.optLong("due"), o.optLong("hidden_at"))
                out[h.key] = h
            }
            HiddenAssignments(out)
        } catch (_: Exception) {
            HiddenAssignments()
        }
    }
}
