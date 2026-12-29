package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.api.selectRelaxiaApiOrigin
import com.example.ui.screens.ServerAppScreen
import com.example.ui.screens.LocalRelaxiaLanguage
import com.example.ui.screens.deviceRelaxiaLanguage
import com.example.ui.screens.deviceUiText
import com.example.ui.screens.uiText
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if(com.example.media.RoomAudioShares.acceptForward(this,intent))return
        setIntent(intent)
        com.example.notifications.NotificationRoutes.accept(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Allow user screenshots on all Relaxia pages; media rooms do not set FLAG_SECURE.
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        com.example.notifications.NotificationRoutes.setup(this)
        if(intent.action==com.example.media.RoomAudioShares.ACTION_FORWARD){
            // A cold or reconstructed Activity has no preserved room authority.
            // Discard the URI and never send it to an old Activity's recipient.
            setIntent(android.content.Intent(android.content.Intent.ACTION_MAIN))
            android.widget.Toast.makeText(this,deviceUiText(this, R.string.ui_music_open_room),android.widget.Toast.LENGTH_LONG).show()
        }else com.example.notifications.NotificationRoutes.accept(intent)
        setContent {
            val initialLanguage = remember { deviceRelaxiaLanguage(this@MainActivity) }
            CompositionLocalProvider(LocalRelaxiaLanguage provides initialLanguage) {
            MyApplicationTheme(layoutDirection = if (initialLanguage == "ar") androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr) {
                if (BuildConfig.LAYALI_API_URL.isNotBlank()) {
                    // Select before the authenticated UI and preserve the origin during rotation.
                    var selectedOrigin by rememberSaveable { mutableStateOf<String?>(null) }
                    LaunchedEffect(Unit) {
                        if (selectedOrigin == null) selectedOrigin = selectRelaxiaApiOrigin(
                            BuildConfig.LAYALI_API_URL, BuildConfig.RELAXIA_API_DOMAIN_VERIFIED
                        )
                    }
                    val readyOrigin = selectedOrigin
                    if (readyOrigin != null) com.example.ui.screens.AndroidReleaseGate(readyOrigin) { ServerAppScreen(readyOrigin) }
                    else Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                            Text("Relaxia", style = MaterialTheme.typography.headlineLarge)
                            Text(uiText(R.string.ui_server_connecting))
                        }
                    }
                } else {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("Relaxia", style = MaterialTheme.typography.headlineLarge)
                            Text(uiText(R.string.ui_server_setup), style = MaterialTheme.typography.titleLarge)
                            Text(uiText(R.string.ui_server_setup_notice))
                        }
                    }
                }
            }
            }
        }
    }
}
