package com.lirava.music

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.ui.LiravaApp
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val sharedTextState = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        extractSharedText(intent)?.let { sharedTextState.value = it }

        val container = (application as LiravaApplication).container
        setContent {
            val sharedText = sharedTextState.collectAsStateWithLifecycle().value
            LiravaApp(
                container = container,
                incomingSharedText = sharedText,
                onConsumeSharedText = { sharedTextState.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedText(intent)?.let { sharedTextState.value = it }
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val raw = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val urlMatch = Regex("""https?://\S+""").find(raw)
        return urlMatch?.value ?: raw
    }
}
