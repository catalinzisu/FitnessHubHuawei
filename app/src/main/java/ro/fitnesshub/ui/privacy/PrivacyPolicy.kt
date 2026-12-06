package ro.fitnesshub.ui.privacy

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ro.fitnesshub.R
import ro.fitnesshub.ui.theme.FitnessHubTheme

/**
 * Privacy policy. Health Connect opens this activity from its permission screen
 * (see the activity and activity-alias in AndroidManifest.xml).
 */
class PrivacyPolicyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the status and navigation bars get light icons on any phone theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            FitnessHubTheme {
                PrivacyPolicyScreen(
                    onBack = ::finish,
                    contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(
    onBack: () -> Unit,
    contentWindowInsets: WindowInsets = WindowInsets(0),
) {
    Scaffold(
        contentWindowInsets = contentWindowInsets,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.privacy_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.privacy_intro), style = MaterialTheme.typography.bodyLarge)
            for ((title, body) in sections) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** The policy's sections in order: (title, text), both string resources. */
private val sections = listOf(
    R.string.privacy_reads_title to R.string.privacy_reads_body,
    R.string.privacy_writes_title to R.string.privacy_writes_body,
    R.string.privacy_phone_title to R.string.privacy_phone_body,
    R.string.privacy_account_title to R.string.privacy_account_body,
    R.string.privacy_server_title to R.string.privacy_server_body,
    R.string.privacy_coach_title to R.string.privacy_coach_body,
    R.string.privacy_control_title to R.string.privacy_control_body,
)
