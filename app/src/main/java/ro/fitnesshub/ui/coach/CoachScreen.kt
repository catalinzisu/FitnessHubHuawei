package ro.fitnesshub.ui.coach

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ro.fitnesshub.R
import ro.fitnesshub.api.COACH_MAX_QUESTION
import ro.fitnesshub.data.coach.CoachResult
import ro.fitnesshub.data.coach.OfflineReason
import ro.fitnesshub.ui.common.InfoCard

/**
 * The Coach tab: quick questions or your own, then the answer. The AI's answer comes from our server
 * (which asks Gemini); without it, the plateau detector's findings on this phone are the answer.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CoachScreen(
    onOpenPreview: () -> Unit,
    viewModel: CoachViewModel = viewModel(factory = CoachViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val ask = { question: String ->
        keyboard?.hide()
        viewModel.ask(question)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_coach)) },
                actions = { TextButton(onClick = onOpenPreview) { Text(stringResource(R.string.coach_preview_title)) } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.coach_intro_body), style = MaterialTheme.typography.bodyMedium)

            // Opt-in: until the user agrees, nothing is sent; questions get the phone's own findings.
            if (!state.aiEnabled) {
                InfoCard(
                    title = stringResource(R.string.coach_optin_title),
                    body = stringResource(R.string.coach_optin_body),
                    primaryLabel = stringResource(R.string.coach_optin_enable),
                    onPrimary = viewModel::enableAi,
                    secondaryLabel = stringResource(R.string.coach_preview_title),
                    onSecondary = onOpenPreview,
                )
            }

            // Quick questions. The first one names the user's own stuck lift, when there is one.
            val quick = buildList {
                state.stuckLift?.let { add(stringResource(R.string.coach_quick_lift, it)) }
                add(stringResource(R.string.coach_quick_stuck))
                add(stringResource(R.string.coach_quick_next_week))
                add(stringResource(R.string.coach_quick_recovery))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                quick.forEach { question ->
                    SuggestionChip(onClick = { ask(question) }, label = { Text(question) }, enabled = !state.asking)
                }
            }

            OutlinedTextField(
                value = state.question,
                onValueChange = viewModel::onQuestionChange,
                label = { Text(stringResource(R.string.coach_question_label)) },
                isError = state.questionError != null,
                supportingText = {
                    Text(state.questionError?.let { stringResource(it) } ?: "${state.question.length} / $COACH_MAX_QUESTION")
                },
                trailingIcon = {
                    IconButton(onClick = { ask(state.question) }, enabled = !state.asking) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.coach_send))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { ask(state.question) }),
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.asking) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.coach_asking), style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (state.failed) {
                // Not a network problem (those give an offline answer): something on the phone failed.
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.coach_failed), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::askTyped) { Text(stringResource(R.string.try_again)) }
                    }
                }
            }

            state.result?.let { ResultView(it, onRetry = { ask(it.question) }, retryEnabled = !state.asking) }
        }
    }
}

/** [onRetry] asks the same question again; offered when the server or the AI may answer next time. */
@Composable
private fun ResultView(result: CoachResult, onRetry: () -> Unit, retryEnabled: Boolean) {
    // TalkBack reads the new answer when it arrives.
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.coach_you_asked, result.question),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (result) {
            is CoachResult.Ai -> {
                Card(Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(result.answer, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                    }
                }
                // Under every AI answer.
                Text(
                    stringResource(R.string.coach_ai_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // The facts behind the answer, collapsed; open after a rotation too.
                var showFacts by rememberSaveable(result.question) { mutableStateOf(false) }
                TextButton(onClick = { showFacts = !showFacts }) {
                    Text(stringResource(if (showFacts) R.string.coach_hide_facts else R.string.coach_show_facts))
                }
                if (showFacts) FindingsView(result.findings)
            }
            is CoachResult.Offline -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(offlineText(result.reason)), style = MaterialTheme.typography.bodyMedium)
                        if (result.reason.canRetry) {
                            TextButton(onClick = onRetry, enabled = retryEnabled) { Text(stringResource(R.string.try_again)) }
                        }
                    }
                }
                FindingsView(result.findings)
            }
        }
    }
}

@StringRes
private fun offlineText(reason: OfflineReason): Int = when (reason) {
    OfflineReason.AiOff -> R.string.coach_offline_ai_off
    OfflineReason.NotSignedIn -> R.string.coach_offline_not_signed_in
    OfflineReason.NoServer -> R.string.coach_offline_no_server
    OfflineReason.Unreachable -> R.string.coach_offline_unreachable
    OfflineReason.AiUnavailable -> R.string.coach_offline_ai_unavailable
    OfflineReason.Other -> R.string.coach_offline_other
}
