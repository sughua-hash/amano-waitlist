package kr.amano.waitlist

import android.Manifest
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    companion object { const val EXTRA_CHECK_UPDATE = "checkUpdate" }

    private lateinit var prefs: Prefs
    private lateinit var etCar: EditText
    private lateinit var etPhone: EditText
    private lateinit var tvInterval: TextView
    private lateinit var btnToggle: Button
    private lateinit var btnNow: Button
    private lateinit var btnBattery: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvDetail: TextView
    private lateinit var tvVersion: TextView

    private val intervals = listOf(1, 2, 3, 5, 10, 15, 30, 60)
    private val bg = Executors.newSingleThreadExecutor()

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refreshStatus(intent.getStringExtra("detail"))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        Notifications.ensureChannels(this)

        setSupportActionBar(findViewById<Toolbar>(R.id.toolbar))

        etCar = findViewById(R.id.etCar)
        etPhone = findViewById(R.id.etPhone)
        tvInterval = findViewById(R.id.tvInterval)
        btnToggle = findViewById(R.id.btnToggle)
        btnNow = findViewById(R.id.btnNow)
        btnBattery = findViewById(R.id.btnBattery)
        tvStatus = findViewById(R.id.tvStatus)
        tvDetail = findViewById(R.id.tvDetail)
        tvVersion = findViewById(R.id.tvVersion)

        etCar.setText(prefs.carNumber)
        etPhone.setText(prefs.phone)
        tvVersion.text = "버전 ${BuildConfig.VERSION_NAME}"

        findViewById<android.view.View>(R.id.rowInterval).setOnClickListener { showIntervalDialog() }

        btnToggle.setOnClickListener {
            if (prefs.monitoring) {
                WaitlistService.stop(this)
                prefs.monitoring = false
                refreshStatus(null)
            } else {
                if (saveInputs()) startMonitoring()
            }
        }
        btnNow.setOnClickListener {
            if (saveInputs()) {
                prefs.monitoring = true
                startForegroundService(
                    Intent(this, WaitlistService::class.java).setAction(WaitlistService.ACTION_POLL)
                )
                Toast.makeText(this, "조회 중…", Toast.LENGTH_SHORT).show()
            }
        }
        btnBattery.setOnClickListener { requestIgnoreBatteryOptimization() }
        findViewById<Button>(R.id.btnHistory).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        requestNotificationPermission()
        handleIntent(intent)
        // 앱을 열 때마다 업데이트 확인. 새 버전이 있으면 바로 내려받아 설치 화면으로 진행.
        checkUpdate(silent = true, autoInstall = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_CHECK_UPDATE, false) == true) checkUpdate(silent = false, autoInstall = true)
    }

    // ---------- 메뉴 ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu); return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_interval -> showIntervalDialog()
            R.id.menu_history -> startActivity(Intent(this, HistoryActivity::class.java))
            R.id.menu_check_update -> checkUpdate(silent = false)
            R.id.menu_open_site -> startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://valet.amanopark.co.kr/booking-waitlist"))
            )
            R.id.menu_about -> AlertDialog.Builder(this)
                .setTitle(getString(R.string.app_name))
                .setMessage(
                    "버전 ${BuildConfig.VERSION_NAME}\n\n" +
                        "valet.amanopark.co.kr 의 대기순번 확인 API를 주기적으로 조회해 알림으로 표시합니다.\n\n" +
                        "업데이트 저장소: github.com/${BuildConfig.UPDATE_REPO}"
                )
                .setPositiveButton("확인", null).show()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // ---------- 새로고침 주기 ----------

    private fun intervalLabel(min: Int) = if (min >= 60 && min % 60 == 0) "${min / 60}시간마다" else "${min}분마다"

    private fun showIntervalDialog() {
        val labels = intervals.map { intervalLabel(it) } + "직접 입력…"
        val current = intervals.indexOf(prefs.intervalMinutes)
        AlertDialog.Builder(this)
            .setTitle("새로고침 주기")
            .setSingleChoiceItems(labels.toTypedArray(), current) { d, which ->
                d.dismiss()
                if (which == intervals.size) showCustomIntervalDialog()
                else applyInterval(intervals[which])
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showCustomIntervalDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "분 단위 (1~1440)"
            setText(prefs.intervalMinutes.toString())
        }
        AlertDialog.Builder(this)
            .setTitle("새로고침 주기 (분)")
            .setView(input)
            .setPositiveButton("적용") { _, _ ->
                val m = input.text.toString().toIntOrNull()
                if (m == null || m < 1 || m > 1440) Toast.makeText(this, "1~1440 사이의 숫자를 입력하세요.", Toast.LENGTH_SHORT).show()
                else applyInterval(m)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 주기를 저장하고, 모니터링 중이면 즉시 새 주기로 다시 예약한다. */
    private fun applyInterval(minutes: Int) {
        prefs.intervalMinutes = minutes
        tvInterval.text = intervalLabel(minutes)
        if (prefs.monitoring) {
            startForegroundService(
                Intent(this, WaitlistService::class.java).setAction(WaitlistService.ACTION_RESCHEDULE)
            )
            Toast.makeText(this, "${intervalLabel(minutes)} 조회로 변경했습니다.", Toast.LENGTH_SHORT).show()
        }
        refreshStatus(null)
    }

    // ---------- 업데이트 ----------

    /** 설치 권한을 켜러 설정으로 나갔다가 돌아왔을 때 이어서 설치하기 위한 보류 릴리스 */
    private var pendingRelease: UpdateChecker.Release? = null
    private var updateInProgress = false

    private fun checkUpdate(silent: Boolean, autoInstall: Boolean = false) {
        if (updateInProgress) return
        prefs.lastUpdateCheckAt = System.currentTimeMillis()
        if (!silent) Toast.makeText(this, "업데이트 확인 중…", Toast.LENGTH_SHORT).show()
        bg.execute {
            try {
                val rel = UpdateChecker.checkForUpdate()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (rel == null) {
                        if (!silent) Toast.makeText(this, "최신 버전입니다. (${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                    } else if (autoInstall && UpdateChecker.canInstall(this)) {
                        Toast.makeText(this, "새 버전 ${rel.versionName} 을 내려받습니다…", Toast.LENGTH_SHORT).show()
                        startDownload(rel)
                    } else showUpdateDialog(rel)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!silent && !isFinishing) Toast.makeText(this, "업데이트 확인 실패: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showUpdateDialog(rel: UpdateChecker.Release) {
        AlertDialog.Builder(this)
            .setTitle("새 버전 ${rel.versionName}")
            .setMessage(
                "현재 ${BuildConfig.VERSION_NAME} → ${rel.versionName}\n\n" +
                    (rel.notes.ifBlank { "변경 사항 설명 없음" }).take(600) +
                    "\n\n지금 내려받아 설치할까요? 마지막 '설치' 버튼은 안드로이드 정책상 직접 눌러야 합니다."
            )
            .setPositiveButton("업데이트") { _, _ -> startDownload(rel) }
            .setNegativeButton("나중에", null)
            .show()
    }

    private fun startDownload(rel: UpdateChecker.Release) {
        if (!UpdateChecker.canInstall(this)) {
            pendingRelease = rel
            AlertDialog.Builder(this)
                .setTitle("설치 권한 필요")
                .setMessage("이 앱이 업데이트를 설치할 수 있도록 '이 출처의 앱 허용'을 켜 주세요. 켜고 돌아오면 자동으로 이어서 설치합니다.")
                .setPositiveButton("설정 열기") { _, _ -> startActivity(UpdateChecker.installPermissionIntent(this)) }
                .setNegativeButton("취소", null).show()
            return
        }
        @Suppress("DEPRECATION")
        val pd = ProgressDialog(this).apply {
            setTitle("업데이트 내려받는 중")
            setMessage("버전 ${rel.versionName}")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = 100; isIndeterminate = false; setCancelable(false)
            show()
        }
        pendingRelease = null
        updateInProgress = true
        bg.execute {
            try {
                val file = UpdateChecker.download(this, rel) { p -> runOnUiThread { pd.progress = p } }
                runOnUiThread { updateInProgress = false; pd.dismiss(); UpdateChecker.install(this, file) }
            } catch (e: Exception) {
                runOnUiThread {
                    updateInProgress = false
                    pd.dismiss()
                    AlertDialog.Builder(this).setTitle("다운로드 실패").setMessage(e.message)
                        .setPositiveButton("브라우저로 열기") { _, _ ->
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.pageUrl)))
                        }
                        .setNegativeButton("닫기", null).show()
                }
            }
        }
    }

    // ---------- 기존 로직 ----------

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            this, updateReceiver, IntentFilter(WaitlistService.BROADCAST_UPDATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        refreshStatus(null)
        // 설치 권한을 켜고 돌아온 경우 이어서 설치
        pendingRelease?.let { if (UpdateChecker.canInstall(this)) startDownload(it) }
    }

    override fun onPause() {
        unregisterReceiver(updateReceiver)
        super.onPause()
    }

    override fun onDestroy() {
        bg.shutdownNow()
        super.onDestroy()
    }

    private fun saveInputs(): Boolean {
        val car = Prefs.normalizeCar(etCar.text.toString())
        val phone = Prefs.normalizePhone(etPhone.text.toString())
        if (car.length < 7) {
            etCar.error = "차량번호를 확인하세요 (예: 123가4567)"
            etCar.requestFocus(); return false
        }
        if (!Regex("^010\\d{7,8}$").matches(phone)) {
            etPhone.error = "휴대폰번호를 확인하세요 (010으로 시작, 숫자 10~11자리)"
            etPhone.requestFocus(); return false
        }
        if (car != prefs.carNumber || phone != prefs.phone) {
            // 입력값이 바뀌면 이전 결과와의 비교는 무의미하므로 초기화
            prefs.lastSnapshot = ""
        }
        prefs.carNumber = car
        prefs.phone = phone
        return true
    }

    private fun startMonitoring() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "알림 권한을 허용해야 순번을 알림으로 볼 수 있습니다.", Toast.LENGTH_LONG).show()
            requestNotificationPermission()
        }
        WaitlistService.start(this)
        prefs.monitoring = true
        refreshStatus(null)
    }

    private fun refreshStatus(detail: String?) {
        val on = prefs.monitoring
        btnToggle.text = if (on) "모니터링 중지" else "모니터링 시작"
        tvInterval.text = intervalLabel(prefs.intervalMinutes)
        val last = prefs.lastCheckedAt
        val lastStr = if (last > 0) SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date(last)) else "-"
        tvStatus.text = (if (on) "● 모니터링 중 (${intervalLabel(prefs.intervalMinutes)})" else "○ 중지됨") +
            "\n마지막 조회: $lastStr"
        if (detail != null) tvDetail.text = detail
        else if (prefs.lastSummary.isNotBlank()) tvDetail.text = prefs.lastSummary

        val pm = getSystemService(PowerManager::class.java)
        btnBattery.isEnabled = !pm.isIgnoringBatteryOptimizations(packageName)
        btnBattery.text = if (btnBattery.isEnabled) "배터리 최적화 제외 (백그라운드 조회 안정화)"
        else "배터리 최적화 제외됨 ✓"
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    private fun requestIgnoreBatteryOptimization() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}
