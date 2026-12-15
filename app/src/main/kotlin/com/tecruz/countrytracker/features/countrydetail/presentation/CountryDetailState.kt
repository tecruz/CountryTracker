package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.compose.runtime.Stable
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi

/**
 * Outcome of reading the country route.
 *
 * [Ready] with a null country is not possible; a successful null read is [NotFound].
 * [Unavailable] means the read failed and must not be presented as a missing country.
 */
enum class CountryDetailReadStatus {
    Loading,
    Ready,
    NotFound,
    Unavailable,
}

/**
 * Persistence lifecycle of the notes editor.
 *
 * Every terminal outcome carries the submission token of the exact save it
 * completes. The token keeps consecutive outcomes distinct - even when two
 * failures share the same message - so the editor can reset its in-flight guard
 * without having observed the intermediate [Saving] state, and a stale outcome
 * cannot dismiss or unblock a newer editor session.
 */
sealed interface NotesSaveState {
    data object Idle : NotesSaveState
    data object Saving : NotesSaveState
    data class Failed(val submissionId: String, val message: UiText) : NotesSaveState
    data class Saved(val submissionId: String) : NotesSaveState
    data class Cancelled(val submissionId: String) : NotesSaveState
    data class Rejected(val submissionId: String) : NotesSaveState
}

@Stable
data class CountryDetailState(
    val country: CountryDetailUi? = null,
    val isLoading: Boolean = true,
    val error: UiText? = null,
    val isSaving: Boolean = false,
    val notesSaveState: NotesSaveState = NotesSaveState.Idle,
    val readStatus: CountryDetailReadStatus = when {
        isLoading -> CountryDetailReadStatus.Loading
        country == null -> CountryDetailReadStatus.NotFound
        else -> CountryDetailReadStatus.Ready
    },
)
