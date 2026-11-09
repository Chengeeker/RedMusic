package com.red.music

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect

class MainActivity : ComponentActivity() {
    private val notifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            (application as MusicApp).store.set("notificationAsked", true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = (application as MusicApp).store
        startService(Intent(this, PlaybackService::class.java))
        setContent {
            val displayMode = store.int("screenRefreshRateMode")
            LaunchedEffect(displayMode) {
                val attributes = window.attributes
                if (displayMode == 0) {
                    attributes.preferredDisplayModeId = 0
                    attributes.preferredRefreshRate = 0f
                } else {
                    val modes = windowManager.defaultDisplay.supportedModes
                    val width = if (displayMode <= 4) modes.maxOf { it.physicalWidth } else 1080
                    val rate = floatArrayOf(120f, 90f, 72f, 60f)[(displayMode - 1) % 4]
                    val mode =
                        modes.firstOrNull {
                            it.physicalWidth == width &&
                                kotlin.math.abs(it.refreshRate - rate) < .6f
                        }
                    if (mode != null) {
                        attributes.preferredDisplayModeId = mode.modeId
                        attributes.preferredRefreshRate = mode.refreshRate
                    }
                }
                window.attributes = attributes
            }
            LaunchedEffect(Unit) {
                if (!store.bool("notificationAsked")) {
                    if (
                        android.os.Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                                android.content.pm.PackageManager.PERMISSION_GRANTED
                    )
                        notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    else store.set("notificationAsked", true)
                }
            }
            RedMusic(store)
        }
    }
}
