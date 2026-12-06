package kr.amano.waitlist

import android.content.Context
import android.content.SharedPreferences

/** 입력값과 마지막 조회 결과를 저장한다. */
class Prefs(context: Context) {
    val raw: SharedPreferences get() = sp
    private val sp: SharedPreferences =
        context.getSharedPreferences("waitlist", Context.MODE_PRIVATE)

    var carNumber: String
        get() = sp.getString("carNumber", "") ?: ""
        set(v) = sp.edit().putString("carNumber", v).apply()

    var phone: String
        get() = sp.getString("phone", "") ?: ""
        set(v) = sp.edit().putString("phone", v).apply()

    /** 조회 주기(분) */
    var intervalMinutes: Int
        get() = sp.getInt("intervalMinutes", 5)
        set(v) = sp.edit().putInt("intervalMinutes", v).apply()

    /** 사용자가 모니터링을 켜 두었는지 (재부팅 후 자동 재시작 판단용) */
    var monitoring: Boolean
        get() = sp.getBoolean("monitoring", false)
        set(v) = sp.edit().putBoolean("monitoring", v).apply()

    /** 마지막 조회 결과 요약: "uuid=queueNumber:status;..." */
    var lastSnapshot: String
        get() = sp.getString("lastSnapshot", "") ?: ""
        set(v) = sp.edit().putString("lastSnapshot", v).apply()

    var lastSummary: String
        get() = sp.getString("lastSummary", "") ?: ""
        set(v) = sp.edit().putString("lastSummary", v).apply()

    var lastCheckedAt: Long
        get() = sp.getLong("lastCheckedAt", 0L)
        set(v) = sp.edit().putLong("lastCheckedAt", v).apply()

    companion object {
        /** 사이트와 동일하게 휴대폰번호는 숫자만 보낸다. (예: 010-1234-5678 -> 01012345678) */
        fun normalizePhone(raw: String): String = raw.filter { it.isDigit() }

        /** 차량번호는 공백만 제거한다. */
        fun normalizeCar(raw: String): String = raw.replace(" ", "").trim()
    }
}

/** 업데이트 검사 관련 저장값 */
var Prefs.lastUpdateCheckAt: Long
    get() = raw.getLong("lastUpdateCheckAt", 0L)
    set(v) = raw.edit().putLong("lastUpdateCheckAt", v).apply()

/** 이미 알림을 띄운 새 버전 (같은 버전으로 반복 알림 방지) */
var Prefs.notifiedVersion: String
    get() = raw.getString("notifiedVersion", "") ?: ""
    set(v) = raw.edit().putString("notifiedVersion", v).apply()
