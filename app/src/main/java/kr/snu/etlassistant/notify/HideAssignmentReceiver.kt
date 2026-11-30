package kr.snu.etlassistant.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import kr.snu.etlassistant.etl.HiddenAssignment

/**
 * 마감·새 과제 알림의 "숨기기" 버튼(2026-11-30). 그 과제를 기기 안에서만 숨기고([HiddenAssignmentStore]) 알림을 지운다.
 * exported=false라 앱이 만든 PendingIntent로만 불린다. eTL에는 아무것도 보내지 않는다.
 */
class HideAssignmentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cid = intent.getLongExtra(EXTRA_COURSE, 0L)
        val aid = intent.getLongExtra(EXTRA_ASSIGNMENT, 0L)
        if (cid <= 0 || aid <= 0) return
        val due = intent.getLongExtra(EXTRA_DUE, -1L).takeIf { it >= 0 }
        val item = HiddenAssignment(cid, aid, intent.getStringExtra(EXTRA_NAME).orEmpty(), intent.getStringExtra(EXTRA_COURSE_NAME).orEmpty(),
            due, System.currentTimeMillis())
        HiddenAssignmentStore(context).hide(item)
        val id = intent.getIntExtra(EXTRA_NOTIFICATION, 0)
        if (id != 0) runCatching { NotificationManagerCompat.from(context).cancel(id) }
        runCatching { Toast.makeText(context, "과제를 숨겼어요. 내 일정 맨 아래에서 다시 보이게 할 수 있어요.", Toast.LENGTH_LONG).show() }
    }

    companion object {
        private const val EXTRA_COURSE = "course_id"
        private const val EXTRA_ASSIGNMENT = "assignment_id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_COURSE_NAME = "course_name"
        private const val EXTRA_DUE = "due"
        private const val EXTRA_NOTIFICATION = "notification_id"

        fun intent(context: Context, h: HiddenAssignment, notificationId: Int): Intent =
            Intent(context, HideAssignmentReceiver::class.java)
                .setAction("kr.snu.etlassistant.HIDE_ASSIGNMENT")
                .putExtra(EXTRA_COURSE, h.courseId)
                .putExtra(EXTRA_ASSIGNMENT, h.assignmentId)
                .putExtra(EXTRA_NAME, h.name)
                .putExtra(EXTRA_COURSE_NAME, h.courseName)
                .putExtra(EXTRA_DUE, h.due ?: -1L)
                .putExtra(EXTRA_NOTIFICATION, notificationId)
    }
}
