package kr.amano.waitlist

import android.app.AlertDialog
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.google.android.material.button.MaterialButtonToggleGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 시간별 대기순번 기록 그래프 화면 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var chart: QueueChartView
    private lateinit var tvStats: TextView
    private lateinit var tvLegend: TextView
    private lateinit var toggle: MaterialButtonToggleGroup

    /** 범위 버튼 id → 시간(0 = 전체) */
    private val ranges = mapOf(
        R.id.r6h to 6L, R.id.r24h to 24L, R.id.r7d to 24L * 7, R.id.rAll to 0L
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        val tb = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(tb)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        tb.setNavigationOnClickListener { finish() }

        chart = findViewById(R.id.chart)
        tvStats = findViewById(R.id.tvStats)
        tvLegend = findViewById(R.id.tvLegend)
        toggle = findViewById(R.id.rangeGroup)
        toggle.check(R.id.r24h)
        toggle.addOnButtonCheckedListener { _, _, isChecked -> if (isChecked) render() }
    }

    override fun onResume() { super.onResume(); render() }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "기록 삭제"); return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == 1) {
            AlertDialog.Builder(this).setTitle("기록 삭제")
                .setMessage("저장된 순번 기록을 모두 지울까요? 되돌릴 수 없습니다.")
                .setPositiveButton("삭제") { _, _ -> History.clear(this); render() }
                .setNegativeButton("취소", null).show()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun render() {
        val hours = ranges[toggle.checkedButtonId] ?: 24L
        val now = System.currentTimeMillis()
        val since = if (hours == 0L) 0L else now - hours * 3600_000L
        val points = History.load(this, since).filter { it.status == "WAITING" && it.queue > 0 }

        // 대기 건별(uuid) 시리즈. 색은 처음 등장한 순서로 고정.
        val byUuid = points.groupBy { it.uuid }
        val order = points.map { it.uuid }.distinct()
        val series = order.mapIndexed { i, id ->
            val pts = byUuid[id]!!.sortedBy { it.ts }
            QueueChartView.Series(pts.last().label, QueueChartView.COLORS[i % QueueChartView.COLORS.size],
                thin(pts.map { it.ts to it.queue }))
        }
        val xRange = if (hours == 0L) null else (since to now)
        chart.setData(series, xRange)

        tvLegend.text = if (series.size >= 2) series.joinToString("   ") { "● ${it.name}" } else ""
        tvStats.text = if (series.isEmpty()) {
            val total = History.sizeBytes(this)
            if (total == 0L) "기록 없음 — 모니터링을 시작하면 조회할 때마다 순번이 기록됩니다."
            else "선택한 기간에 대기 중인 기록이 없습니다. 기간을 '전체'로 바꿔 보세요."
        } else series.joinToString("\n\n") { statsFor(it) }
    }

    /** 점이 너무 많으면 그리기용으로 균등 축소 (값이 바뀌는 점은 보존) */
    private fun thin(pts: List<Pair<Long, Int>>, maxPoints: Int = 1500): List<Pair<Long, Int>> {
        if (pts.size <= maxPoints) return pts
        val step = pts.size / maxPoints + 1
        val out = ArrayList<Pair<Long, Int>>()
        pts.forEachIndexed { i, p ->
            if (i % step == 0 || i == pts.lastIndex || (i > 0 && pts[i - 1].second != p.second)) out += p
        }
        return out
    }

    private fun statsFor(s: QueueChartView.Series): String {
        val first = s.points.first(); val last = s.points.last()
        val fmt = SimpleDateFormat("M/d HH:mm", Locale.KOREA)
        val delta = last.second - first.second
        val hours = (last.first - first.first) / 3600_000.0
        val sb = StringBuilder()
        sb.append("${s.name}\n")
        sb.append("현재 ${last.second}번 (${fmt.format(Date(last.first))})  ·  시작 ${first.second}번 (${fmt.format(Date(first.first))})\n")
        sb.append("변동 ${if (delta > 0) "+" else ""}${delta}번")
        if (hours >= 0.5) {
            val perHour = delta / hours
            sb.append("  ·  시간당 ${"%.1f".format(perHour)}번")
            if (perHour < 0 && last.second > 1) {
                val h = (last.second - 1) / -perHour
                sb.append("\n현재 추세대로면 1번까지 약 ${fmtHours(h)} (단순 추정)")
            }
        }
        return sb.toString()
    }

    private fun fmtHours(h: Double): String = when {
        h < 1 -> "${(h * 60).roundToInt()}분"
        h < 48 -> "${h.roundToInt()}시간"
        else -> "${(h / 24).roundToInt()}일"
    }
}
