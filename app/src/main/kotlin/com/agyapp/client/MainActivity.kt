package com.agyapp.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val session = (application as AgyApp).session
        intent?.getStringExtra("sessionId")?.takeIf { it.isNotEmpty() }?.let { session.select(it) }
        setContent {
            var showSettings by remember { mutableStateOf(false) }
            if (showSettings) {
                SettingsScreen(session) { showSettings = false }
            } else {
                AgyScreen(session, onOpenSettings = { showSettings = true })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("sessionId")?.takeIf { it.isNotEmpty() }?.let {
            (application as AgyApp).session.select(it)
        }
    }

    override fun onResume() {
        super.onResume()
        (application as AgyApp).session.refreshRuntime()
    }
}
