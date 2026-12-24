package dev.openrplayer.mobile

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.openrplayer.mobile.player.HistoryStore
import dev.openrplayer.mobile.player.webUri
import dev.openrplayer.mobile.ui.HomeScreen
import dev.openrplayer.mobile.ui.OpenRPlayerTheme

class MainActivity : ComponentActivity() {
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // Lets the video be opened again from the history.
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            play(uri.toString())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the bar icons must be light even when the phone is in light mode.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        val history = HistoryStore.get(this)
        setContent {
            OpenRPlayerTheme {
                val recent by history.recent.collectAsState()
                HomeScreen(
                    recent = recent,
                    onOpenFile = ::openFile,
                    onOpenUrl = { text -> webUri(text)?.also(::play) != null },
                    onPlay = { play(it.uri) },
                    onRemove = {
                        history.remove(it.uri)
                        forget(Uri.parse(it.uri))
                    },
                    onClearHistory = {
                        history.clear()
                        contentResolver.persistedUriPermissions.forEach { forget(it.uri) }
                    },
                )
            }
        }
    }

    private fun openFile() {
        try {
            // MKV and AVI are video/* to Android; some file apps call MKV application/x-matroska.
            picker.launch(arrayOf("video/*", "application/x-matroska"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "This phone has no file picker.", Toast.LENGTH_LONG).show()
        }
    }

    private fun play(uri: String) {
        startActivity(Intent(this, PlayerActivity::class.java).setData(Uri.parse(uri)))
    }

    private fun forget(uri: Uri) {
        runCatching { contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
}
