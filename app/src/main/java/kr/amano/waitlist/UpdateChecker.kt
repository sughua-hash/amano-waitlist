package kr.amano.waitlist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases 의 최신 버전과 현재 앱 버전을 비교하고, 새 버전이면 APK를 내려받아 설치 화면을 띄운다.
 * (스토어 밖에서 설치된 앱은 시스템 정책상 완전 무인 설치가 불가능하므로, 마지막 "설치" 탭 한 번은 사용자가 한다.)
 */
object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val API = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"

    data class Release(val versionName: String, val apkUrl: String, val notes: String, val pageUrl: String)

    /** 최신 릴리스 정보. 네트워크 실패 시 예외. */
    fun fetchLatest(): Release {
        val conn = (URL(API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "AmanoWaitlist/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 404) throw Exception("아직 게시된 릴리스가 없습니다.")
            if (code !in 200..299) throw Exception("GitHub 응답 $code")
            val o = JSONObject(body)
            val tag = o.optString("tag_name").removePrefix("v")
            var apk = ""
            val assets = o.optJSONArray("assets")
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break }
            }
            if (apk.isBlank()) throw Exception("릴리스에 APK 파일이 없습니다.")
            return Release(tag, apk, o.optString("body"), o.optString("html_url"))
        } finally { conn.disconnect() }
    }

    /** 현재 버전보다 새로우면 Release, 아니면 null */
    fun checkForUpdate(): Release? {
        val latest = fetchLatest()
        return if (compare(latest.versionName, BuildConfig.VERSION_NAME) > 0) latest else null
    }

    /** "1.2.3" 형태 비교: >0 이면 a 가 더 새 버전 */
    fun compare(a: String, b: String): Int {
        val pa = a.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    /** APK 를 캐시 폴더에 내려받는다. onProgress(0..100) */
    fun download(ctx: Context, release: Release, onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "AmanoWaitlist-${release.versionName}.apk")
        var url = release.apkUrl
        var redirects = 0
        while (true) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000; readTimeout = 60_000
                setRequestProperty("User-Agent", "AmanoWaitlist/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399 && redirects < 5) {
                url = conn.getHeaderField("Location"); conn.disconnect(); redirects++; continue
            }
            if (code !in 200..299) { conn.disconnect(); throw Exception("다운로드 실패 HTTP $code") }
            val total = conn.contentLengthLong
            conn.inputStream.use { ins ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var done = 0L
                    var last = -1
                    while (ins.read(buf).also { read = it } > 0) {
                        os.write(buf, 0, read); done += read
                        if (total > 0) {
                            val p = (done * 100 / total).toInt()
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
            conn.disconnect()
            return out
        }
    }

    /** 미지의 앱 설치 권한이 있는지 (Android 8+) */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    /** 설정 > 이 앱의 "출처를 알 수 없는 앱 설치 허용" 화면 */
    fun installPermissionIntent(ctx: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:${ctx.packageName}"))

    /** 시스템 패키지 설치 화면을 띄운다. */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (e: Exception) { Log.w(TAG, "install intent failed", e) }
    }
}
