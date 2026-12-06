package kr.amano.waitlist

import android.content.Context
import org.json.JSONObject
import java.io.File

/** 한 번의 조회에서 기록된 대기 1건 */
data class HistoryPoint(
    val ts: Long,            // 조회 시각 (epoch ms)
    val uuid: String,        // 대기 건 식별자
    val queue: Int,          // 대기순번 (0 = 산출 전)
    val status: String,
    val departingAt: String,
    val type: String,
) {
    val label: String
        get() = "출국 ${WaitlistApi.formatDate(departingAt, "MM-dd")} " + (if (type == "PREMIUM") "프리미엄" else "일반")
}

/**
 * 조회 결과를 시간순으로 파일(JSON Lines)에 누적 저장한다.
 * 30일보다 오래된 기록은 지우고, 최대 60,000줄로 제한한다.
 */
object History {
    private const val FILE = "history.jsonl"
    private const val MAX_LINES = 60_000
    private const val KEEP_MS = 30L * 24 * 3600_000L
    private val lock = Any()

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    fun append(ctx: Context, rows: List<WaitlistRow>, ts: Long = System.currentTimeMillis()) {
        if (rows.isEmpty()) return
        synchronized(lock) {
            val f = file(ctx)
            f.appendText(buildString {
                rows.forEach { r ->
                    append(JSONObject().apply {
                        put("ts", ts); put("uuid", r.uuid); put("q", r.queueNumber)
                        put("st", r.status); put("dep", r.departingAt); put("type", r.type)
                    }.toString()); append('\n')
                }
            })
            // 가끔 정리
            if (ts % 50 == 0L || f.length() > 6_000_000L) prune(ctx)
        }
    }

    fun load(ctx: Context, sinceMs: Long = 0L): List<HistoryPoint> = synchronized(lock) {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        val out = ArrayList<HistoryPoint>()
        f.forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            try {
                val o = JSONObject(line)
                val ts = o.getLong("ts")
                if (ts >= sinceMs) out += HistoryPoint(
                    ts, o.optString("uuid"), o.optInt("q", 0), o.optString("st"),
                    o.optString("dep"), o.optString("type")
                )
            } catch (_: Exception) {}
        }
        out
    }

    fun clear(ctx: Context) = synchronized(lock) { file(ctx).delete() }

    fun sizeBytes(ctx: Context): Long = file(ctx).let { if (it.exists()) it.length() else 0L }

    private fun prune(ctx: Context) {
        val f = file(ctx)
        if (!f.exists()) return
        val cutoff = System.currentTimeMillis() - KEEP_MS
        var lines = f.readLines().filter { it.isNotBlank() }
        lines = lines.filter { l ->
            val i = l.indexOf("\"ts\":")
            if (i < 0) false else {
                val s = l.substring(i + 5).takeWhile { it.isDigit() }
                (s.toLongOrNull() ?: 0L) >= cutoff
            }
        }
        if (lines.size > MAX_LINES) lines = lines.takeLast(MAX_LINES)
        f.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}
