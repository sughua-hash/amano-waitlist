package kr.amano.waitlist

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

object Notifications {
    const val CH_STATUS = "waitlist_status"   // 항상 떠 있는 현재 순번 (무음)
    const val CH_ALERT = "waitlist_alert"     // 순번 변동 알림 (소리/진동)
    const val ID_STATUS = 1
    const val ID_ALERT = 2
    const val ID_UPDATE = 3

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "현재 대기순번", NotificationManager.IMPORTANCE_LOW).apply {
                description = "주기적으로 조회한 현재 대기순번을 항상 표시합니다."
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "순번 변동 알림", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "대기순번이 바뀌거나 대기 내역이 사라지면 알립니다."
                enableVibration(true)
            }
        )
    }

    private fun openAppIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun stopIntent(ctx: Context): PendingIntent =
        PendingIntent.getService(
            ctx, 1,
            Intent(ctx, WaitlistService::class.java).setAction(WaitlistService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun refreshIntent(ctx: Context): PendingIntent =
        PendingIntent.getService(
            ctx, 2,
            Intent(ctx, WaitlistService::class.java).setAction(WaitlistService.ACTION_POLL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** 상단에 상시 표시되는 알림 */
    fun status(ctx: Context, title: String, text: String, big: String? = null): Notification =
        NotificationCompat.Builder(ctx, CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat_car)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big ?: text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent(ctx))
            .addAction(0, "지금 조회", refreshIntent(ctx))
            .addAction(0, "중지", stopIntent(ctx))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

    /** 변동 시 소리/진동으로 알리는 알림 */
    fun alert(ctx: Context, title: String, text: String) {
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat_car)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openAppIntent(ctx))
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_ALERT, n)
    }
}

/** 새 버전 안내 알림: 탭하면 앱이 열리며 업데이트 대화상자가 뜬다. */
fun Notifications.updateAvailable(ctx: Context, version: String) {
    val pi = PendingIntent.getActivity(
        ctx, 3,
        Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_CHECK_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val n = NotificationCompat.Builder(ctx, Notifications.CH_ALERT)
        .setSmallIcon(R.drawable.ic_stat_car)
        .setContentTitle("앱 업데이트 가능: 버전 $version")
        .setContentText("탭하면 새 버전을 내려받아 설치합니다.")
        .setAutoCancel(true)
        .setContentIntent(pi)
        .build()
    ctx.getSystemService(NotificationManager::class.java).notify(Notifications.ID_UPDATE, n)
}
