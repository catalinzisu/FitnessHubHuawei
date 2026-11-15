package ro.fitnesshub.ui.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ro.fitnesshub.R

/** "What will be sent": exactly what the AI coach would send, before anything is sent. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoachPreviewScreen(
    onBack: () -> Unit,
    viewModel: CoachPreviewViewModel = viewModel(factory = CoachPreviewViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // rememberSaveable: the JSON stays open after a rotation.
    var showJson by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.coach_preview_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val overview = state.overview
        // Three states before the content: loading, failed (with Try again), then ready.
        if (state.failed) {
            Column(
                Modifier.padding(padding).fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.coach_preview_failed), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = viewModel::load) { Text(stringResource(R.string.try_again)) }
            }
            return@Scaffold
        }
        if (state.loading || overview == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.coach_preview_intro), style = MaterialTheme.typography.bodyLarge)

            PreviewCard(stringResource(R.string.coach_preview_included_title)) {
                if (overview.isEmpty) {
                    Bullet(stringResource(R.string.coach_preview_no_workouts))
                } else {
                    Bullet(
                        stringResource(
                            R.string.coach_preview_workouts,
                            pluralStringResource(R.plurals.coach_exercises, overview.exercises, overview.exercises),
                            pluralStringResource(R.plurals.coach_days, overview.trainingDays, overview.trainingDays),
                            pluralStringResource(R.plurals.coach_sets, overview.workingSets, overview.workingSets),
                            state.fromDate,
                        ),
                    )
                }
                Bullet(
                    if (overview.sleepNights == 0) {
                        stringResource(R.string.coach_preview_no_sleep)
                    } else {
                        pluralStringResource(R.plurals.coach_preview_sleep, overview.sleepNights, overview.sleepNights)
                    },
                )
                Bullet(
                    if (overview.restingHrDays == 0) {
                        stringResource(R.string.coach_preview_no_resting_hr)
                    } else {
                        pluralStringResource(R.plurals.coach_preview_resting_hr, overview.restingHrDays, overview.restingHrDays)
                    },
                )
                Bullet(
                    if (overview.stressDays == 0) {
                        stringResource(R.string.coach_preview_no_stress)
                    } else {
                        pluralStringResource(R.plurals.coach_preview_stress, overview.stressDays, overview.stressDays)
                    },
                )
            }

            PreviewCard(stringResource(R.string.coach_preview_excluded_title)) {
                Bullet(stringResource(R.string.coach_preview_excluded_identity))
                Bullet(stringResource(R.string.coach_preview_excluded_times))
                Bullet(stringResource(R.string.coach_preview_excluded_other))
            }

            Text(stringResource(R.string.coach_preview_who), style = MaterialTheme.typography.bodyMedium)

            OutlinedButton(onClick = { showJson = !showJson }) {
                Text(stringResource(if (showJson) R.string.coach_preview_hide_json else R.string.coach_preview_show_json))
            }
            if (showJson) {
                SelectionContainer {
                    Text(
                        state.json,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Bullet(text: String) {
    Text("•  $text", style = MaterialTheme.typography.bodyMedium)
}
