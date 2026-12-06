package ro.fitnesshub

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.saveable.rememberSaveable
import ro.fitnesshub.ui.navigation.AppNavHost
import ro.fitnesshub.ui.theme.FitnessHubTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the status and navigation bars get light icons on any phone theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val container = (application as FitnessHubApp).container
        setContent {
            FitnessHubTheme {
                // Decided once; rememberSaveable keeps the same answer after a rotation,
                // when the navigation graph is rebuilt with its saved back stack.
                val startAtSignIn = rememberSaveable { container.startsAtSignIn() }
                AppNavHost(startAtSignIn)
            }
        }
    }
}
