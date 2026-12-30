package meulab.cinelume

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import meulab.cinelume.core.SessionState
import meulab.cinelume.feature.login.LoginScreen
import meulab.cinelume.ui.shell.Shell
import meulab.cinelume.ui.theme.CinelumeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val app = (application as CinelumeApp).container
        splash.setKeepOnScreenCondition { app.state.value is SessionState.Loading }
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            CinelumeTheme {
                CompositionLocalProvider(LocalApp provides app) {
                    Surface(Modifier.fillMaxSize()) {
                        val state by app.state.collectAsStateWithLifecycle()
                        when (val s = state) {
                            SessionState.Loading -> Unit
                            is SessionState.SignedOut -> LoginScreen(expired = s.expired, server = s.server)
                            is SessionState.SignedIn -> Shell()
                        }
                    }
                }
            }
        }
    }
}
