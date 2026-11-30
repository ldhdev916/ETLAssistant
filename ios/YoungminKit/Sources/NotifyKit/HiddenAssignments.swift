import Foundation
import ETLKit

/*
 * 사용자가 고른 eTL 과제 숨기기(2026-11-30, Kotlin `etl/HiddenAssignments.kt`).
 * - 자동으로 거르지 않는다(submission_types·제목 판단 없음). 사용자가 고른 과제만 숨긴다(사용자 결정: "위양성이 최악").
 * - 기기 안에만 저장한다(과목 ID + 과제 ID). eTL에는 아무것도 보내지 않는다. 저장은 [CourseFilterStore]의 `hidden_assignments` 키.
 * - 빠지는 곳: 내 일정·마감 알림·누락 표시·브리핑·일정 위젯·캘린더 넣기·.ics·새 과제/마감 변경 알림.
 *   성적 알림·제출 직후 점검은 그대로 둔다.
 * - 비서 도구는 기본 목록에서 빼고 `hidden_count`를 붙이며, `include_hidden=true`면 `hidden: true`로 함께 준다([applyToResult]).
 */

/// 숨긴 과제 하나. 이름·과목·마감은 "숨긴 과제" 목록을 그릴 때만 쓰는 기록이다.
public struct HiddenAssignment: Hashable, Sendable {
    public var courseId: Int64
    public var assignmentId: Int64
    public var name: String
    public var courseName: String
    /// 마감(epoch ms), 없으면 nil.
    public var due: Int64?
    public var hiddenAt: Int64

    public init(_ courseId: Int64, _ assignmentId: Int64, _ name: String, _ courseName: String, _ due: Int64?, _ hiddenAt: Int64) {
        self.courseId = courseId
        self.assignmentId = assignmentId
        self.name = name
        self.courseName = courseName
        self.due = due
        self.hiddenAt = hiddenAt
    }

    public init(_ a: AssignmentItem, hiddenAt: Int64) {
        self.init(a.courseId, a.assignmentId, a.name, a.courseName, a.due?.epochMilli, hiddenAt)
    }

    public var key: String { HiddenAssignments.key(courseId, assignmentId) }
}

public struct HiddenAssignments: Hashable, Sendable {
    public var items: [String: HiddenAssignment]

    public init(_ items: [String: HiddenAssignment] = [:]) { self.items = items }

    public var count: Int { items.count }
    public var isEmpty: Bool { items.isEmpty }

    public static func key(_ courseId: Int64, _ assignmentId: Int64) -> String { "\(courseId):\(assignmentId)" }

    public func has(_ courseId: Int64, _ assignmentId: Int64) -> Bool { courseId > 0 && items[Self.key(courseId, assignmentId)] != nil }

    /// 숨기기. eTL 과제(과목 ID > 0)만 받는다. 이미 숨겼으면 기록만 새로 맞춘다(숨긴 시각은 그대로).
    public func with(_ item: HiddenAssignment) -> HiddenAssignments {
        if item.courseId <= 0 || item.assignmentId <= 0 { return self }
        var c = self
        var next = item
        if let old = items[item.key] { next.hiddenAt = old.hiddenAt }
        c.items[item.key] = next
        return c
    }

    public func without(_ courseId: Int64, _ assignmentId: Int64) -> HiddenAssignments {
        var c = self
        c.items[Self.key(courseId, assignmentId)] = nil
        return c
    }

    /// 지금 받아 둔 과제로 이름·과목·마감 기록을 맞춘다. 목록에 없는 과제(eTL에서 사라짐)의 숨김 기록은 남겨 둔다.
    public func refresh(_ current: [AssignmentItem]) -> HiddenAssignments {
        if items.isEmpty { return self }
        var c = self
        for a in current {
            guard var old = c.items[Self.key(a.courseId, a.assignmentId)] else { continue }
            old.name = a.name
            old.courseName = a.courseName
            old.due = a.due?.epochMilli
            c.items[old.key] = old
        }
        return c
    }

    /// "숨긴 과제" 목록에 보일 것: [currentKeys](지금 받아 둔 과제)에 있는 것만, 마감순(없으면 끝).
    public func listed(_ currentKeys: Set<String>) -> [HiddenAssignment] {
        items.values.filter { currentKeys.contains($0.key) }.sorted { x, y in
            let dx = x.due ?? Int64.max, dy = y.due ?? Int64.max
            if dx != dy { return dx < dy }
            if x.courseName != y.courseName { return x.courseName < y.courseName }
            return x.name < y.name
        }
    }

    public func toJson() -> String {
        let arr = JSONArray()
        for h in items.values.sorted(by: { ($0.hiddenAt, $0.key) < ($1.hiddenAt, $1.key) }) {
            arr.put(JSONObject().put("course_id", h.courseId).put("assignment_id", h.assignmentId).put("name", h.name)
                .put("course", h.courseName).put("due", h.due.map { $0 as Any } ?? JSONObject.NULL).put("hidden_at", h.hiddenAt))
        }
        return JSONObject().put("version", 1).put("items", arr).toString()
    }

    public static func fromJson(_ s: String?) -> HiddenAssignments {
        guard let s, let o = try? JSONObject(s), let arr = o.optJSONArray("items") else { return HiddenAssignments() }
        var out: [String: HiddenAssignment] = [:]
        for i in 0..<arr.length() {
            guard let x = arr.optJSONObject(i) else { continue }
            let cid = x.optLong("course_id"), aid = x.optLong("assignment_id")
            if cid <= 0 || aid <= 0 { continue }
            let h = HiddenAssignment(cid, aid, x.optString("name"), x.optString("course"), x.isNull("due") ? nil : x.optLong("due"), x.optLong("hidden_at"))
            out[h.key] = h
        }
        return HiddenAssignments(out)
    }

    /// 비서 도구 결과에 숨김을 적용한다([arrays]의 각 배열에서 `course_id`+`assignment_id` 행). Kotlin `applyToResult`와 같다.
    @discardableResult
    public func applyToResult(_ out: JSONObject, _ arrays: [String], includeHidden: Bool) -> JSONObject {
        if items.isEmpty { return out }
        var hiddenRows = 0, removed = 0
        for name in arrays {
            guard let arr = out.optJSONArray(name) else { continue }
            let kept = JSONArray()
            for i in 0..<arr.length() {
                let row = arr.optJSONObject(i)
                let hit = row.map { has($0.optLong("course_id"), $0.optLong("assignment_id")) } ?? false
                if hit { hiddenRows += 1 }
                if !hit { kept.put(arr.opt(i)) }
                else if includeHidden, let row { kept.put(row.put("hidden", true)) }
                else { removed += 1 }
            }
            out.put(name, kept)
        }
        out.put("hidden_count", hiddenRows)
        if removed > 0 {
            if out.has("count") { out.put("count", max(out.optInt("count") - removed, 0)) }
            if out.has("submitted_count") {
                var n = 0
                for name in arrays {
                    guard let a = out.optJSONArray(name) else { continue }
                    for i in 0..<a.length() where a.optJSONObject(i)?.optBoolean("submitted") == true { n += 1 }
                }
                out.put("submitted_count", n)
            }
        }
        if hiddenRows > 0 && !includeHidden {
            out.put("hidden_note", "사용자가 숨긴 과제 \(hiddenRows)개는 뺐어요. 보려면 include_hidden=true.")
        }
        return out
    }
}
