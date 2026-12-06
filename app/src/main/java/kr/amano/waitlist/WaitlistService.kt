package kr.amano.waitlist

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 포그라운드 서비스.
 *  - 시작 시 즉시 1회 조회하고, 설정한 주기마다 AlarmManager 로 자신을 다시 깨워 조회한다.
 *  - 상시 알림(ID_STATUS)에 현재 순번을 표시하고, 순번이 바뀌면 소리/진동 알림(ID_ALERT)을 띄운다.
 */
class WaitlistService : Service() {

    companion object {
        private const val TAG = "WaitlistService"
        const val ACTION_START = "kr.amano.waitlist.START"
        const val ACTION_POLL = "kr.amano.waitlist.POLL"
        const val ACTION_STOP = "kr.amano.waitlist.STOP"
        const val ACTION_RESCHEDULE = "kr.amano.waitlist.RESCHEDULE"
        const val BROADCAST_UPDATE = "kr.amano.waitlist.UPDATE"

        fun start(ctx: Context) {
            val i = Intent(ctx, WaitlistService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, WaitlistService::class.java).setAction(ACTION_STOP))
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var prefs: Prefs
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        Notifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        if (action == ACTION_STOP) {
            prefs.monitoring = false
            cancelAlarm()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_RESCHEDULE) {
            // 주기만 바뀐 경우: 포그라운드 유지하고 다음 알람만 새 주기로 다시 예약
            goForeground(prefs.lastSummary.ifBlank { "모니터링 중" }, "조회 주기가 ${prefs.intervalMinutes}분으로 변경되었습니다.")
            prefs.monitoring = true
            scheduleNext()
            return START_STICKY
        }

        // 항상 먼저 포그라운드로 전환 (5초 이내 필수)
        goForeground(prefs.lastSummary.ifBlank { "조회 중…" }, "잠시만 기다려주세요.")
        prefs.monitoring = true

        executor.execute { pollOnce() }
        return START_STICKY
    }

    private fun goForeground(title: String, text: String, big: String? = null) {
        val n = Notifications.status(this, title, text, big)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(Notifications.ID_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(Notifications.ID_STATUS, n)
        }
    }

    private fun pollOnce() {
        val car = Prefs.normalizeCar(prefs.carNumber)
        val phone = Prefs.normalizePhone(prefs.phone)
        if (car.isBlank() || phone.isBlank()) {
            goForeground("입력 정보 없음", "앱을 열어 차량번호와 휴대폰번호를 입력하세요.")
            return
        }

        val pm = getSystemService(PowerManager::class.java)
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AmanoWaitlist:poll")
        wl.acquire(60_000L)
        try {
            val result = WaitlistApi.fetch(car, phone)
            handleResult(result)
        } catch (e: Exception) {
            Log.w(TAG, "poll failed", e)
            val now = timeFmt.format(Date())
            val prev = prefs.lastSummary
            val title = if (prev.isNotBlank()) prev else "조회 실패"
            goForeground(
                title,
                "$now 조회 실패: ${e.message?.take(80) ?: "네트워크 오류"}",
                "$now 조회 실패: ${e.message ?: "네트워크 오류"}\n다음 주기에 다시 시도합니다."
            )
            broadcast("조회 실패: ${e.message}")
        } finally {
            if (wl.isHeld) wl.release()
            maybeCheckUpdate()
            scheduleNext()
        }
    }

    private fun handleResult(result: WaitlistResult) {
        val now = timeFmt.format(Date())
        val waiting = result.rows.filter { it.status == "WAITING" }
        val snapshot = result.rows.joinToString(";") { "${it.uuid}=${it.queueNumber}:${it.status}" }
        val prevSnapshot = prefs.lastSnapshot

        val title: String
        val text: String
        val big: String

        if (result.rows.isEmpty()) {
            title = "대기 내역 없음"
            text = "$now 기준 · 일치하는 대기 내역이 없습니다"
            big = "$now 기준\n일치하는 대기 내역이 없습니다.\n" +
                "예약으로 확정됐다면 '예약확인' 메뉴에서 볼 수 있고, 입력값이 틀렸을 수도 있습니다."
        } else {
            title = if (waiting.isEmpty()) {
                "대기 중인 건 없음 (${result.rows.first().statusLabel})"
            } else {
                "내 대기순번: " + waiting.joinToString(" / ") {
                    if (it.queueNumber > 0) "${it.queueNumber}번" else "산출 중"
                }
            }
            text = "$now 조회 · " + result.rows.first().let {
                "출국 ${WaitlistApi.formatDate(it.departingAt, "MM-dd")} ${it.typeLabel}"
            }
            big = buildString {
                append("$now 조회\n")
                result.rows.forEach {
                    append("• 출국 ${WaitlistApi.formatDate(it.departingAt)} · ${it.typeLabel} · ${it.statusLabel}")
                    if (it.status == "WAITING") {
                        append(if (it.queueNumber > 0) " · ${it.queueNumber}번" else " · 순번 산출 중")
                    }
                    append('\n')
                }
            }.trimEnd()
        }

        goForeground(title, text, big)

        // 변동 감지 → 소리/진동 알림
        if (prevSnapshot.isNotBlank() && prevSnapshot != snapshot) {
            val alertText = when {
                result.rows.isEmpty() ->
                    "대기 내역이 사라졌습니다. 예약이 확정됐는지 '예약확인'에서 확인해보세요."
                waiting.isEmpty() ->
                    "대기 상태가 '${result.rows.first().statusLabel}'로 바뀌었습니다."
                else -> {
                    val prevMap = prevSnapshot.split(";").mapNotNull {
                        val kv = it.split("=", ":")
                        if (kv.size >= 2) kv[0] to kv[1].toIntOrNull() else null
                    }.toMap()
                    waiting.joinToString("\n") {
                        val before = prevMap[it.uuid]
                        val from = if (before == null || before == 0) "-" else "${before}번"
                        "출국 ${WaitlistApi.formatDate(it.departingAt, "MM-dd")} ${it.typeLabel}: " +
                            "$from → ${if (it.queueNumber > 0) "${it.queueNumber}번" else "산출 중"}"
                    }
                }
            }
            Notifications.alert(this, "대기순번 변동", alertText)
        }

        try { History.append(this, result.rows) } catch (e: Exception) { Log.w(TAG, "history append failed", e) }
        prefs.lastSnapshot = snapshot
        prefs.lastSummary = title
        prefs.lastCheckedAt = System.currentTimeMillis()
        broadcast(big)
    }

    /** 6시간마다 새 버전이 있는지 확인하고, 있으면 알림을 띄운다. */
    private fun maybeCheckUpdate() {
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheckAt < 6L * 3600_000L) return
        prefs.lastUpdateCheckAt = now
        try {
            val rel = UpdateChecker.checkForUpdate() ?: return
            if (prefs.notifiedVersion == rel.versionName) return
            prefs.notifiedVersion = rel.versionName
            Notifications.updateAvailable(this, rel.versionName)
        } catch (e: Exception) {
            Log.i(TAG, "update check skipped: ${e.message}")
        }
    }

    private fun broadcast(detail: String) {
        sendBroadcast(Intent(BROADCAST_UPDATE).setPackage(packageName).putExtra("detail", detail))
    }

    // ---- 다음 조회 예약 (Doze 상태에서도 깨어나도록 allowWhileIdle 사용) ----

    private fun pollPendingIntent(): PendingIntent {
        val i = Intent(this, WaitlistService::class.java).setAction(ACTION_POLL)
        return PendingIntent.getForegroundService(
            this, 100, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleNext() {
        if (!prefs.monitoring) return
        val am = getSystemService(AlarmManager::class.java)
        val minutes = prefs.intervalMinutes.coerceAtLeast(1)
        val at = SystemClock.elapsedRealtime() + minutes * 60_000L
        val pi = pollPendingIntent()
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        }
    }

    private fun cancelAlarm() {
        getSystemService(AlarmManager::class.java).cancel(pollPendingIntent())
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
