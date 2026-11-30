package kr.snu.etlassistant.etl

import android.content.Context

/** 폰 안 저장소(SharedPreferences `score_stats`). eTL 연결 해제([EtlDisconnect]) 때 통째로 지운다. */
class ScoreStatsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized fun state(): ScoreStats.State = ScoreStats.fromJson(prefs.getString(KEY, null))
    fun load(): List<ScoreStatEntry> = state().items
    fun rows(): List<ScoreRow> = ScoreStats.rows(load())

    @Synchronized private fun save(s: ScoreStats.State) { prefs.edit().putString(KEY, ScoreStats.toJson(s)).apply() }

    /** eTL 과제 목록에서 받은 통계를 합친다. 바뀐 것이 없으면 쓰지 않는다. */
    @Synchronized fun syncEtl(fresh: List<ScoreStatEntry>) {
        if (fresh.isEmpty()) return
        val before = state()
        val after = ScoreStats.mergeEtl(before, fresh)
        if (after.items.map { it.copy(fetchedAt = 0) } != before.items.map { it.copy(fetchedAt = 0) }) save(after)
    }

    /** 같은 id가 있으면 바꾼다. */
    @Synchronized fun upsert(e: ScoreStatEntry) {
        val s = state()
        save(s.copy(items = ScoreStats.trim(s.items.filter { it.id != e.id } + e)))
    }

    /** 공지에서 자동으로 읽은 항목: 같은 id가 이미 있거나(사용자가 고쳤을 수 있음) 지운 적이 있으면 넣지 않는다. */
    @Synchronized fun addNew(items: List<ScoreStatEntry>) {
        val s = state()
        val fresh = items.filter { e -> s.items.none { it.id == e.id } && e.id !in s.hidden }.distinctBy { it.id }
        if (fresh.isNotEmpty()) save(s.copy(items = ScoreStats.trim(s.items + fresh)))
    }

    /** 내 점수·만점을 고친다(eTL 항목은 고칠 수 없다). null이면 비운다. */
    @Synchronized fun setMyScore(id: String, my: Double?, points: Double?): Boolean {
        val s = state()
        val e = s.items.firstOrNull { it.id == id && it.source != ScoreSource.ETL } ?: return false
        save(s.copy(items = s.items.map { if (it.id == id) e.copy(myScore = my, pointsPossible = points) else it }))
        return true
    }

    /** 지운 항목을 돌려준다. eTL·공지 자동 항목은 다음 확인 때 다시 들어오지 않게 기억한다. */
    @Synchronized fun delete(ids: Collection<String>): List<ScoreStatEntry> {
        val s = state()
        val gone = s.items.filter { it.id in ids }
        if (gone.isEmpty()) return gone
        save(ScoreStats.State(s.items.filter { it.id !in ids }, s.hidden + gone.filter { it.source == ScoreSource.ETL || it.id.startsWith("ann:") || it.id.startsWith("board:") || it.id.startsWith("xlsx:") }.map { it.id }))
        return gone
    }

    /** 성적 통계 화면이 공지 120일분·게시판까지 마지막으로 훑은 시각(epoch ms). 화면을 열 때마다 게시판을 다시 훑지 않게 한다. */
    fun scannedAt(): Long? = prefs.getLong(SCANNED_AT, 0L).takeIf { it > 0 }
    fun markScanned(ms: Long) { prefs.edit().putLong(SCANNED_AT, ms).apply() }

    @Synchronized fun clear() { prefs.edit().clear().apply() }

    companion object {
        const val PREFS = "score_stats"
        private const val KEY = "state"
        private const val SCANNED_AT = "scanned_at"
    }
}
