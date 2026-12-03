package com.personal.screentimeguard

import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var totalHeader: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(36, 48, 36, 24)
        }

        val title = TextView(this).apply {
            text = "مراقب استخدام الجهاز"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        root.addView(title)

        totalHeader = TextView(this).apply {
            text = "إجمالي اليوم: جاري الحساب..."
            textSize = 15f
            setTextColor(Color.parseColor("#4ADE80"))
            setPadding(0, 12, 0, 24)
        }
        root.addView(totalHeader)

        val permBtn = Button(this).apply {
            text = "تفعيل الصلاحيات المطلوبة (الاستخدام + القفل)"
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.WHITE)
            setOnClickListener { openPermissions() }
        }
        root.addView(permBtn)

        val refreshBtn = Button(this).apply {
            text = "تحديث القائمة وتشغيل المراقبة"
            setBackgroundColor(Color.parseColor("#0F766E"))
            setTextColor(Color.WHITE)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = 16
            lp.bottomMargin = 24
            layoutParams = lp
            setOnClickListener {
                startMonitorService()
                loadUsageStats()
            }
        }
        root.addView(refreshBtn)

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(listContainer)
        root.addView(scroll)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (hasUsageStatsPermission()) {
            startMonitorService()
            loadUsageStats()
        } else {
            totalHeader.text = "يرجى تفعيل صلاحية الوصول لبيانات الاستخدام أولاً"
        }
    }

    private fun startMonitorService() {
        val intent = Intent(this, MonitorService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun openPermissions() {
        if (!hasUsageStatsPermission()) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            Toast.makeText(this, "فعّل الصلاحية لتطبيق مراقب الاستخدام", Toast.LENGTH_LONG).show()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
            Toast.makeText(this, "اسمح بالظهور فوق التطبيقات لقفل التطبيقات", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "جميع الصلاحيات مفعّلة بنجاح!", Toast.LENGTH_SHORT).show()
    }

    private fun loadUsageStats() {
        listContainer.removeAllViews()
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        val end = System.currentTimeMillis()

        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
        val aggregated = mutableMapOf<String, Long>()
        for (item in stats) {
            if (item.totalTimeInForeground > 60_000L && item.packageName != packageName) {
                aggregated[item.packageName] = (aggregated[item.packageName] ?: 0L) + item.totalTimeInForeground
            }
        }

        val sorted = aggregated.entries.sortedByDescending { it.value }
        val totalMs = sorted.sumOf { it.value }
        totalHeader.text = "إجمالي استخدام اليوم: ${formatDuration(totalMs)}"

        val prefs = getSharedPreferences("limits", Context.MODE_PRIVATE)
        val pm = packageManager

        for ((pkg, timeMs) in sorted) {
            val appName = try {
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                pkg
            }

            val limitMin = prefs.getInt("limit_$pkg", 0)
            val actionType = prefs.getString("action_$pkg", "notify")

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#1E1E1E"))
                setPadding(28, 24, 28, 24)
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = 16
                layoutParams = lp
                setOnClickListener { showLimitDialog(pkg, appName) }
            }

            val row1 = TextView(this).apply {
                text = "$appName  •  ${formatDuration(timeMs)}"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
            }

            val statusText = if (limitMin > 0) {
                val modeAr = if (actionType == "block") "قفل التطبيق" else "إشعارات كل ساعة"
                "الحد اليومي: $limitMin دقيقة ($modeAr) — اضغط للتعديل"
            } else {
                "لا يوجد حد — اضغط لتحديد حد يومي"
            }

            val row2 = TextView(this).apply {
                text = statusText
                textSize = 13f
                setTextColor(if (limitMin > 0) Color.parseColor("#FBBF24") else Color.parseColor("#9CA3AF"))
                setPadding(0, 8, 0, 0)
            }

            card.addView(row1)
            card.addView(row2)
            listContainer.addView(card)
        }
    }

    private fun showLimitDialog(pkg: String, appName: String) {
        val prefs = getSharedPreferences("limits", Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val input = EditText(this).apply {
            hint = "أدخل الحد بالدقائق (مثلاً 60)"
            inputType = InputType.TYPE_CLASS_NUMBER
            val current = prefs.getInt("limit_$pkg", 0)
            if (current > 0) setText(current.toString())
        }
        layout.addView(input)

        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val rbNotify = RadioButton(this).apply {
            text = "إرسال إشعارات كل ساعة بنسبة الزيادة"
            id = 1
        }
        val rbBlock = RadioButton(this).apply {
            text = "قفل التطبيق فوراً عند انتهاء الوقت"
            id = 2
        }
        radioGroup.addView(rbNotify)
        radioGroup.addView(rbBlock)
        if (prefs.getString("action_$pkg", "notify") == "block") rbBlock.isChecked = true else rbNotify.isChecked = true
        layout.addView(radioGroup)

        AlertDialog.Builder(this)
            .setTitle("تحديد حد لـ $appName")
            .setView(layout)
            .setPositiveButton("حفظ") { _, _ ->
                val mins = input.text.toString().toIntOrNull() ?: 0
                val action = if (rbBlock.isChecked) "block" else "notify"
                prefs.edit()
                    .putInt("limit_$pkg", mins)
                    .putString("action_$pkg", action)
                    .apply()
                loadUsageStats()
            }
            .setNeutralButton("إلغاء الحد") { _, _ ->
                prefs.edit().remove("limit_$pkg").remove("action_$pkg").apply()
                loadUsageStats()
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun formatDuration(ms: Long): String {
        val totalMin = ms / 60_000L
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "$h ساعة و $m دقيقة" else "$m دقيقة"
    }
}
