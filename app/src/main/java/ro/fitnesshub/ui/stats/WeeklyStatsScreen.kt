package ro.fitnesshub.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ro.fitnesshub.R
import ro.fitnesshub.api.MAX_WEEKLY_GOAL
import ro.fitnesshub.api.WeekStats
import ro.fitnesshub.gym.WorkoutFormat
import ro.fitnesshub.ui.common.InfoCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

/**
 * Weekly stats from the server. A passive view: it shows [WeeklyStatsUiState] and sends every tap
 * to [WeeklyStatsViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyStatsScreen(
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    viewModel: WeeklyStatsViewModel = viewModel(factory = WeeklyStatsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(resources.getString(message.text, *message.args.toTypedArray()))
        viewModel.messageShown()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::load, enabled = !state.loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                },
            )
        },
    ) { padding ->
        val stats = state.stats
        val error = state.error
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when {
                state.notSignedIn -> InfoCard(
                    title = stringResource(R.string.stats_sign_in_title),
                    body = stringResource(R.string.stats_sign_in_body),
                    primaryLabel = stringResource(R.string.stats_sign_in),
                    onPrimary = onSignIn,
                    modifier = Modifier.padding(16.dp),
                )
                stats == null && error != null -> InfoCard(
                    title = stringResource(R.string.stats_error_title),
                    body = stringResource(error.text, *error.args.toTypedArray()),
                    primaryLabel = stringResource(R.string.try_again),
                    onPrimary = viewModel::load,
                    modifier = Modifier.padding(16.dp),
                )
                stats == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // A refresh is running: a thin bar on top of the old numbers.
                    if (state.loading) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }

                    val weeks = stats.weeks.asReversed() // newest first
                    item { GoalCard(thisWeek = weeks.firstOrNull(), goal = stats.weeklyGoal, onChangeGoal = viewModel::openGoalDialog) }
                    item {
                        Text(
                            stringResource(R.string.stats_source),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (weeks.all { it.workouts == 0 }) {
                        item {
                            Text(
                                pluralStringResource(R.plurals.stats_empty, weeks.size, weeks.size),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    } else {
                        items(weeks, key = { it.weekStart }) { week ->
                            WeekCard(week, isThisWeek = week == weeks.first())
                        }
                    }
                }
            }
        }
    }

    state.goalDialog?.let { dialog ->
        GoalDialog(
            dialog = dialog,
            onTextChange = viewModel::onGoalTextChange,
            onSave = viewModel::saveGoal,
            onDismiss = viewModel::dismissGoalDialog,
        )
    }
}

/** This week against the goal, with the button that sets or changes the goal. */
@Composable
private fun GoalCard(thisWeek: WeekStats?, goal: Int?, onChangeGoal: () -> Unit) {
    val done = thisWeek?.workouts ?: 0
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.stats_goal_title), style = MaterialTheme.typography.titleMedium)
            if (goal != null) {
                Text(pluralStringResource(R.plurals.stats_goal_progress, goal, done, goal), style = MaterialTheme.typography.headlineSmall)
                LinearProgressIndicator(
                    progress = { (done.toFloat() / goal).coerceAtMost(1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(pluralStringResource(R.plurals.stats_workouts, done, done), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.stats_no_goal), style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onChangeGoal) {
                Text(stringResource(if (goal == null) R.string.stats_goal_set else R.string.stats_goal_change))
            }
        }
    }
}

/** One week: workouts, goal, volume per muscle and the records set that week. */
@Composable
private fun WeekCard(week: WeekStats, isThisWeek: Boolean) {
    val locale = LocalLocale.current.platformLocale
    val title = if (isThisWeek) {
        stringResource(R.string.stats_this_week)
    } else {
        stringResource(R.string.stats_week_of, LocalDate.parse(week.weekStart).format(DateTimeFormatter.ofPattern("d MMM", locale)))
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                // The current week isn't over, so it can't be "missed" yet.
                when {
                    week.goalMet == true -> Text(
                        stringResource(R.string.stats_goal_met),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    week.goalMet == false && !isThisWeek -> Text(
                        stringResource(R.string.stats_goal_missed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (week.workouts == 0) {
                Text(stringResource(R.string.stats_empty_week), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Text(pluralStringResource(R.plurals.stats_workouts, week.workouts, week.workouts), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.stats_volume, kg(week.totalVolumeKg)), style = MaterialTheme.typography.bodyMedium)
            week.volumeByMuscle.forEach { muscle ->
                Text(
                    pluralStringResource(
                        R.plurals.stats_muscle,
                        muscle.workingSets,
                        muscle.muscle.replaceFirstChar { it.uppercase() },
                        muscle.workingSets,
                        kg(muscle.volumeKg),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (week.personalRecords.isNotEmpty()) {
                Text(
                    stringResource(R.string.stats_records),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp),
                )
                week.personalRecords.forEach { record ->
                    Text(
                        stringResource(
                            R.string.stats_record,
                            record.exerciseName,
                            WorkoutFormat.formatSet(record.weightKg, record.reps),
                            record.estimated1RmKg?.let { WorkoutFormat.formatWeight(it) } ?: "–",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalDialog(
    dialog: GoalDialogState,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stats_goal_title)) },
        text = {
            OutlinedTextField(
                value = dialog.text,
                onValueChange = onTextChange,
                label = { Text(stringResource(R.string.stats_goal_label)) },
                isError = dialog.error != null,
                supportingText = {
                    Text(stringResource(dialog.error ?: R.string.stats_goal_hint, MAX_WEEKLY_GOAL))
                },
                singleLine = true,
                enabled = !dialog.saving,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !dialog.saving) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !dialog.saving) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Whole kilograms: decimals on a weekly total would be noise. */
private fun kg(value: Double): String = value.roundToLong().toString()
