package kr.amano.waitlist

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 대기 1건 */
data class WaitlistRow(
    val uuid: String,
    val carNumber: String,
    val type: String,          // PREMIUM / NORMAL 등
    val status: String,        // WAITING / EXPIRED / CANCEL ...
    val queueNumber: Int,      // 0 이면 아직 산출 전
    val departingAt: String,
    val arrivedAt: String,
    val createdAt: String,
) {
    val typeLabel: String get() = if (type == "PREMIUM") "프리미엄" else "일반"
    val statusLabel: String
        get() = when (status) {
            "WAITING" -> "대기 중"
            "EXPIRED" -> "만료"
            "CANCEL" -> "취소"
            else -> status
        }
}

data class WaitlistResult(val counts: Int, val rows: List<WaitlistRow>)

/**
 * valet.amanopark.co.kr 의 "대기순번 확인" 화면이 호출하는 API를 그대로 호출한다.
 * GET https://api.amanopark.co.kr/api/web/booking/waitlist?carNumber=..&phone=..&limit=10&offset=0
 */
object WaitlistApi {
    private const val BASE = "https://api.amanopark.co.kr/api/web/booking/waitlist"

    fun fetch(carNumber: String, phone: String): WaitlistResult {
        val url = BASE +
            "?carNumber=" + URLEncoder.encode(carNumber, "UTF-8") +
            "&phone=" + URLEncoder.encode(phone, "UTF-8") +
            "&limit=10&offset=0"

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Cache-Control", "no-cache, no-store")
            setRequestProperty("Pragma", "no-cache")
            setRequestProperty("Origin", "https://valet.amanopark.co.kr")
            setRequestProperty("Referer", "https://valet.amanopark.co.kr/booking-waitlist")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
            )
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw ApiException("HTTP $code: ${body.take(200)}")

            val root = JSONObject(body)
            val result = root.optJSONObject("result")
            val rc = result?.optInt("code", 200) ?: 200
            if (rc != 200) throw ApiException(result?.optString("message") ?: "API 오류 $rc")

            val data = root.optJSONObject("data") ?: return WaitlistResult(0, emptyList())
            val arr = data.optJSONArray("rows")
            val rows = ArrayList<WaitlistRow>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    rows += WaitlistRow(
                        uuid = o.optString("uuid"),
                        carNumber = o.optString("carNumber"),
                        type = o.optString("type"),
                        status = o.optString("status"),
                        queueNumber = o.optInt("queueNumber", 0),
                        departingAt = o.optString("departingAt"),
                        arrivedAt = o.optString("arrivedAt"),
                        createdAt = o.optString("createdAt"),
                    )
                }
            }
            return WaitlistResult(data.optInt("counts", rows.size), rows)
        } finally {
            conn.disconnect()
        }
    }

    /** 서버 날짜 문자열을 "MM-dd HH:mm" 으로. 형식을 모르면 원문 앞부분을 돌려준다. */
    fun formatDate(raw: String, pattern: String = "MM-dd HH:mm"): String {
        if (raw.isBlank() || raw == "null") return "-"
        val fmt = DateTimeFormatter.ofPattern(pattern)
        try {
            return OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault()).format(fmt)
        } catch (_: Exception) {}
        try {
            return LocalDateTime.parse(raw.replace(' ', 'T').take(19)).format(fmt)
        } catch (_: Exception) {}
        return raw.take(16)
    }
}

class ApiException(message: String) : Exception(message)
