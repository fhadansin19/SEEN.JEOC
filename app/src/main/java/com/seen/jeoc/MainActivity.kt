package com.seen.jeoc

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.seen.jeoc.scan.has
import com.seen.jeoc.ui.JeocTheme
import com.seen.jeoc.ui.MainScreen

class MainActivity : ComponentActivity() {

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            Controller.start(this)
        }

    private val perms: List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_SCAN)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            JeocTheme {
                MainScreen(
                    onToggle = { if (Hub.running.value) Controller.stop() else startScan() },
                    onClear = { Hub.clear() },
                )
            }
        }
        if (savedInstanceState == null) startScan()
    }

    private fun startScan() {
        val need = perms.filter { !has(it) }
        if (need.isEmpty()) Controller.start(this) else permLauncher.launch(need.toTypedArray())
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Controller.stop()
    }
}
