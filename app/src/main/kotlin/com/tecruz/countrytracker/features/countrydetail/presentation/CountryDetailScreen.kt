package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.PrimaryGreen
import com.tecruz.countrytracker.core.designsystem.actionOnBackground
import com.tecruz.countrytracker.core.designsystem.actionOnSurface
import com.tecruz.countrytracker.core.designsystem.errorOnErrorContainer
import com.tecruz.countrytracker.core.designsystem.preview.DevicePreviews
import com.tecruz.countrytracker.core.designsystem.preview.DeviceThemePreviews
import com.tecruz.countrytracker.core.designsystem.preview.ExcludeFromGeneratedCoverageReport
import com.tecruz.countrytracker.core.designsystem.preview.PreviewCountryDetails
import com.tecruz.countrytracker.core.designsystem.preview.PreviewWrapper
import com.tecruz.countrytracker.core.domain.model.VisitDate
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.core.presentation.components.ReadFailureNotice
import com.tecruz.countrytracker.core.presentation.currentLocale
import com.tecruz.countrytracker.core.presentation.localizedCountryName
import com.tecruz.countrytracker.core.presentation.resolve
import com.tecruz.countrytracker.core.util.contentPadding
import com.tecruz.countrytracker.core.util.itemSpacing
import com.tecruz.countrytracker.features.countrydetail.presentation.components.HeroCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.components.RatingCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.UnvisitedConfirmationDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.components.VisitStatusCard
import org.koin.androidx.compose.koinViewModel
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CountryDetailRoot(onNavigateBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: CountryDetailViewModel = koinViewModel()
    val state by viewModel.state.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                CountryDetailEvent.NavigateBack -> onNavigateBack()
                is CountryDetailEvent.ShowSnackbar -> Unit
            }
        }
    }

    CountryDetailScreen(
        state = state,
        onAction = viewModel::onAction,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CountryDetailScreen(
    state: CountryDetailState,
    onAction: (CountryDetailAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Use rememberSaveable to survive process death
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var datePickerEditsVisit by rememberSaveable { mutableStateOf(false) }
    var showNotesDialog by rememberSaveable { mutableStateOf(false) }
    var notesSessionNotes by rememberSaveable { mutableStateOf("") }
    var pendingNotesSubmission by rememberSaveable { mutableStateOf<String?>(null) }
    // Not saveable on purpose: a request from a previous process is not in flight
    // here, so a recreated editor may still submit a new one.
    var notesSubmissionInFlight by remember { mutableStateOf(false) }
    var showUnvisitedConfirmation by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val errorDismissText = stringResource(R.string.error_dismiss)
    val loadingLabel = stringResource(R.string.content_desc_loading)
    val savingLabel = stringResource(R.string.content_desc_saving)
    val windowSizeClass = LocalWindowSizeClass.current
    val cPadding = windowSizeClass.contentPadding()
    val iSpacing = windowSizeClass.itemSpacing()

    // Toolbar and system Back share one path: accepted writes drain before the
    // destination is destroyed, so a queued edit cannot be discarded silently.
    BackHandler { onAction(CountryDetailAction.OnBackRequested) }

    val country = state.country
    val localizedName = country?.let { localizedCountryName(it.code, it.name) }
    val errorMessage = state.error?.resolve()

    // A restored dialog must not outlive the visited state it was opened for.
    // A temporary read failure keeps an open notes draft; only a definitive
    // missing/unvisited country closes the obsolete editors.
    val visitIsGone = when (state.readStatus) {
        CountryDetailReadStatus.NotFound -> true
        CountryDetailReadStatus.Ready -> country?.visited != true
        else -> false
    }
    LaunchedEffect(visitIsGone) {
        if (visitIsGone) {
            showUnvisitedConfirmation = false
            if (datePickerEditsVisit) {
                showDatePicker = false
            }
            if (showNotesDialog) {
                showNotesDialog = false
                pendingNotesSubmission = null
                notesSubmissionInFlight = false
                onAction(CountryDetailAction.OnClearNotesSaveState)
            }
        }
    }

    // The ViewModel owns the active submission. Keeping the pending token aligned
    // with it means a duplicate or a recreated editor cannot orphan the token whose
    // acknowledgement will actually arrive.
    LaunchedEffect(state.activeNotesSubmissionId) {
        state.activeNotesSubmissionId?.let { pendingNotesSubmission = it }
    }

    // Complete only the request that produced the current terminal outcome. Every
    // terminal state carries its submission token, so consecutive identical failures
    // still restart this effect even when composition never observed Saving: the
    // in-flight guard is released without depending on an intermediate render.
    LaunchedEffect(state.notesSaveState) {
        when (val saveState = state.notesSaveState) {
            is NotesSaveState.Saved -> {
                if (saveState.submissionId == pendingNotesSubmission) {
                    notesSubmissionInFlight = false
                    pendingNotesSubmission = null
                    if (showNotesDialog) {
                        showNotesDialog = false
                        onAction(CountryDetailAction.OnClearNotesSaveState)
                    }
                }
            }
            is NotesSaveState.Failed -> {
                if (saveState.submissionId == pendingNotesSubmission) {
                    notesSubmissionInFlight = false
                    pendingNotesSubmission = null
                }
            }
            is NotesSaveState.Cancelled -> {
                if (saveState.submissionId == pendingNotesSubmission) {
                    notesSubmissionInFlight = false
                    pendingNotesSubmission = null
                }
            }
            is NotesSaveState.Rejected -> {
                if (saveState.submissionId == pendingNotesSubmission) {
                    notesSubmissionInFlight = false
                    pendingNotesSubmission = null
                }
            }
            NotesSaveState.Idle -> notesSubmissionInFlight = false
            NotesSaveState.Saving -> Unit
        }
    }

    // Resolve resource-backed errors in composition before showing the snackbar.
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            snackbarHostState.showSnackbar(
                message = errorMessage,
                actionLabel = errorDismissText,
            )
            onAction(CountryDetailAction.OnClearError)
        }
    }

    // Date Picker Dialog
    if (showDatePicker && country != null) {
        val storedDate = country.visitedDate
        val locale = currentLocale()
        val pickerSeed = remember(storedDate) { VisitDate.pickerSeed(storedDate) }
        val storedDateOutsidePicker =
            remember(storedDate) { storedDate != null && VisitDate.isOutsidePicker(storedDate) }
        val formattedStoredDate = remember(storedDate, locale) {
            storedDate?.takeIf { storedDateOutsidePicker }?.let { CountryLocalization.formatDate(it, locale) }
        }
        val selectableDates = remember {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    VisitDate.isPickerSelectable(utcTimeMillis)

                override fun isSelectableYear(year: Int): Boolean =
                    year in VisitDate.PICKER_MIN_YEAR..VisitDate.PICKER_MAX_YEAR
            }
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = pickerSeed,
            yearRange = VisitDate.PICKER_MIN_YEAR..VisitDate.PICKER_MAX_YEAR,
            selectableDates = selectableDates,
        )
        // A stored date outside the picker window is only shown through a seed.
        // Remember the last day the user deliberately picked, not just a flag: it
        // is only trusted when it matches the current selection, so a restored
        // picker that fell back to the seed is never mistaken for a choice.
        var pickerSelection by rememberSaveable(storedDate) { mutableLongStateOf(NO_PICKER_SELECTION) }
        // The first emission after (re)creation reflects the restored picker, not a
        // user change, so it must not turn a seed fallback into a deliberate choice.
        var pickerHydrated by remember(storedDate) { mutableStateOf(false) }
        LaunchedEffect(datePickerState.selectedDateMillis) {
            val selected = datePickerState.selectedDateMillis
            pickerSelection = if (pickerHydrated) {
                nextPickerSelection(tracked = pickerSelection, selected = selected, seed = pickerSeed)
            } else {
                pickerHydrated = true
                restoredPickerSelection(tracked = pickerSelection, selected = selected, seed = pickerSeed)
            }
        }

        val pickerColors = datePickerColors()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        // Confirming without changing the day keeps the stored instant
                        // exactly, including an imported non-midnight time or a date the
                        // picker cannot represent.
                        val selected = datePickerState.selectedDateMillis
                        val date = resolvePickedVisitDate(
                            selected = selected,
                            stored = country.visitedDate,
                            selectionChanged = isDeliberatePickerSelection(pickerSelection, selected),
                        )
                        // A confirmation without a new selection still reports the
                        // stored instant, as before; it is never the clamped seed.
                        date?.let {
                            if (datePickerEditsVisit) {
                                onAction(CountryDetailAction.OnUpdateVisitDate(it))
                            } else {
                                onAction(CountryDetailAction.OnMarkAsVisited(it))
                            }
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(
                        stringResource(R.string.ok),
                        color = MaterialTheme.colorScheme.actionOnSurface,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(
                        stringResource(R.string.cancel),
                        color = MaterialTheme.colorScheme.actionOnSurface,
                    )
                }
            },
            colors = pickerColors,
        ) {
            Column {
                // A stored or imported date outside the picker window is kept until the
                // user confirms another one; say so before the dialog can dismiss.
                if (formattedStoredDate != null) {
                    Text(
                        text = stringResource(R.string.visit_date_outside_picker, formattedStoredDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }
                DatePicker(
                    state = datePickerState,
                    colors = pickerColors,
                )
            }
        }
    }

    // Unvisited Confirmation Dialog. Only a currently visited country can be removed.
    if (showUnvisitedConfirmation && country?.visited == true) {
        UnvisitedConfirmationDialog(
            onConfirm = {
                onAction(CountryDetailAction.OnMarkAsUnvisited)
                showUnvisitedConfirmation = false
            },
            onDismiss = { showUnvisitedConfirmation = false },
        )
    }

    // Notes Dialog. The draft session is hoisted so a temporary read failure
    // cannot destroy the editor's saveable state. While the country read is not
    // ready the editor is hidden so Retry and Back stay reachable; it reappears
    // with the same draft after a successful recovery.
    if (showNotesDialog && state.readStatus == CountryDetailReadStatus.Ready) {
        NotesDialog(
            currentNotes = notesSessionNotes,
            draft = notesSessionNotes,
            onDraftChange = { notesSessionNotes = it },
            onDismiss = {
                // Guard synchronously: a dismissal (Cancel, back, outside tap) can be
                // queued before the Saving state reaches composition. Closing here would
                // clear the pending token while persistence continues, losing the draft
                // if it fails. The guard is released by every terminal outcome.
                if (!notesSubmissionInFlight) {
                    pendingNotesSubmission = null
                    notesSubmissionInFlight = false
                    showNotesDialog = false
                    onAction(CountryDetailAction.OnClearNotesSaveState)
                }
            },
            onSave = { notes ->
                // Guard synchronously: the Saving state cannot reach composition before
                // a second click in the same frame. The ViewModel accepts only the first
                // request, so the pending token must stay with that one.
                if (!notesSubmissionInFlight) {
                    notesSubmissionInFlight = true
                    val submissionId = UUID.randomUUID().toString()
                    pendingNotesSubmission = submissionId
                    onAction(CountryDetailAction.OnUpdateNotes(notes, submissionId))
                }
            },
            // The in-flight request and the active submission, not just the Saving
            // outcome, keep the dialog locked: neither a queued dismissal nor clearing
            // the outcome may re-enable editing or close the editor mid-save.
            isSaving = notesSubmissionInFlight ||
                state.notesSaveState is NotesSaveState.Saving ||
                state.activeNotesSubmissionId != null,
            saveError = (state.notesSaveState as? NotesSaveState.Failed)?.message,
        )
    }
    if (state.readStatus == CountryDetailReadStatus.Loading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .semantics { contentDescription = loadingLabel },
            contentAlignment = Alignment.Center,
        ) {
            LoadingIndicator(color = MaterialTheme.colorScheme.actionOnBackground)
        }
        return
    }

    if (country == null) {
        // Persistent read outcome instead of an indefinite spinner.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(cPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (state.readStatus == CountryDetailReadStatus.Unavailable) {
                ReadFailureNotice(
                    message = UiText.StringResource(R.string.error_load_country),
                    onRetry = { onAction(CountryDetailAction.OnRetry) },
                )
            } else {
                Text(
                    text = stringResource(R.string.error_country_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { onAction(CountryDetailAction.OnBackRequested) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(stringResource(R.string.content_desc_back))
            }
        }
        return
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        localizedName ?: country.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onAction(CountryDetailAction.OnBackRequested) }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.content_desc_back),
                            tint = Color.White,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = PrimaryGreen,
                    titleContentColor = Color.White,
                ),
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                val colors = MaterialTheme.colorScheme
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                    // The default action colour targets the inverse snackbar,
                    // not this error container.
                    actionColor = colors.errorOnErrorContainer,
                    actionContentColor = colors.errorOnErrorContainer,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(cPadding),
        ) {
            // Hero Card
            HeroCard(
                country = country,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(cPadding))

            if (country.visited) {
                // Visit Status Card
                VisitStatusCard(
                    country = country,
                    onEditDate = {
                        datePickerEditsVisit = true
                        showDatePicker = true
                    },
                    onMarkAsUnvisited = { showUnvisitedConfirmation = true },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(iSpacing))

                // Rating Card
                RatingCard(
                    rating = country.rating,
                    onRatingChange = { rating -> onAction(CountryDetailAction.OnUpdateRating(rating)) },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(iSpacing))

                // Notes Card
                NotesCard(
                    notes = country.notes,
                    onEditNotes = {
                        pendingNotesSubmission = null
                        notesSubmissionInFlight = false
                        onAction(CountryDetailAction.OnClearNotesSaveState)
                        notesSessionNotes = country.notes
                        showNotesDialog = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                // Mark as Visited Button
                Button(
                    onClick = {
                        datePickerEditsVisit = false
                        showDatePicker = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    enabled = !state.isSaving,
                ) {
                    if (state.isSaving) {
                        ContainedLoadingIndicator(
                            modifier = Modifier
                                .size(24.dp)
                                .semantics { contentDescription = savingLabel },
                            // The indicator sits on a primary-container pill, not
                            // on the primary button fill, so pair it with the
                            // matching on-primary-container foreground.
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            indicatorColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.mark_as_visited),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

/**
 * One date-picker configuration shared by the dialog and the calendar so the
 * two cannot drift into different foreground/background pairs.
 */
@Composable
private fun datePickerColors(): DatePickerColors {
    val colors = MaterialTheme.colorScheme
    return DatePickerDefaults.colors(
        containerColor = colors.surface,
        titleContentColor = colors.onSurface,
        headlineContentColor = colors.onSurface,
        weekdayContentColor = colors.onSurfaceVariant,
        subheadContentColor = colors.onSurfaceVariant,
        navigationContentColor = colors.actionOnSurface,
        yearContentColor = colors.onSurfaceVariant,
        currentYearContentColor = colors.actionOnSurface,
        selectedYearContentColor = colors.onPrimary,
        selectedYearContainerColor = colors.primary,
        dayContentColor = colors.onSurface,
        selectedDayContentColor = colors.onPrimary,
        selectedDayContainerColor = colors.primary,
        todayContentColor = colors.actionOnSurface,
        todayDateBorderColor = colors.actionOnSurface,
        dividerColor = colors.outlineVariant,
    )
}

/** Sentinel for "the user has not deliberately picked a day". */
internal const val NO_PICKER_SELECTION = Long.MIN_VALUE

/**
 * Tracks the last day the user deliberately picked. A selection equal to the
 * seed only counts once the day has been changed at least once, so an untouched
 * out-of-window seed is never mistaken for a choice.
 */
internal fun nextPickerSelection(tracked: Long, selected: Long?, seed: Long): Long = when {
    selected == null -> tracked
    tracked != NO_PICKER_SELECTION || selected != seed -> selected
    else -> tracked
}

/**
 * The tracked selection on the first emission after (re)creation. A restored
 * non-seed day is trusted; a seed is trusted only when the user's last tracked
 * day was already the seed, because otherwise the picker lost its selection.
 */
internal fun restoredPickerSelection(tracked: Long, selected: Long?, seed: Long): Long = when {
    selected == null -> tracked
    selected != seed -> selected
    tracked == seed -> tracked
    else -> NO_PICKER_SELECTION
}

/** True only when the tracked day still matches the current selection. */
internal fun isDeliberatePickerSelection(tracked: Long, selected: Long?): Boolean =
    tracked != NO_PICKER_SELECTION && tracked == selected

/**
 * The date to persist when the date picker is confirmed.
 *
 * [stored] is kept exactly when the selected day did not change (including an
 * imported non-midnight instant) and when the picker was merely seeded for a
 * stored date outside its representable window. An explicit selection wins.
 */
internal fun resolvePickedVisitDate(selected: Long?, stored: Long?, selectionChanged: Boolean): Long? = when {
    selected == null -> null
    stored == null -> selected
    VisitDate.isSameUtcDay(selected, stored) -> stored
    // Only a stored date the picker cannot represent can be "unchanged" while the
    // selection differs from it; confirming the seed must keep the original.
    VisitDate.isOutsidePicker(stored) && !selectionChanged -> stored
    else -> selected
}

// region Previews

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun HeroCardPreview() {
    PreviewWrapper {
        HeroCard(
            country = PreviewCountryDetails.visitedWithNotes,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun VisitStatusCardPreview() {
    PreviewWrapper {
        VisitStatusCard(
            country = PreviewCountryDetails.visitedWithNotes,
            onEditDate = {},
            onMarkAsUnvisited = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun RatingCardPreview() {
    PreviewWrapper {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RatingCard(rating = 4, onRatingChange = {})
            RatingCard(rating = 0, onRatingChange = {})
        }
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun NotesCardWithContentPreview() {
    PreviewWrapper {
        NotesCard(
            notes = PreviewCountryDetails.visitedWithNotes.notes,
            onEditNotes = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun NotesCardEmptyPreview() {
    PreviewWrapper {
        NotesCard(
            notes = "",
            onEditNotes = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun NotesDialogPreview() {
    PreviewWrapper {
        NotesDialog(
            currentNotes = "Amazing trip to NYC! The food was incredible and the people were so friendly.",
            onDismiss = {},
            onSave = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun NotesDialogEmptyPreview() {
    PreviewWrapper {
        NotesDialog(
            currentNotes = "",
            onDismiss = {},
            onSave = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun NotesDialogOverLimitPreview() {
    PreviewWrapper {
        NotesDialog(
            currentNotes = "A".repeat(501),
            onDismiss = {},
            onSave = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun UnvisitedConfirmationDialogPreview() {
    PreviewWrapper {
        UnvisitedConfirmationDialog(
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryDetailScreenVisitedPreview() {
    PreviewWrapper {
        CountryDetailScreen(
            state = CountryDetailState(
                country = PreviewCountryDetails.visitedWithNotes,
                isLoading = false,
            ),
            onAction = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryDetailScreenUnvisitedPreview() {
    PreviewWrapper {
        CountryDetailScreen(
            state = CountryDetailState(
                country = PreviewCountryDetails.unvisited,
                isLoading = false,
            ),
            onAction = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@Preview(name = "Phone landscape", widthDp = 640, heightDp = 360, showBackground = true)
@Composable
private fun CountryDetailScreenShortLandscapePreview() {
    PreviewWrapper {
        CountryDetailScreen(
            state = CountryDetailState(
                country = PreviewCountryDetails.visitedWithNotes,
                isLoading = false,
            ),
            onAction = {},
        )
    }
}

// endregion
