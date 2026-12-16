package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.countrydetail.domain.GetCountryByCodeUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.MarkCountryAsUnvisitedUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.MarkCountryAsVisitedUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.UpdateCountryNotesUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.UpdateCountryRatingUseCase
import com.tecruz.countrytracker.features.countrydetail.presentation.model.toUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
class CountryDetailViewModel(
    private val getCountryByCodeUseCase: GetCountryByCodeUseCase,
    private val markCountryAsVisitedUseCase: MarkCountryAsVisitedUseCase,
    private val markCountryAsUnvisitedUseCase: MarkCountryAsUnvisitedUseCase,
    private val updateCountryNotesUseCase: UpdateCountryNotesUseCase,
    private val updateCountryRatingUseCase: UpdateCountryRatingUseCase,
    savedStateHandle: SavedStateHandle,
    private val dispatcherProvider: DispatcherProvider,
    private val travelWriteGate: TravelWriteGate,
) : ViewModel() {

    private val countryCode: String = checkNotNull(savedStateHandle["countryCode"])

    private val _internalState = MutableStateFlow(InternalState())
    private val retryGeneration = MutableStateFlow(0)

    /**
     * Each retry generation starts a new read attempt. `catch` lives inside
     * `flatMapLatest` so a failure ends only that attempt and Retry still works.
     */
    private val countryRead: Flow<CountryRead> = retryGeneration.flatMapLatest { generation ->
        flow<CountryRead> {
            emit(CountryRead.Loading)
            getCountryByCodeUseCase(countryCode, retryCatalog = generation > 0).collect { country ->
                emit(CountryRead.Ready(country))
            }
        }.catch { failure ->
            if (failure is CancellationException || failure is Error) throw failure
            emit(CountryRead.Unavailable)
        }
    }

    val state: StateFlow<CountryDetailState> = combine(
        countryRead,
        _internalState,
    ) { read, internal ->
        val country = (read as? CountryRead.Ready)?.country
        val readStatus = when (read) {
            CountryRead.Loading -> CountryDetailReadStatus.Loading
            CountryRead.Unavailable -> CountryDetailReadStatus.Unavailable
            is CountryRead.Ready -> if (country == null) {
                CountryDetailReadStatus.NotFound
            } else {
                CountryDetailReadStatus.Ready
            }
        }
        CountryDetailState(
            country = country?.toUi(),
            isLoading = readStatus == CountryDetailReadStatus.Loading,
            isSaving = internal.pendingWrites > 0,
            error = internal.error,
            notesSaveState = internal.notesSaveState,
            activeNotesSubmissionId = internal.activeNotesSubmissionId,
            readStatus = readStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CountryDetailState(isLoading = true),
    )

    private val _events = Channel<CountryDetailEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /**
     * Accepted writes are processed in action order by a single consumer.
     * SQL statements remain conditional, so the queue complements rather than
     * replaces the visited-state guards in the database.
     */
    private val writes = Channel<WriteRequest>(Channel.UNLIMITED)
    private val consumerActive = AtomicBoolean(true)
    private var editingLease: TravelWriteGate.EditingLease? = null

    private var consumerJob: Job? = null

    /**
     * Set when Back arrives while accepted writes are still queued. Navigation is
     * emitted only after the queue drains, so leaving cannot discard a write the
     * user already confirmed. A failed write clears it and keeps the error visible.
     */
    private var backRequested = false

    /** The single FIFO consumer; visible internally so tests can exercise its completion. */
    internal val writeConsumerJob: Job
        get() = checkNotNull(consumerJob)

    init {
        val job = viewModelScope.launch {
            for (request in writes) {
                try {
                    if (isStillAllowed(request)) {
                        withContext(dispatcherProvider.io) { execute(request) }
                        if (request is WriteRequest.UpdateNotes) {
                            _internalState.update {
                                it.copy(notesSaveState = NotesSaveState.Saved(request.submissionId))
                            }
                        }
                    } else if (request is WriteRequest.UpdateNotes) {
                        _internalState.update {
                            it.copy(notesSaveState = NotesSaveState.Rejected(request.submissionId))
                        }
                    }
                } catch (cancellation: CancellationException) {
                    if (request is WriteRequest.UpdateNotes) {
                        _internalState.update {
                            it.copy(notesSaveState = NotesSaveState.Cancelled(request.submissionId))
                        }
                    }
                    // An operation may be cancelled on its own while this consumer is still
                    // active; only the consumer's own cancellation ends the queue.
                    if (!currentCoroutineContext().isActive) throw cancellation
                } catch (failure: Exception) {
                    handleWriteFailure(request, failure)
                } finally {
                    _internalState.update {
                        it.copy(
                            pendingWrites = (it.pendingWrites - 1).coerceAtLeast(0),
                            // Only one notes request can be active at a time, so its
                            // completion always releases the active submission.
                            activeNotesSubmissionId = if (request is WriteRequest.UpdateNotes) {
                                null
                            } else {
                                it.activeNotesSubmissionId
                            },
                        )
                    }
                    releaseLeaseIfDrained()
                    navigateIfDrained()
                }
            }
        }
        consumerJob = job
        job.invokeOnCompletion {
            // Runs after the consumer body (including any executing write) has ended.
            // Buffered requests are discarded, admission stops and ownership is released
            // exactly once, also when cancellation happens before the body starts.
            consumerActive.set(false)
            writes.cancel()
            backRequested = false
            editingLease?.release()
            editingLease = null
            _internalState.update { internal ->
                // A buffered notes request never executes once the consumer is gone. Clear
                // its token and publish the matching terminal outcome in the same update,
                // so the editor cannot stay guarded by a save that can never complete.
                val activeNotes = internal.activeNotesSubmissionId
                internal.copy(
                    pendingWrites = 0,
                    activeNotesSubmissionId = null,
                    notesSaveState = if (activeNotes != null) {
                        NotesSaveState.Cancelled(activeNotes)
                    } else {
                        internal.notesSaveState
                    },
                )
            }
        }
    }

    fun onAction(action: CountryDetailAction) {
        when (action) {
            is CountryDetailAction.OnMarkAsVisited -> {
                if (state.value.country?.visited == false) enqueue(WriteRequest.CreateVisit(countryCode, action.date))
            }
            is CountryDetailAction.OnUpdateVisitDate -> {
                if (state.value.country?.visited == true) {
                    enqueue(WriteRequest.UpdateVisitDate(countryCode, action.date))
                }
            }
            is CountryDetailAction.OnMarkAsUnvisited -> {
                if (state.value.country?.visited == true) enqueue(WriteRequest.RemoveVisit(countryCode))
            }
            is CountryDetailAction.OnUpdateNotes -> onUpdateNotes(action)
            is CountryDetailAction.OnUpdateRating -> {
                if (state.value.country?.visited == true) enqueue(WriteRequest.UpdateRating(countryCode, action.rating))
            }
            is CountryDetailAction.OnClearError -> _internalState.update { it.copy(error = null) }
            is CountryDetailAction.OnClearNotesSaveState ->
                _internalState.update { it.copy(notesSaveState = NotesSaveState.Idle) }
            is CountryDetailAction.OnRetry -> retryGeneration.update { it + 1 }
            is CountryDetailAction.OnBackRequested -> requestBack()
        }
    }

    private fun requestBack() {
        if (_internalState.value.pendingWrites == 0) {
            _events.trySend(CountryDetailEvent.NavigateBack)
            return
        }
        backRequested = true
    }

    private fun navigateIfDrained() {
        if (!backRequested || _internalState.value.pendingWrites > 0) return
        backRequested = false
        _events.trySend(CountryDetailEvent.NavigateBack)
    }

    /**
     * A read can become unavailable after the dialog was composed, so a click can
     * arrive while the country is unknown. The submission is still answered with a
     * terminal outcome; otherwise the editor would keep its in-flight guard forever
     * after the read recovers.
     */
    private fun onUpdateNotes(action: CountryDetailAction.OnUpdateNotes) {
        if (state.value.country?.visited == true) {
            enqueueNotes(action.notes, action.submissionId)
        } else {
            rejectNotes(action.submissionId)
        }
    }

    private fun enqueueNotes(notes: String, submissionId: String) {
        if (_internalState.value.activeNotesSubmissionId != null) {
            // A repeated or stale submission while another save is active is ignored.
            // Replacing Saving would re-enable the editor while the first save is still
            // being persisted, and a Rejected for the active token would make the screen
            // discard the token that its eventual Saved acknowledgement must match.
            return
        }
        if (!consumerActive.get()) return
        if (!ensureEditingLease()) {
            // Keep the draft and release the editor guard with a matching terminal
            // outcome; no active submission is established for a request never queued.
            _internalState.update {
                it.copy(
                    notesSaveState = NotesSaveState.Failed(
                        submissionId,
                        UiText.StringResource(R.string.transfer_import_busy),
                    ),
                )
            }
            return
        }
        _internalState.update {
            it.copy(
                activeNotesSubmissionId = submissionId,
                notesSaveState = NotesSaveState.Saving,
                pendingWrites = it.pendingWrites + 1,
            )
        }
        if (writes.trySend(WriteRequest.UpdateNotes(countryCode, notes, submissionId)).isFailure) {
            _internalState.update {
                it.copy(
                    pendingWrites = (it.pendingWrites - 1).coerceAtLeast(0),
                    activeNotesSubmissionId = null,
                    notesSaveState = NotesSaveState.Rejected(submissionId),
                )
            }
            releaseLeaseIfDrained()
        }
    }

    private fun rejectNotes(submissionId: String) {
        // A rejection must never replace the state of a save that is still active; its
        // own terminal outcome remains the only acknowledgement for that token.
        if (_internalState.value.activeNotesSubmissionId != null) return
        _internalState.update { it.copy(notesSaveState = NotesSaveState.Rejected(submissionId)) }
    }

    private fun enqueue(request: WriteRequest) {
        if (!consumerActive.get()) return
        if (!ensureEditingLease()) {
            _internalState.update {
                it.copy(error = UiText.StringResource(R.string.transfer_import_busy))
            }
            return
        }
        _internalState.update { it.copy(pendingWrites = it.pendingWrites + 1) }
        if (writes.trySend(request).isFailure) {
            _internalState.update {
                it.copy(
                    pendingWrites = (it.pendingWrites - 1).coerceAtLeast(0),
                    activeNotesSubmissionId = if (request is WriteRequest.UpdateNotes) {
                        null
                    } else {
                        it.activeNotesSubmissionId
                    },
                    notesSaveState = if (request is WriteRequest.UpdateNotes) {
                        NotesSaveState.Rejected(request.submissionId)
                    } else {
                        it.notesSaveState
                    },
                )
            }
            releaseLeaseIfDrained()
        }
    }

    /** One lease is held for the whole queue, including buffered requests. */
    private fun ensureEditingLease(): Boolean {
        if (editingLease != null) return true
        val lease = travelWriteGate.tryAcquireEditing() ?: return false
        editingLease = lease
        return true
    }

    private fun releaseLeaseIfDrained() {
        if (_internalState.value.pendingWrites == 0) {
            editingLease?.release()
            editingLease = null
        }
    }

    private fun isStillAllowed(request: WriteRequest): Boolean {
        val country = state.value.country ?: return false
        return when (request) {
            is WriteRequest.CreateVisit -> !country.visited
            else -> country.visited
        }
    }

    private suspend fun execute(request: WriteRequest) {
        when (request) {
            is WriteRequest.CreateVisit -> markCountryAsVisitedUseCase(request.code, request.date)
            is WriteRequest.UpdateVisitDate -> markCountryAsVisitedUseCase.updateDate(request.code, request.date)
            is WriteRequest.UpdateNotes -> updateCountryNotesUseCase(request.code, request.notes)
            is WriteRequest.UpdateRating -> updateCountryRatingUseCase(request.code, request.rating)
            is WriteRequest.RemoveVisit -> markCountryAsUnvisitedUseCase(request.code)
        }
    }

    private fun handleWriteFailure(request: WriteRequest, failure: Exception) {
        // The queue continues, but Back must no longer silently leave: the failure is
        // only visible while this destination survives.
        backRequested = false
        // Never interpolate the request: its values include notes, ratings and visit dates.
        android.util.Log.e(
            "CountryDetailVM",
            "Write failed: ${request.operation} (${failure.javaClass.simpleName})",
        )
        when (request) {
            is WriteRequest.UpdateNotes -> {
                val message = if (failure is IllegalArgumentException) {
                    UiText.StringResource(R.string.error_notes_too_long, arrayOf(Country.MAX_NOTES_LENGTH))
                } else {
                    UiText.StringResource(R.string.error_save_notes)
                }
                _internalState.update {
                    it.copy(notesSaveState = NotesSaveState.Failed(request.submissionId, message))
                }
            }
            is WriteRequest.UpdateRating -> {
                val message = if (failure is IllegalArgumentException) {
                    UiText.StringResource(
                        R.string.error_invalid_rating,
                        arrayOf(Country.MIN_RATING, Country.MAX_RATING),
                    )
                } else {
                    UiText.StringResource(R.string.error_save_failed)
                }
                _internalState.update { it.copy(error = message) }
            }
            else -> _internalState.update { it.copy(error = UiText.StringResource(R.string.error_save_failed)) }
        }
    }

    private sealed interface CountryRead {
        data object Loading : CountryRead
        data class Ready(val country: Country?) : CountryRead
        data object Unavailable : CountryRead
    }

    private sealed interface WriteRequest {
        val code: String

        val operation: String
            get() = when (this) {
                is CreateVisit -> "CreateVisit"
                is UpdateVisitDate -> "UpdateVisitDate"
                is UpdateNotes -> "UpdateNotes"
                is UpdateRating -> "UpdateRating"
                is RemoveVisit -> "RemoveVisit"
            }

        data class CreateVisit(override val code: String, val date: Long) : WriteRequest

        data class UpdateVisitDate(override val code: String, val date: Long) : WriteRequest

        data class UpdateNotes(override val code: String, val notes: String, val submissionId: String) : WriteRequest

        data class UpdateRating(override val code: String, val rating: Int) : WriteRequest

        data class RemoveVisit(override val code: String) : WriteRequest
    }

    private data class InternalState(
        val pendingWrites: Int = 0,
        val error: UiText? = null,
        val notesSaveState: NotesSaveState = NotesSaveState.Idle,
        val activeNotesSubmissionId: String? = null,
    )
}
