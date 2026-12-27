package com.example.hg630

import android.text.InputType
import android.widget.LinearLayout
import android.Manifest
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var adapter: DeviceAdapter
    private lateinit var searchBox: EditText
    private lateinit var statusText: TextView
    private val router = RouterClient()
    private var devices: List<Device> = emptyList()
    private var allowed: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        setContentView(R.layout.activity_main)

        searchBox = findViewById(R.id.searchBox)
        statusText = findViewById(R.id.statusText)
        val list: RecyclerView = findViewById(R.id.list)
        list.layoutManager = LinearLayoutManager(this)
        adapter = DeviceAdapter(
            onToggle = { d, allow -> toggle(d, allow) },
            onTimer = { d -> showTimer(d) },
            onRename = { d -> showRename(d) },
            onDetails = { d -> showDetails(d) }
        )
        list.adapter = adapter

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { render() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        findViewById<Button>(R.id.btnLogin).apply {
    setOnClickListener {
        if (Prefs.password.isEmpty()) promptLogin() else login()
    }
    setOnLongClickListener {
        promptLogin()
        true
    }
}
        findViewById<Button>(R.id.btnRefresh).setOnClickListener { refresh() }
        findViewById<CheckBox>(R.id.onlineOnly).apply {
            isChecked = Prefs.onlineOnly
            setOnCheckedChangeListener { _, v -> Prefs.onlineOnly = v; render() }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }

        if (Prefs.password.isNotEmpty()) login()
    }

    private fun setStatus(text: String) {
        runOnUiThread { statusText.text = text }
    }

    private fun login() {
        val u = Prefs.user
        val p = Prefs.password
        if (p.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("الدخول")
                .setMessage("اكتب الباسورد الأول (اضغط مطولاً على شريط العنوان)")
                .setPositiveButton("موافق", null)
                .show()
            return
        }
        setStatus("جاري الدخول…")
        GlobalScope.launch(Dispatchers.IO) {
            try {
                router.login(u, p)
                val d = router.hosts()
                val a = router.allowedMacs()
                withContext(Dispatchers.Main) {
                    devices = d
                    allowed = a
                    render()
                    setStatus("✅ متصل")
                }
            } catch (e: Exception) {
                setStatus("خطأ: ${e.message?.take(80)}")
            }
        }
    }
private fun promptLogin() {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(50, 30, 50, 10)
    }
    val userEdit = EditText(this).apply {
        hint = "Username"
        setText(Prefs.user)
    }
    val passEdit = EditText(this).apply {
        hint = "Password"
        setText(Prefs.password)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    box.addView(userEdit)
    box.addView(passEdit)

    AlertDialog.Builder(this)
        .setTitle("الدخول")
        .setView(box)
        .setPositiveButton("دخول") { _, _ ->
            Prefs.user = userEdit.text.toString().trim().ifEmpty { "admin" }
            Prefs.password = passEdit.text.toString()
            login()
        }
        .setNegativeButton("إلغاء", null)
        .show()
}
    private fun refresh() {
        setStatus("جاري التحديث…")
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val d = router.hosts()
                val a = router.allowedMacs()
                withContext(Dispatchers.Main) {
                    devices = d
                    allowed = a
                    render()
                    setStatus("✅ متصل")
                }
            } catch (e: Exception) {
                setStatus("خطأ: ${e.message?.take(80)}")
            }
        }
    }

    private fun render() {
        val q = searchBox.text.toString().trim().lowercase()
        val filtered = devices.filter { d ->
            val name = Prefs.names[d.mac] ?: d.hostName
            val matches = q.isEmpty() || name.lowercase().contains(q) || d.mac.lowercase().contains(q)
            val onlineOk = !Prefs.onlineOnly || d.active
            matches && onlineOk
        }.sortedBy { !it.active }
        adapter.submit(filtered.map { it to (it.mac in allowed) })
    }

    private fun toggle(d: Device, allow: Boolean) {
        setStatus("جاري ${if (allow) "السماح" else "الحظر"}…")
        GlobalScope.launch(Dispatchers.IO) {
            try {
                router.setAllowed(d.mac, allow)
                val a = router.allowedMacs()
                withContext(Dispatchers.Main) {
                    allowed = a
                    render()
                    setStatus("✅ تم")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    setStatus("خطأ")
                    Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showRename(d: Device) {
        val edit = EditText(this).apply { setText(Prefs.names[d.mac] ?: "") }
        AlertDialog.Builder(this)
            .setTitle("تسمية")
            .setView(edit)
            .setPositiveButton("حفظ") { _, _ ->
                val v = edit.text.toString().trim()
                if (v.isEmpty()) Prefs.names.remove(d.mac) else Prefs.names[d.mac] = v
                Prefs.saveNames()
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showDetails(d: Device) {
        val text = """
            HostName: ${d.hostName}
            MAC: ${d.mac}
            IP: ${d.ip}
            الوصلة: ${d.interfaceName}
            RSSI: ${d.rssi}
        """.trimIndent()
        AlertDialog.Builder(this).setTitle("تفاصيل").setMessage(text).show()
    }

    private fun showTimer(d: Device) {
        val edit = EditText(this).apply { setText("60") }
        AlertDialog.Builder(this)
            .setTitle("مؤقت (دقائق)")
            .setView(edit)
            .setPositiveButton("اقفل دلوقتي وافتح بعدين") { _, _ ->
                val m = edit.text.toString().toIntOrNull() ?: return@setPositiveButton
                scheduleTimer(d.mac, false, m)
            }
            .setNegativeButton("افتح دلوقتي واقفل بعدين") { _, _ ->
                val m = edit.text.toString().toIntOrNull() ?: return@setNegativeButton
                scheduleTimer(d.mac, true, m)
            }
            .show()
    }

    private fun scheduleTimer(mac: String, blockNow: Boolean, minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val i = Intent(this, TimerReceiver::class.java)
            .putExtra("mac", mac)
            .putExtra("allow", !blockNow)
        val pi = PendingIntent.getBroadcast(this, mac.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (Build.VERSION.SDK_INT >= 23) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
        val sp = getSharedPreferences("hg630", Context.MODE_PRIVATE)
        val timers = JSONObject(sp.getString("timers", "{}") ?: "{}")
        timers.put(mac, JSONObject().put("at", at).put("allow", !blockNow))
        sp.edit().putString("timers", timers.toString()).apply()

        GlobalScope.launch(Dispatchers.IO) {
            try {
                router.setAllowed(mac, blockNow)
                val a = router.allowedMacs()
                withContext(Dispatchers.Main) { allowed = a; render() }
            } catch (_: Exception) {}
        }
        Toast.makeText(this, "المؤقت اتنفذ", Toast.LENGTH_SHORT).show()
    }
}
