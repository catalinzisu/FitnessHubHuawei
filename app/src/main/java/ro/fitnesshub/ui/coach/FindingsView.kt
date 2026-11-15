package ro.fitnesshub.ui.coach

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ro.fitnesshub.R
import ro.fitnesshub.api.Cause
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.LiftFindings
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.gym.WorkoutFormat
import java.util.Locale

/**
 * The plateau detector's findings in plain words: stuck lifts with their numbers and likely causes,
 * then progressing lifts and recovery. The same view is the whole answer when the AI can't be reached.
 */
@Composable
fun FindingsView(findings: CoachFindings, modifier: Modifier = Modifier) {
    val stuck = findings.lifts.filter { it.status == LiftStatus.Plateau || it.status == LiftStatus.Regressing }
    val progressing = findings.lifts.filter { it.status == LiftStatus.Progressing }
    // The app's current language; Compose redraws this view if the user changes it.
    val locale = LocalLocale.current.platformLocale

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            stuck.isNotEmpty() -> stuck.forEach { StuckLift(it) }
            progressing.isNotEmpty() -> Text(stringResource(R.string.coach_none_stuck), style = MaterialTheme.typography.bodyMedium)
            else -> Text(stringResource(R.string.coach_not_enough_data), style = MaterialTheme.typography.bodyMedium)
        }
        if (progressing.isNotEmpty()) {
            Text(
                stringResource(R.string.coach_progressing, progressing.joinToString { "${it.exercise} (${percent(it.changePercent, locale)})" }),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Recovery(findings)
    }
}

@Composable
private fun StuckLift(lift: LiftFindings) {
    val locale = LocalLocale.current.platformLocale
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(
                if (lift.status == LiftStatus.Regressing) R.string.coach_lift_regressing else R.string.coach_lift_plateau,
                lift.exercise,
            ),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        // Local copies: properties from another module (:shared) can't be smart-cast.
        val before = lift.e1RmBeforeKg
        val now = lift.e1RmNowKg
        if (before != null && now != null) {
            Text(
                stringResource(
                    R.string.coach_lift_e1rm,
                    WorkoutFormat.formatWeight(before),
                    WorkoutFormat.formatWeight(now),
                    percent(lift.changePercent, locale),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            stringResource(
                R.string.coach_lift_training,
                lift.muscle.replaceFirstChar { it.uppercase() },
                number(lift.muscleDaysPerWeek, locale),
                number(lift.muscleSetsPerWeek, locale),
                lift.repRange ?: "–",
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (lift.causes.isEmpty()) {
            Text("•  " + stringResource(R.string.coach_no_cause), style = MaterialTheme.typography.bodyMedium)
        } else {
            lift.causes.forEach { Text("•  " + stringResource(causeText(it)), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Recovery(findings: CoachFindings) {
    val locale = LocalLocale.current.platformLocale
    val sleep = findings.avgSleepHours
    if (sleep != null) {
        Text(
            stringResource(R.string.coach_sleep, number(sleep, locale), findings.nightsUnder7h ?: 0),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    findings.restingHrChangeBpm?.let {
        Text(stringResource(R.string.coach_resting_hr, signed(it, locale)), style = MaterialTheme.typography.bodyMedium)
    }
    findings.avgStress?.let { stress ->
        val change = findings.stressChange
        Text(
            if (change == null) {
                stringResource(R.string.coach_stress, number(stress, locale))
            } else {
                stringResource(R.string.coach_stress_change, number(stress, locale), signed(change, locale))
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (findings.dataMissing.isNotEmpty()) {
        Text(
            stringResource(R.string.coach_missing, findings.dataMissing.joinToString()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@StringRes
private fun causeText(cause: Cause): Int = when (cause) {
    Cause.LowFrequency -> R.string.coach_cause_low_frequency
    Cause.LowVolume -> R.string.coach_cause_low_volume
    Cause.HighVolume -> R.string.coach_cause_high_volume
    Cause.SameRepRange -> R.string.coach_cause_same_reps
    Cause.ShortSleep -> R.string.coach_cause_short_sleep
    Cause.RestingHrUp -> R.string.coach_cause_resting_hr
    Cause.HighStress -> R.string.coach_cause_high_stress
}

/** "+1.5 %", "−3.0 %"; "?" when unknown. */
private fun percent(value: Double?, locale: Locale): String =
    value?.let { String.format(locale, "%+.1f %%", it) } ?: "?"

/** "+3.5", "−1.0": a change, always with its sign. */
private fun signed(value: Double, locale: Locale): String = String.format(locale, "%+.1f", value)

/** 1.5, 2 (no ".0"). */
private fun number(value: Double, locale: Locale): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else String.format(locale, "%.1f", value)
