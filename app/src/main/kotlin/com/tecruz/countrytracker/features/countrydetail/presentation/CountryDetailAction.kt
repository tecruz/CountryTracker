package com.tecruz.countrytracker.features.countrydetail.presentation

sealed interface CountryDetailAction {
    data class OnMarkAsVisited(val date: Long) : CountryDetailAction
    data class OnUpdateVisitDate(val date: Long) : CountryDetailAction
    data object OnMarkAsUnvisited : CountryDetailAction
    data class OnUpdateNotes(val notes: String, val submissionId: String) : CountryDetailAction
    data class OnUpdateRating(val rating: Int) : CountryDetailAction
    data object OnClearError : CountryDetailAction
    data object OnClearNotesSaveState : CountryDetailAction
    data object OnRetry : CountryDetailAction

    /** Back was requested; accepted writes are drained before the destination is left. */
    data object OnBackRequested : CountryDetailAction
}
