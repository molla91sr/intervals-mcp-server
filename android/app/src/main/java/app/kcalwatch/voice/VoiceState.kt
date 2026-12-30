package app.kcalwatch.voice

import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Macros
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What became of one dictation, in the lines that the widget and the app show. */
data class Report(
    val title: String,
    val lines: List<Pair<String, String>> = emptyList(),
    val macros: Macros? = null,
    val note: String = "",
    /** A meal was saved, so there is something to take back. */
    val canUndo: Boolean = false,
) {
    companion object {
        fun undone(gone: List<FoodEntry>) =
            Report("TOLTE ${gone.sumOf { it.kcal }} KCAL", gone.map { it.name to "-${it.kcal} kcal" })
    }
}

sealed interface VoiceState {
    data object Idle : VoiceState

    data class Listening(val text: String) : VoiceState

    data class Thinking(val text: String) : VoiceState

    data class Done(val report: Report) : VoiceState

    val busy get() = this is Listening || this is Thinking
}

/** The one dictation that can be under way. It lives as long as the process: a dead one listens to nothing. */
object Voice {
    private val current = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = current

    internal fun set(state: VoiceState) {
        current.value = state
    }
}
