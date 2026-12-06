package ro.fitnesshub.ui.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ro.fitnesshub.R
import ro.fitnesshub.data.db.SessionSummary
import ro.fitnesshub.data.db.TemplateSummary
import ro.fitnesshub.gym.WorkoutFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutHomeScreen(
    onOpenSession: (Long) -> Unit,
    onEditTemplate: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenStats: () -> Unit,
    viewModel: WorkoutHomeViewModel = viewModel(factory = WorkoutHomeViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // One-shot event from the ViewModel: mark it handled first, then navigate.
    LaunchedEffect(state.startedSessionId) {
        val id = state.startedSessionId ?: return@LaunchedEffect
        viewModel.startedSessionOpened()
        onOpenSession(id)
    }
    // UI-only state: whether the "Choose a workout" sheet is open (survives rotation).
    var showStartChoices by rememberSaveable { mutableStateOf(false) }
    val time = DateTimeFormatter.ofPattern("HH:mm")
    val zone = ZoneId.systemDefault()

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_workout)) },
                actions = {
                    TextButton(onClick = onOpenStats) { Text(stringResource(R.string.stats_open)) }
                    TextButton(onClick = onOpenLibrary) { Text(stringResource(R.string.workout_exercise_library)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Workout in progress
            state.activeSession?.let { active ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.workout_in_progress), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(
                                        R.string.workout_started_at,
                                        Instant.ofEpochMilli(active.startedAt).atZone(zone).format(time),
                                        WorkoutFormat.formatDuration(System.currentTimeMillis() - active.startedAt),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Button(onClick = { onOpenSession(active.id) }) { Text(stringResource(R.string.workout_resume)) }
                        }
                    }
                }
            }

            // Start: one button; the user picks which training day (or an empty workout).
            if (state.activeSession == null) {
                item {
                    Button(
                        onClick = { showStartChoices = true },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Text(
                            stringResource(R.string.workout_start_workout),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }

            // Training days
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.workout_training_days),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onEditTemplate(0L) }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(stringResource(R.string.workout_new_day), modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
            if (state.templates.isEmpty()) {
                item { Text(stringResource(R.string.workout_no_days), style = MaterialTheme.typography.bodyMedium) }
            }
            items(state.templates, key = { "day-${it.template.id}" }) { summary ->
                val days = WorkoutFormat.parseWeekdays(summary.template.weekdays)
                ListItem(
                    headlineContent = { Text(summary.template.name) },
                    supportingContent = {
                        Text(
                            (if (days.isEmpty()) stringResource(R.string.workout_no_weekdays) else WorkoutFormat.shortWeekdays(days)) +
                                " · " + pluralStringResource(R.plurals.exercise_count, summary.exerciseCount, summary.exerciseCount),
                        )
                    },
                    modifier = Modifier.clickable { onEditTemplate(summary.template.id) },
                )
            }

            // History
            item { Text(stringResource(R.string.workout_recent), style = MaterialTheme.typography.titleMedium) }
            if (state.recent.isEmpty()) {
                item { Text(stringResource(R.string.workout_no_recent), style = MaterialTheme.typography.bodyMedium) }
            }
            items(state.recent, key = { "recent-${it.id}" }) { session ->
                val date = Instant.ofEpochMilli(session.startedAt).atZone(zone)
                    .format(DateTimeFormatter.ofPattern("EEE d MMM"))
                val duration = WorkoutFormat.formatDuration((session.endedAt ?: session.startedAt) - session.startedAt)
                ListItem(
                    headlineContent = { Text(session.templateName ?: stringResource(R.string.workout_free)) },
                    overlineContent = { Text("$date · $duration") },
                    supportingContent = {
                        val watch = session.avgHr?.let { " · " + stringResource(R.string.session_watch_avg_hr, it) }.orEmpty()
                        Text(
                            pluralStringResource(R.plurals.exercise_count, session.exerciseCount, session.exerciseCount) +
                                " · " + pluralStringResource(R.plurals.working_set_count, session.workingSets, session.workingSets) +
                                watch,
                        )
                    },
                    modifier = Modifier.clickable { onOpenSession(session.id) },
                )
            }
        }
    }

    if (showStartChoices) {
        StartWorkoutSheet(
            choices = state.startChoices,
            isPlannedToday = { viewModel.isPlanned(it) },
            onStart = { templateId ->
                showStartChoices = false
                viewModel.start(templateId)
            },
            onNewDay = {
                showStartChoices = false
                onEditTemplate(0L)
            },
            onDismiss = { showStartChoices = false },
        )
    }
}

/** "Choose a workout": every training day, then an empty workout. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartWorkoutSheet(
    choices: List<TemplateSummary>,
    isPlannedToday: (TemplateSummary) -> Boolean,
    onStart: (templateId: Long?) -> Unit,
    onNewDay: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(
                    stringResource(R.string.workout_choose),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            items(choices, key = { it.template.id }) { summary ->
                val days = WorkoutFormat.parseWeekdays(summary.template.weekdays)
                ListItem(
                    headlineContent = { Text(summary.template.name, fontWeight = FontWeight.SemiBold) },
                    supportingContent = {
                        Text(
                            pluralStringResource(R.plurals.exercise_count, summary.exerciseCount, summary.exerciseCount) +
                                if (days.isEmpty()) "" else " · " + WorkoutFormat.shortWeekdays(days),
                        )
                    },
                    trailingContent = if (isPlannedToday(summary)) {
                        { Text(stringResource(R.string.workout_planned_today), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium) }
                    } else {
                        null
                    },
                    modifier = Modifier.clickable { onStart(summary.template.id) },
                )
            }
            if (choices.isEmpty()) {
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.workout_new_day)) },
                        supportingContent = { Text(stringResource(R.string.workout_no_days)) },
                        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onNewDay),
                    )
                }
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.workout_empty), fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(stringResource(R.string.workout_empty_desc)) },
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                    modifier = Modifier.clickable { onStart(null) },
                )
            }
        }
    }
}
