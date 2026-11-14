package ro.fitnesshub.ui.coach

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ro.fitnesshub.R
import ro.fitnesshub.ui.common.InfoCard

/** The Coach tab. For now it explains the coach and opens the "What will be sent" preview (D4 adds the questions). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoachScreen(onOpenPreview: () -> Unit) {
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_coach)) }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            InfoCard(
                title = stringResource(R.string.coach_intro_title),
                body = stringResource(R.string.coach_intro_body),
                primaryLabel = stringResource(R.string.coach_preview_title),
                onPrimary = onOpenPreview,
            )
        }
    }
}
