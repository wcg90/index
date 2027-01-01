package com.index.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import com.index.app.data.importer.ParsedSharePayload
import com.index.app.data.importer.ShareIntentParser
import com.index.app.data.radar.RadarNotificationHelper
import com.index.app.ui.IndexApp

class MainActivity : ComponentActivity() {

    private val pendingShare = mutableStateOf<ParsedSharePayload?>(null)
    private val pendingSharedImageUri = mutableStateOf<Uri?>(null)
    private val openTabRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIntent(intent)
        }

        val container = (application as IndexApplication).container
        setContent {
            IndexApp(
                container = container,
                pendingShare = pendingShare.value,
                onShareConsumed = { pendingShare.value = null },
                pendingSharedImageUri = pendingSharedImageUri.value,
                onSharedImageConsumed = { pendingSharedImageUri.value = null },
                requestedTabRoute = openTabRoute.value,
                onTabRequestConsumed = { openTabRoute.value = null },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        (application as IndexApplication).container.cloudSyncManager.onAppForeground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        val tab = intent.getStringExtra(RadarNotificationHelper.EXTRA_OPEN_TAB)
        if (!tab.isNullOrBlank()) {
            openTabRoute.value = tab
            intent.removeExtra(RadarNotificationHelper.EXTRA_OPEN_TAB)
        }

        val action = intent.action
        val type = intent.type
        if (action == Intent.ACTION_SEND && type?.startsWith("text/") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            if (!sharedText.isNullOrBlank() || !sharedSubject.isNullOrBlank()) {
                pendingShare.value = ShareIntentParser.parse(sharedText, sharedSubject)
                intent.action = Intent.ACTION_MAIN
            }
        } else if (action == Intent.ACTION_SEND && type?.startsWith("image/") == true) {
            val imageUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            if (imageUri != null) {
                pendingSharedImageUri.value = imageUri
                intent.action = Intent.ACTION_MAIN
            }
        }
    }
}
