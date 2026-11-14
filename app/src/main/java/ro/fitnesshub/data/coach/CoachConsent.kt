package ro.fitnesshub.data.coach

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the user turned on AI explanations (opt-in, off by default). While it is off, nothing is
 * sent to the server or to Gemini: the coach answers with the findings computed on the phone.
 * Saved in SharedPreferences; [enabled] lets the Coach tab and Settings show the same value live.
 */
class CoachConsent(context: Context) {

    private val prefs = context.getSharedPreferences("coach", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY, value) }
        _enabled.value = value
    }

    private companion object {
        const val KEY = "ai_enabled"
    }
}
