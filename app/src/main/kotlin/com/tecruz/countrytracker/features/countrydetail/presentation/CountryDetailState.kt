package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.compose.runtime.Stable
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi

/**
 * Persistence lifecycle of the notes editor.
 *
 * [Saved] carries an acknowledgement id so a stale success cannot dismiss a
 * newly opened editor.
 */
sealed interface NotesSaveState {
    data object Idle : NotesSaveState
    data object Saving : NotesSaveState
    data class Failed(val message: UiText) : NotesSaveState
    data class Saved(val requestId: Long) : NotesSaveState
}

@Stable
data class CountryDetailState(
    val country: CountryDetailUi? = null,
    val isLoading: Boolean = true,
    val error: UiText? = null,
    val isSaving: Boolean = false,
    val notesSaveState: NotesSaveState = NotesSaveState.Idle,
)
