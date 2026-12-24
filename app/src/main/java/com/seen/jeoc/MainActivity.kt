package com.seen.jeoc

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.seen.jeoc.scan.has
import com.seen.jeoc.ui.JeocTheme
import com.seen.jeoc.ui.MainScreen
import com.seen.jeoc.ui.SplashV6
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            Controller.startService(this)
        }

    private val perms: List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_SCAN)
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        GeoStore.init(this)
        OpLog.init(this)
        runCatching { Retention.cleanup(this) }
        val firstLaunch = savedInstanceState == null
        setContent {
            JeocTheme {
                var splash by rememberSaveable { mutableStateOf(firstLaunch) }
                Box(Modifier.fillMaxSize()) {
                    MainScreen(
                        onToggle = { if (Hub.running.value) Controller.stopService(this@MainActivity) else startScan() },
                        onClear = { Hub.clear() },
                    )
                    if (splash) SplashV6 { splash = false }
                }
            }
        }
        lifecycleScope.launch {
            while (true) {
                if (Prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                delay(2000)
            }
        }
        if (savedInstanceState == null && !Hub.running.value) startScan()
    }

    private fun startScan() {
        val need = perms.filter { !has(it) }
        if (need.isEmpty()) Controller.startService(this) else permLauncher.launch(need.toTypedArray())
    }
}
