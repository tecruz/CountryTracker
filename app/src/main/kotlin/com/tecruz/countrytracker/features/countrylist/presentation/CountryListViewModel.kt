package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrylist.domain.GetAllCountriesUseCase
import com.tecruz.countrytracker.features.countrylist.domain.GetAllRegionsUseCase
import com.tecruz.countrytracker.features.countrylist.domain.GetCountryStatisticsUseCase
import com.tecruz.countrytracker.features.countrylist.domain.GetVisitedCountryCodesUseCase
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryStatistics
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapFailure
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapGeometryLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val KEY_SEARCH_QUERY = "search_query"
private const val KEY_SELECTED_REGION = "selected_region"
private const val KEY_SHOW_ONLY_VISITED = "show_only_visited"
private const val SEARCH_DEBOUNCE_MS = 300L
private const val SUBSCRIPTION_TIMEOUT_MS = 5_000L

private val countriesError = UiText.StringResource(R.string.error_load_countries)
private val statisticsError = UiText.StringResource(R.string.error_load_statistics)
private val regionsError = UiText.StringResource(R.string.error_load_regions)
private val visitedCodesError = UiText.StringResource(R.string.error_load_visited)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class CountryListViewModel(
    private val getAllCountriesUseCase: GetAllCountriesUseCase,
    private val getCountryStatisticsUseCase: GetCountryStatisticsUseCase,
    private val getAllRegionsUseCase: GetAllRegionsUseCase,
    private val getVisitedCountryCodesUseCase: GetVisitedCountryCodesUseCase,
    private val worldMapGeometryLoader: WorldMapGeometryLoader,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val searchQuery = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    private val selectedRegionValue = savedStateHandle.getStateFlow(KEY_SELECTED_REGION, Region.ALL.id)
    private val selectedRegion = selectedRegionValue.map(Region::fromSavedValue)
    private val showOnlyVisited = savedStateHandle.getStateFlow(KEY_SHOW_ONLY_VISITED, false)

    private val retryGeneration = MutableStateFlow(0)
    private val isErrorDismissed = MutableStateFlow(false)

    init {
        // Normalize legacy saved selections ("All", "North America") to stable ids.
        val rawRegion = savedStateHandle.get<String>(KEY_SELECTED_REGION)
        val normalizedRegion = Region.fromSavedValue(rawRegion)
        if (rawRegion != null && rawRegion != normalizedRegion.id) {
            savedStateHandle[KEY_SELECTED_REGION] = normalizedRegion.id
        }
    }

    private val eventsChannel = Channel<CountryListEvent>(Channel.BUFFERED)
    val events = eventsChannel.receiveAsFlow()

    private val debouncedSearchQuery = searchQuery
        .debounce(SEARCH_DEBOUNCE_MS)
        .onStart { emit(searchQuery.value) }

    /**
     * One reactive canonical snapshot. Search, region, and visited restrictions
     * are derived from it instead of re-querying Room for every keystroke.
     *
     * Catalog readiness is checked once per retry generation, before any of the
     * four database-backed streams start collecting. Once available, each stream
     * keeps its own independent read-failure outcome.
     */
    private val catalogDataFlow: Flow<CatalogSnapshot> = retryGeneration.flatMapLatest { generation ->
        flow {
            // A failing readiness check (for example opening the database) is a
            // recoverable catalog outcome for this generation, not a reason to
            // terminate the state-sharing coroutine. Cancellation and fatal
            // errors still propagate.
            val isAvailable = try {
                getAllCountriesUseCase.ensureCatalogAvailable(retry = generation > 0)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (expectedFailure: Exception) {
                // Expected database-open failures become the recoverable catalog outcome.
                false
            }
            if (!isAvailable) {
                emit(CatalogSnapshot.Unavailable)
            } else {
                emitAll(
                    combine(
                        getAllCountriesUseCase.getAllCountries().asSnapshot(countriesError),
                        getCountryStatisticsUseCase().asSnapshot(statisticsError),
                        getVisitedCountryCodesUseCase().asSnapshot(visitedCodesError),
                        getAllRegionsUseCase().asSnapshot(regionsError),
                    ) { countries, statistics, visitedCodes, regions ->
                        CatalogSnapshot.Available(countries, statistics, visitedCodes, regions)
                    },
                )
            }
        }
    }

    private val filtersFlow = combine(
        searchQuery,
        debouncedSearchQuery,
        selectedRegion,
        showOnlyVisited,
        isErrorDismissed,
    ) { query, debouncedQuery, region, visitedOnly, dismissed ->
        FilterSnapshot(query, debouncedQuery, region, visitedOnly, dismissed)
    }

    /**
     * List, statistics, visited codes, and regions.
     * Failures stay on [DataReadStatus.Unavailable] with a [UiText] message.
     * They are not replaced with an empty list or zero statistics.
     * Collection stops with the UI via [SharingStarted.WhileSubscribed], and
     * [flatMapLatest] cancels the previous read when retry changes.
     */
    val state: StateFlow<CountryListState> = combine(
        catalogDataFlow,
        filtersFlow,
    ) { catalog, filters ->
        when (catalog) {
            CatalogSnapshot.Unavailable -> catalogUnavailableState(filters)
            is CatalogSnapshot.Available -> toCountryListState(
                catalog.countries,
                catalog.statistics,
                catalog.visitedCodes,
                catalog.regions,
                filters,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS),
        initialValue = CountryListState(isLoading = true, catalogStatus = DataReadStatus.Loading),
    )

    /**
     * Parsed map geometry. The first emission is [DataReadStatus.Loading]; parsing
     * runs in [WorldMapGeometryLoader] on the injected dispatcher, never in composition.
     */
    val mapState: StateFlow<WorldMapState> = retryGeneration.flatMapLatest {
        flow {
            emit(WorldMapState(status = DataReadStatus.Loading))
            emit(readMap())
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS),
        initialValue = WorldMapState(),
    )

    fun onAction(action: CountryListAction) {
        when (action) {
            is CountryListAction.OnSearchQueryChange -> updateSearchQuery(action.query)
            is CountryListAction.OnRegionSelect -> selectRegion(action.region)
            is CountryListAction.OnToggleShowOnlyVisited -> toggleShowOnlyVisited()
            is CountryListAction.OnCountryClick -> onCountryClick(action.code)
            is CountryListAction.OnClearError -> clearError()
            is CountryListAction.OnRetry -> retry()
        }
    }

    private fun updateSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    private fun selectRegion(region: Region) {
        savedStateHandle[KEY_SELECTED_REGION] = region.id
    }

    private fun toggleShowOnlyVisited() {
        savedStateHandle[KEY_SHOW_ONLY_VISITED] = !showOnlyVisited.value
    }

    private fun onCountryClick(countryCode: String) {
        viewModelScope.launch {
            eventsChannel.send(CountryListEvent.NavigateToDetail(countryCode))
        }
    }

    private fun clearError() {
        isErrorDismissed.value = true
    }

    private fun retry() {
        isErrorDismissed.value = false
        retryGeneration.value = retryGeneration.value + 1
    }

    private suspend fun readMap(): WorldMapState = when (val result = worldMapGeometryLoader.load()) {
        is Result.Success -> WorldMapState(
            status = DataReadStatus.Ready,
            paths = result.data,
        )
        is Result.Failure -> WorldMapState(
            status = DataReadStatus.Unavailable,
            error = result.error.toUiText(),
        )
    }

    private fun toCountryListState(
        countries: Snapshot<List<CountryListItem>>,
        statistics: Snapshot<CountryStatistics>,
        visitedCodes: Snapshot<Set<String>>,
        regions: Snapshot<List<String>>,
        filters: FilterSnapshot,
    ): CountryListState {
        val allCountryValues = (countries as? Snapshot.Ready)?.value.orEmpty()
        val statisticsValues = (statistics as? Snapshot.Ready)?.value
        val visitedValues = (visitedCodes as? Snapshot.Ready)?.value.orEmpty()
        val regionValues = (regions as? Snapshot.Ready)?.value.orEmpty()
        return CountryListState(
            countries = allCountryValues.filterCanonical(filters.region, filters.visitedOnly),
            allCountries = allCountryValues,
            visitedCountryCodes = visitedValues,
            visitedCodesStatus = visitedCodes.toStatus(),
            visitedCount = statisticsValues?.visitedCount ?: 0,
            totalCount = statisticsValues?.totalCount ?: 0,
            percentage = statisticsValues?.percentage ?: 0,
            statisticsStatus = statistics.toStatus(),
            searchQuery = filters.query,
            debouncedSearchQuery = filters.debouncedQuery,
            selectedRegion = filters.region,
            showOnlyVisited = filters.visitedOnly,
            error = primaryError(countries, statistics, visitedCodes, regions, filters.isErrorDismissed),
            isLoading = false,
            allRegions = regionValues.mapNotNull(Region::fromDatabaseValue).distinct(),
            regionsStatus = regions.toStatus(),
            countriesStatus = countries.toStatus(),
            catalogStatus = DataReadStatus.Ready,
        )
    }

    /**
     * A single initialization failure, not four independent stream failures.
     * Counts stay hidden behind the unavailable statuses.
     */
    private fun catalogUnavailableState(filters: FilterSnapshot): CountryListState = CountryListState(
        searchQuery = filters.query,
        debouncedSearchQuery = filters.debouncedQuery,
        selectedRegion = filters.region,
        showOnlyVisited = filters.visitedOnly,
        isLoading = false,
        error = UiText.StringResource(R.string.error_load_catalog),
        catalogStatus = DataReadStatus.Unavailable,
        countriesStatus = DataReadStatus.Unavailable,
        statisticsStatus = DataReadStatus.Unavailable,
        visitedCodesStatus = DataReadStatus.Unavailable,
        regionsStatus = DataReadStatus.Unavailable,
    )

    private fun primaryError(
        countries: Snapshot<List<CountryListItem>>,
        statistics: Snapshot<CountryStatistics>,
        visitedCodes: Snapshot<Set<String>>,
        regions: Snapshot<List<String>>,
        isDismissed: Boolean,
    ): UiText? {
        if (isDismissed) {
            return null
        }
        return countries.messageOrNull()
            ?: statistics.messageOrNull()
            ?: visitedCodes.messageOrNull()
            ?: regions.messageOrNull()
    }

    private data class FilterSnapshot(
        val query: String,
        val debouncedQuery: String,
        val region: Region,
        val visitedOnly: Boolean,
        val isErrorDismissed: Boolean,
    )

    private sealed interface CatalogSnapshot {
        data object Unavailable : CatalogSnapshot

        data class Available(
            val countries: Snapshot<List<CountryListItem>>,
            val statistics: Snapshot<CountryStatistics>,
            val visitedCodes: Snapshot<Set<String>>,
            val regions: Snapshot<List<String>>,
        ) : CatalogSnapshot
    }

    private sealed interface Snapshot<out T> {
        data class Ready<T>(val value: T) : Snapshot<T>

        data class Unavailable(val message: UiText) : Snapshot<Nothing>
    }

    private fun Snapshot<*>.toStatus(): DataReadStatus = when (this) {
        is Snapshot.Ready -> DataReadStatus.Ready
        is Snapshot.Unavailable -> DataReadStatus.Unavailable
    }

    private fun Snapshot<*>.messageOrNull(): UiText? = (this as? Snapshot.Unavailable)?.message

    private fun <T> Flow<T>.asSnapshot(message: UiText): Flow<Snapshot<T>> = map<T, Snapshot<T>> { Snapshot.Ready(it) }
        .catch { emit(Snapshot.Unavailable(message)) }
}

private fun List<CountryListItem>.filterCanonical(region: Region, visitedOnly: Boolean): List<CountryListItem> =
    asSequence()
        .filter { country -> region == Region.ALL || Region.fromDatabaseValue(country.region) == region }
        .filter { country -> !visitedOnly || country.visited }
        .toList()

private fun WorldMapFailure.toUiText(): UiText = when (this) {
    WorldMapFailure.AssetReadFailed -> UiText.StringResource(R.string.error_load_map)
    WorldMapFailure.PathParseFailed -> UiText.StringResource(R.string.error_parse_map)
}
