package ro.fitnesshub.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import ro.fitnesshub.R
import ro.fitnesshub.data.db.SetEntryEntity
import ro.fitnesshub.data.db.WorkoutSessionEntity
import ro.fitnesshub.gym.Progression
import ro.fitnesshub.gym.SetSuggestions
import ro.fitnesshub.gym.WorkoutFormat
import ro.fitnesshub.ui.common.ExerciseThumbnail
import ro.fitnesshub.ui.theme.FitnessHubTheme

private enum class ConfirmAction { Finish, Discard }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutScreen(
    pickedExerciseId: Long?,
    onPickedConsumed: () -> Unit,
    onAddExercise: () -> Unit,
    onOpenExercise: (Long) -> Unit,
    onClose: () -> Unit,
    viewModel: ActiveWorkoutViewModel = viewModel(factory = ActiveWorkoutViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    var confirm by rememberSaveable { mutableStateOf<ConfirmAction?>(null) }
    val session = state.session
    val readOnly = state.readOnly

    LaunchedEffect(pickedExerciseId) {
        if (pickedExerciseId != null) {
            viewModel.addExercise(pickedExerciseId)
            onPickedConsumed()
        }
    }
    LaunchedEffect(state.closed) {
        if (state.closed) onClose()
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(resources.getString(message.text, *message.args.toTypedArray()))
        viewModel.messageShown()
    }

    // Ticks once a second for the elapsed-time subtitle.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(readOnly) {
        while (!readOnly) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            state.title ?: stringResource(R.string.session_title_free),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (session != null) {
                            val subtitle = if (readOnly) {
                                val date = Instant.ofEpochMilli(session.startedAt).atZone(ZoneId.systemDefault())
                                    .format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm"))
                                stringResource(
                                    R.string.session_finished_on,
                                    date,
                                    WorkoutFormat.formatDuration((session.endedAt ?: session.startedAt) - session.startedAt),
                                )
                            } else {
                                WorkoutFormat.formatDuration(now - session.startedAt)
                            }
                            Text(subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { confirm = ConfirmAction.Discard }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(if (readOnly) R.string.session_delete else R.string.session_discard),
                        )
                    }
                    if (!readOnly) {
                        Button(onClick = { confirm = ConfirmAction.Finish }, modifier = Modifier.padding(end = 8.dp)) {
                            Text(stringResource(R.string.session_finish))
                        }
                    }
                },
            )
        },
        bottomBar = {
            state.rest?.let { rest ->
                RestTimerBar(rest, onAdd = { viewModel.addRest(15) }, onSkip = viewModel::skipRest)
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (state.blocks.isEmpty() && !state.loading && !readOnly) {
                item { Text(stringResource(R.string.session_empty)) }
            }
            if (readOnly && session != null) {
                item { WatchStatsCard(session) }
            }
            items(state.blocks, key = { it.exerciseId }) { block ->
                ExerciseCard(
                    block = block,
                    readOnly = readOnly,
                    onOpenProgress = { onOpenExercise(block.exerciseId) },
                    onLog = { weight, reps, rpe, warmup -> viewModel.logSet(block.exerciseId, weight, reps, rpe, warmup) },
                    onEditSet = viewModel::startEdit,
                    onRemove = { viewModel.removeExercise(block.exerciseId) },
                )
            }
            if (!readOnly) {
                item {
                    FilledTonalButton(onClick = onAddExercise, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(stringResource(R.string.session_add_exercise), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }

    state.editing?.let { edit ->
        EditSetDialog(
            edit,
            onSave = viewModel::saveEdit,
            onDelete = viewModel::deleteEditedSet,
            onDismiss = viewModel::cancelEdit,
        )
    }

    confirm?.let { action ->
        val text = when {
            action == ConfirmAction.Finish -> R.string.session_finish_confirm
            readOnly -> R.string.session_delete_confirm
            else -> R.string.session_discard_confirm
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(stringResource(text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (action == ConfirmAction.Finish) viewModel.finish() else viewModel.discard()
                }) {
                    Text(stringResource(if (action == ConfirmAction.Finish) R.string.session_finish else R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Heart rate and calories from the watch, for a finished workout. */
@Composable
private fun WatchStatsCard(session: WorkoutSessionEntity) {
    val parts = buildList {
        session.avgHr?.let { add(stringResource(R.string.session_watch_avg_hr, it)) }
        session.maxHr?.let { add(stringResource(R.string.session_watch_max_hr, it)) }
        session.kcal?.let { add(stringResource(R.string.session_watch_kcal, it.roundToInt())) }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(stringResource(R.string.session_watch_title), style = MaterialTheme.typography.titleSmall)
            Text(
                if (parts.isEmpty()) stringResource(R.string.session_watch_none) else parts.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ExerciseCard(
    block: ExerciseBlock,
    readOnly: Boolean,
    onOpenProgress: () -> Unit,
    onLog: (weight: String, reps: String, rpe: String, warmup: Boolean) -> Unit,
    onEditSet: (SetEntryEntity) -> Unit,
    onRemove: () -> Unit,
) {
    // "Previous" column: last session's working sets, matched to today's by position.
    val previousWorking = block.previous.orEmpty().filter { !it.isWarmup }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Header: photo + name (opens the progress screen), remove while nothing is logged.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).clickable(onClick = onOpenProgress),
            ) {
                ExerciseThumbnail(block.name)
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        block.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (!readOnly) {
                        Text(
                            stringResource(
                                R.string.session_target,
                                block.targetSets,
                                WorkoutFormat.formatRepRange(block.repsMin, block.repsMax),
                                WorkoutFormat.formatDuration(block.restSeconds * 1000L),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (!readOnly && block.sets.isEmpty()) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.remove))
                }
            }
        }

        if (!readOnly && block.hint != null) {
            Text(hintText(block.hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        }

        SetTableHeader()
        // Working sets are numbered by their place in the table (1, 2, 3…), so deleting one renumbers the rest.
        var workingIndex = 0
        block.sets.forEach { set ->
            val previous = if (set.isWarmup) null else previousWorking.getOrNull(workingIndex++)
            SetRow(
                set = set,
                number = workingIndex,
                previous = previous,
                readOnly = readOnly,
                isPr = set.id in block.prSetIds,
                onEdit = { onEditSet(set) },
            )
        }
        if (!readOnly) {
            SetInput(block, previous = previousWorking.getOrNull(workingIndex), onLog = onLog)
        }
    }
}

@Composable
private fun hintText(hint: Progression.Hint): String {
    val weight = WorkoutFormat.formatWeight(hint.weightKg)
    return when (hint) {
        is Progression.Hint.AddWeight -> stringResource(R.string.session_hint_add_weight, weight, hint.reps)
        is Progression.Hint.AddReps -> stringResource(R.string.session_hint_add_reps, weight, hint.reps)
        is Progression.Hint.Repeat -> stringResource(R.string.session_hint_repeat, weight, hint.reps)
    }
}

// Column widths of the set table; the header, the logged rows and the input row share them.
private val SetColumn = 36.dp
private val CheckColumn = 44.dp

@Composable
private fun SetTableHeader() {
    val style = MaterialTheme.typography.labelSmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(stringResource(R.string.session_col_set), style = style, color = color, modifier = Modifier.width(SetColumn))
        Text(stringResource(R.string.session_col_previous), style = style, color = color, modifier = Modifier.weight(1.4f))
        Text(stringResource(R.string.session_col_kg), style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.session_col_reps), style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Box(Modifier.width(CheckColumn), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        }
    }
}

/** A logged set: green row, like a ticked set. Tapping it (unfinished workout) opens "Edit set". */
@Composable
private fun SetRow(
    set: SetEntryEntity,
    number: Int,
    previous: SetEntryEntity?,
    readOnly: Boolean,
    isPr: Boolean,
    onEdit: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(FitnessHubTheme.extra.doneRow)
            .clickable(enabled = !readOnly, onClick = onEdit)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        SetNumber(number, set.isWarmup)
        PreviousText(previous, modifier = Modifier.weight(1.4f))
        Text(
            WorkoutFormat.formatWeight(set.weightKg),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Text(
            set.reps.toString() + (set.rpe?.let { " @" + WorkoutFormat.formatWeight(it) } ?: ""),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.width(CheckColumn), contentAlignment = Alignment.Center) {
            if (isPr) {
                Text(
                    stringResource(R.string.session_pr_badge),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = FitnessHubTheme.extra.record,
                )
            } else {
                Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun SetNumber(number: Int, warmup: Boolean) {
    Text(
        if (warmup) stringResource(R.string.session_set_warmup) else number.toString(),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = if (warmup) FitnessHubTheme.extra.record else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.width(SetColumn),
    )
}

private fun workingSetCount(block: ExerciseBlock): Int = block.sets.count { !it.isWarmup }

@Composable
private fun PreviousText(previous: SetEntryEntity?, modifier: Modifier = Modifier) {
    Text(
        previous?.let { WorkoutFormat.formatSet(it.weightKg, it.reps) } ?: "–",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier,
    )
}

/** The next set: kg and reps pre-filled from last time, ✓ logs it. Warm-up and RPE are optional below. */
@Composable
private fun SetInput(
    block: ExerciseBlock,
    previous: SetEntryEntity?,
    onLog: (weight: String, reps: String, rpe: String, warmup: Boolean) -> Unit,
) {
    // Reset to a fresh suggestion after every logged set and once "last time" has loaded.
    val keys = arrayOf<Any>(block.exerciseId, block.sets.size, block.previous == null)
    val suggestion = SetSuggestions.next(block.sets, block.previous.orEmpty(), block.hint)
    var weight by rememberSaveable(*keys) { mutableStateOf(suggestion?.let { WorkoutFormat.formatWeight(it.weightKg) }.orEmpty()) }
    var reps by rememberSaveable(*keys) { mutableStateOf(suggestion?.reps?.toString().orEmpty()) }
    var rpe by rememberSaveable(*keys) { mutableStateOf("") }
    var warmup by rememberSaveable(*keys) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            SetNumber(workingSetCount(block) + 1, warmup)
            PreviousText(previous, modifier = Modifier.weight(1.4f))
            CellField(weight, { weight = it }, KeyboardType.Decimal, stringResource(R.string.session_col_kg), Modifier.weight(1f))
            CellField(reps, { reps = it }, KeyboardType.Number, stringResource(R.string.session_col_reps), Modifier.weight(1f))
            Box(Modifier.width(CheckColumn), contentAlignment = Alignment.Center) {
                FilledIconButton(onClick = { onLog(weight, reps, rpe, warmup) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.session_log_set))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = warmup, onCheckedChange = { warmup = it })
            Text(stringResource(R.string.session_warmup), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.session_rpe),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
            CellField(rpe, { rpe = it }, KeyboardType.Decimal, "–", Modifier.width(56.dp))
        }
    }
}

/** A small rounded number box for the set table (an OutlinedTextField is too tall for a row). */
@Composable
private fun CellField(
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val textStyle = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.padding(horizontal = 4.dp),
        decorationBox = { inner ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(vertical = 8.dp),
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                }
                inner()
            }
        },
    )
}

/** Dialog that fixes or deletes a logged set. The text fields survive rotation; the error comes from the ViewModel. */
@Composable
private fun EditSetDialog(
    edit: SetEditState,
    onSave: (weight: String, reps: String, rpe: String, warmup: Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val set = edit.set
    var weight by rememberSaveable(set.id) { mutableStateOf(WorkoutFormat.formatWeight(set.weightKg)) }
    var reps by rememberSaveable(set.id) { mutableStateOf(set.reps.toString()) }
    var rpe by rememberSaveable(set.id) { mutableStateOf(set.rpe?.let(WorkoutFormat::formatWeight).orEmpty()) }
    var warmup by rememberSaveable(set.id) { mutableStateOf(set.isWarmup) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.session_edit_set)) },
        text = {
            // Scrolls in landscape, where the dialog is short.
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it },
                    label = { Text(stringResource(R.string.session_weight)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = reps,
                    onValueChange = { reps = it },
                    label = { Text(stringResource(R.string.session_reps)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = rpe,
                    onValueChange = { rpe = it },
                    label = { Text(stringResource(R.string.session_rpe)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = warmup, onCheckedChange = { warmup = it })
                    Text(stringResource(R.string.session_warmup))
                }
                edit.error?.let {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.session_delete_set), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(weight, reps, rpe, warmup) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun RestTimerBar(rest: RestTimerState, onAdd: () -> Unit, onSkip: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            LinearProgressIndicator(
                progress = { rest.remainingSeconds.toFloat() / rest.totalSeconds.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    stringResource(R.string.rest_label, WorkoutFormat.formatDuration(rest.remainingSeconds * 1000L)),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onAdd) { Text(stringResource(R.string.rest_add)) }
                Button(onClick = onSkip) { Text(stringResource(R.string.rest_skip)) }
            }
        }
    }
}
