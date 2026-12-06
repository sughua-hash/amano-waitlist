package kr.amano.waitlist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * 시간(x) 대비 대기순번(y) 꺽은선 그래프. 의존성 없이 Canvas 로 그린다.
 * - 여러 대기 건(출국일/유형)은 각각 다른 색 선, 끝에 이름 라벨
 * - 터치하면 세로 기준선 + 해당 시각의 값 툴팁
 * - 순번은 작을수록 좋으므로 y 축은 위가 큰 번호, 아래가 1번
 */
class QueueChartView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Series(val name: String, val color: Int, val points: List<Pair<Long, Int>>)

    companion object {
        /** 고정 순서 범주 색 (검증 완료 팔레트) */
        val COLORS = intArrayOf(
            Color.parseColor("#1E5BB8"), Color.parseColor("#D9731A"),
            Color.parseColor("#2E8B57"), Color.parseColor("#7B4FBF"),
        )
    }

    private var series: List<Series> = emptyList()
    private var xMin = 0L
    private var xMax = 1L
    private var yMin = 0
    private var yMax = 10
    private var touchX = -1f

    private val dp = resources.displayMetrics.density
    private val padL = 44 * dp
    private val padR = 16 * dp
    private val padT = 16 * dp
    private val padB = 30 * dp

    private val gridPaint = Paint().apply { color = Color.parseColor("#E3E6EA"); strokeWidth = 1 * dp }
    private val axisPaint = Paint().apply { color = Color.parseColor("#9AA0A6"); strokeWidth = 1 * dp }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5F6368"); textSize = 11 * dp
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#202124"); textSize = 12 * dp
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * dp
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = Color.WHITE
    }
    private val crossPaint = Paint().apply {
        color = Color.parseColor("#80868B"); strokeWidth = 1 * dp
        pathEffect = DashPathEffect(floatArrayOf(4 * dp, 4 * dp), 0f)
    }
    private val tipBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F2202124") }
    private val tipText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 12 * dp }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#80868B"); textSize = 14 * dp; textAlign = Paint.Align.CENTER
    }

    /** 데이터 설정. xRange: 표시할 x 구간(없으면 데이터 범위) */
    fun setData(list: List<Series>, xRange: Pair<Long, Long>? = null) {
        series = list.filter { it.points.isNotEmpty() }
        val all = series.flatMap { it.points }
        if (all.isNotEmpty()) {
            xMin = xRange?.first ?: all.minOf { it.first }
            xMax = xRange?.second ?: all.maxOf { it.first }
            if (xMax - xMin < 60_000L) xMax = xMin + 60_000L
            val qs = all.map { it.second }
            yMax = max(qs.max() + 1, 2)
            yMin = max(0, qs.min() - 1)
            if (yMax - yMin < 4) { yMax = yMin + 4 }
        }
        touchX = -1f
        invalidate()
    }

    private fun xToPx(t: Long): Float = padL + (t - xMin).toFloat() / (xMax - xMin).toFloat() * (width - padL - padR)
    private fun yToPx(q: Int): Float = padT + (yMax - q).toFloat() / (yMax - yMin).toFloat() * (height - padT - padB)
    private fun pxToX(px: Float): Long = xMin + ((px - padL) / (width - padL - padR) * (xMax - xMin)).toLong()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (series.isEmpty()) {
            canvas.drawText("아직 기록이 없습니다. 모니터링을 시작하면 조회할 때마다 기록됩니다.", width / 2f, height / 2f, emptyPaint)
            return
        }
        val plotL = padL; val plotR = width - padR; val plotT = padT; val plotB = height - padB

        // ---- y 그리드/라벨 (정수 순번, 5~6칸) ----
        val span = yMax - yMin
        val step = ceil(span / 5f).toInt().coerceAtLeast(1)
        textPaint.textAlign = Paint.Align.RIGHT
        var q = yMin - (yMin % step)
        while (q <= yMax) {
            if (q >= yMin) {
                val y = yToPx(q)
                canvas.drawLine(plotL, y, plotR, y, gridPaint)
                canvas.drawText(if (q == 0) "0" else "${q}번", plotL - 6 * dp, y + 4 * dp, textPaint)
            }
            q += step
        }
        canvas.drawLine(plotL, plotB, plotR, plotB, axisPaint)

        // ---- x 라벨 ----
        val spanMs = xMax - xMin
        val hourly = spanMs <= 36L * 3600_000L
        val fmt = SimpleDateFormat(if (hourly) "HH:mm" else "M/d", Locale.KOREA)
        val ticks = 5
        textPaint.textAlign = Paint.Align.CENTER
        for (i in 0..ticks) {
            val t = xMin + spanMs * i / ticks
            val x = xToPx(t)
            canvas.drawText(fmt.format(Date(t)), x, plotB + 16 * dp, textPaint)
        }

        // ---- 선 ----
        val path = Path()
        series.forEachIndexed { idx, s ->
            val color = s.color
            linePaint.color = color
            path.reset()
            var first = true
            for ((t, v) in s.points) {
                val x = xToPx(t); val y = yToPx(v)
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)
            // 마지막 점 + 이름 라벨 (직접 라벨: 색 외의 2차 식별)
            val (lt, lv) = s.points.last()
            val lx = xToPx(lt); val ly = yToPx(lv)
            dotPaint.color = color
            canvas.drawCircle(lx, ly, 4.5f * dp, dotPaint)
            canvas.drawCircle(lx, ly, 4.5f * dp, ringPaint)
            labelPaint.color = color
            labelPaint.textAlign = if (lx > plotR - 90 * dp) Paint.Align.RIGHT else Paint.Align.LEFT
            val tx = if (labelPaint.textAlign == Paint.Align.RIGHT) lx - 8 * dp else lx + 8 * dp
            canvas.drawText("${s.name} ${lv}번", tx, ly - 8 * dp - (idx % 2) * 14 * dp, labelPaint)
        }

        // ---- 터치 툴팁 ----
        if (touchX >= plotL && touchX <= plotR) {
            canvas.drawLine(touchX, plotT, touchX, plotB, crossPaint)
            val t = pxToX(touchX)
            val lines = ArrayList<Pair<Int, String>>()
            lines += -1 to SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(t))
            series.forEach { s ->
                val p = s.points.minByOrNull { abs(it.first - t) } ?: return@forEach
                if (abs(p.first - t) <= spanMs / 20) {
                    dotPaint.color = s.color
                    canvas.drawCircle(xToPx(p.first), yToPx(p.second), 5 * dp, dotPaint)
                    canvas.drawCircle(xToPx(p.first), yToPx(p.second), 5 * dp, ringPaint)
                    lines += s.color to "${s.name}: ${if (p.second > 0) "${p.second}번" else "산출 중"}"
                }
            }
            val w = lines.maxOf { tipText.measureText(it.second) } + 28 * dp
            val h = lines.size * 17 * dp + 10 * dp
            var bx = touchX + 10 * dp
            if (bx + w > plotR) bx = touchX - 10 * dp - w
            val rect = RectF(bx, plotT, bx + w, plotT + h)
            canvas.drawRoundRect(rect, 6 * dp, 6 * dp, tipBg)
            lines.forEachIndexed { i, (c, txt) ->
                val ty = plotT + 17 * dp * (i + 1) - 1 * dp
                if (c != -1) { dotPaint.color = c; canvas.drawCircle(bx + 10 * dp, ty - 4 * dp, 4 * dp, dotPaint) }
                canvas.drawText(txt, bx + (if (c != -1) 20 else 8) * dp, ty, tipText)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                touchX = event.x; invalidate(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                // 손을 떼도 마지막 위치의 툴팁은 유지, 두 번 탭하면 제거
                performClick(); return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    fun clearSelection() { touchX = -1f; invalidate() }
}
