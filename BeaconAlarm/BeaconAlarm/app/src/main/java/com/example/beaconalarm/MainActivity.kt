package com.example.beaconalarm

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var macInput: EditText
    private lateinit var statusText: TextView
    private lateinit var prefs: android.content.SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
        }

        val label = TextView(this).apply { text = "Beacon MAC address (e.g. C4:7C:8D:11:22:33)" }
        macInput = EditText(this).apply {
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(prefs.getString("mac", ""))
        }

        val timeoutLabel = TextView(this).apply { text = "Alarm after seconds without beacon:" }
        val timeoutInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt("timeoutSec", 120).toString())
        }

        val startBtn = Button(this).apply {
            text = "Start monitoring"
            setOnClickListener {
                val mac = macInput.text.toString().trim().uppercase()
                if (!Regex("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$").matches(mac)) {
                    toast("Invalid MAC address"); return@setOnClickListener
                }
                val t = timeoutInput.text.toString().toIntOrNull() ?: 120
                prefs.edit().putString("mac", mac).putInt("timeoutSec", t).apply()
                if (!checkPermissions()) return@setOnClickListener
                if (!bleEnabled()) { toast("Enable Bluetooth first"); return@setOnClickListener }
                startService(Intent(this@MainActivity, MonitorService::class.java))
                refreshStatus()
            }
        }

        val stopBtn = Button(this).apply {
            text = "Stop"
            setOnClickListener {
                startService(Intent(this@MainActivity, MonitorService::class.java).setAction(MonitorService.ACTION_STOP))
                refreshStatus()
            }
        }

        statusText = TextView(this).apply { textSize = 16f }

        layout.addView(label); layout.addView(macInput)
        layout.addView(timeoutLabel); layout.addView(timeoutInput)
        layout.addView(startBtn); layout.addView(stopBtn); layout.addView(statusText)
        setContentView(layout)

        // Show a hint on how to find the beacon address on first run
        if (prefs.getBoolean("first", true)) {
            toast("Tip: use a BLE scanner app (e.g. 'nRF Connect') to find your beacon's MAC address")
            prefs.edit().putBoolean("first", false).apply()
        }
    }

    override fun onResume() { super.onResume(); refreshStatus() }

    private fun refreshStatus() {
        val running = MonitorService.isRunning
        statusText.text = if (running)
            "Monitoring is ACTIVE. The alarm sounds if the beacon is silent for the configured time."
        else "Monitoring is stopped."
        startService(Intent(this, MonitorService::class.java).setAction(
            if (running) MonitorService.ACTION_STATUS else "noop"))
    }

    private fun bleEnabled(): Boolean {
        val bm = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        return bm.adapter?.isEnabled == true
    }

    private fun neededPerms(): Array<String> {
        val list = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        return list.toTypedArray()
    }

    private fun checkPermissions(): Boolean {
        val missing = neededPerms().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 1)
            return false
        }
        return true
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) {
            // user granted: retry start
            startService(Intent(this, MonitorService::class.java))
        } else toast("Permission denied — BLE scanning will not work")
        refreshStatus()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
