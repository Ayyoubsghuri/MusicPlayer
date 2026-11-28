package com.aurora.player

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aurora.player.ui.AuroraApp
import com.aurora.player.ui.CrashReport
import com.aurora.player.ui.theme.AuroraTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) viewModel.requestOpenPlayer()
    }

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // No splash screen: the theme's window background is the app background and content draws on the first frame.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) viewModel.requestOpenPlayer()
        val crash = AuroraApplication.crashFile(this).takeIf { it.exists() }?.readText()
        setContent {
            AuroraTheme {
                AuroraApp(viewModel)
                var report by remember { mutableStateOf(crash) }
                report?.let { text ->
                    CrashReport(text) {
                        AuroraApplication.crashFile(this).delete()
                        report = null
                    }
                }
            }
        }
    }
}
