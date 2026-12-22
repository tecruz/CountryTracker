@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.tecruz.countrytracker.features.countrylist.presentation

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.LandColor
import com.tecruz.countrytracker.core.designsystem.MapVisitedLight
import com.tecruz.countrytracker.core.designsystem.PrimaryGreen
import com.tecruz.countrytracker.core.designsystem.TopBarGradientEnd
import com.tecruz.countrytracker.core.designsystem.TopBarGradientStart
import com.tecruz.countrytracker.core.designsystem.actionOnBackground
import com.tecruz.countrytracker.core.designsystem.actionOnSurface
import com.tecruz.countrytracker.core.designsystem.errorOnErrorContainer
import com.tecruz.countrytracker.core.designsystem.graphicOnBackground
import com.tecruz.countrytracker.core.designsystem.graphicOnSurface
import com.tecruz.countrytracker.core.designsystem.preview.DevicePreviews
import com.tecruz.countrytracker.core.designsystem.preview.DeviceThemePreviews
import com.tecruz.countrytracker.core.designsystem.preview.ExcludeFromGeneratedCoverageReport
import com.tecruz.countrytracker.core.designsystem.preview.PreviewCountryListItems
import com.tecruz.countrytracker.core.designsystem.preview.PreviewWrapper
import com.tecruz.countrytracker.core.designsystem.preview.previewRegions
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.AppLinks
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.core.presentation.components.ReadFailureNotice
import com.tecruz.countrytracker.core.presentation.resolve
import com.tecruz.countrytracker.core.util.contentPadding
import com.tecruz.countrytracker.core.util.gridColumns
import com.tecruz.countrytracker.core.util.horizontalPadding
import com.tecruz.countrytracker.core.util.itemSpacing
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.FilterChips
import com.tecruz.countrytracker.features.countrylist.presentation.components.MapCountryList
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapCanvas
import com.tecruz.countrytracker.features.countrylist.presentation.model.TabItem
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferAction
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferHost
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem as CountryListItemModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CountryListRoot(onCountryClick: (String) -> Unit, modifier: Modifier = Modifier) {
    val viewModel: CountryListViewModel = koinViewModel()
    val transferViewModel: TravelTransferViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val mapState by viewModel.mapState.collectAsStateWithLifecycle()
    val transferState by transferViewModel.state.collectAsStateWithLifecycle()
    val transferAbandonedPickers by transferViewModel.abandonedPickers.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val errorDismissText = stringResource(R.string.error_dismiss)
    val privacyUnavailableText = stringResource(R.string.privacy_policy_unavailable)
    val copyLinkText = stringResource(R.string.copy_link)
    val stateErrorText = state.error?.resolve()
    val mapErrorText = mapState.error?.resolve()
    val canonicalDataReady = state.catalogStatus == DataReadStatus.Ready &&
        state.countriesStatus == DataReadStatus.Ready
    val transferEnabled = canonicalDataReady && !transferState.isTransferActive
    val startupResult = state.startupResult

    // Time to full display is reported only after a successful startup, so a
    // failed initial load can never be recorded as a fully drawn screen and
    // startup benchmarks measure the usable list instead of the splash. Without
    // this the platform falls back to time to initial display.
    ReportDrawnWhen { startupResult == CountryListStartupResult.Ready }

    // A preview or destructive confirmation is invalidated if canonical data is lost.
    LaunchedEffect(canonicalDataReady) {
        transferViewModel.onAction(TravelTransferAction.OnCanonicalReadinessChanged(canonicalDataReady))
    }

    // Handle events
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is CountryListEvent.NavigateToDetail -> onCountryClick(event.countryCode)
                is CountryListEvent.ShowSnackbar -> {
                    val message = event.message.resolve(context)
                    if (message.isNotEmpty()) {
                        snackbarHostState.showSnackbar(
                            message = message,
                            actionLabel = errorDismissText,
                        )
                    }
                }
            }
        }
    }

    // Show error snackbar when a read fails. Lifecycle collection stops with the screen.
    // A catalog failure already has a persistent recoverable notice in the content, so
    // repeating it in a transient snackbar would announce the same failure twice.
    LaunchedEffect(stateErrorText, state.catalogStatus) {
        if (stateErrorText != null && state.catalogStatus != DataReadStatus.Unavailable) {
            snackbarHostState.showSnackbar(
                message = stateErrorText,
                actionLabel = errorDismissText,
            )
        }
    }
    LaunchedEffect(mapErrorText) {
        if (mapErrorText != null) {
            snackbarHostState.showSnackbar(
                message = mapErrorText,
                actionLabel = errorDismissText,
            )
        }
    }

    CountryListScreen(
        state = state,
        onAction = viewModel::onAction,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        mapState = mapState,
        transferEnabled = transferEnabled,
        onExportClick = { transferViewModel.onAction(TravelTransferAction.OnExportRequested) },
        onImportClick = { transferViewModel.onAction(TravelTransferAction.OnImportRequested) },
        onPrivacyPolicyClick = {
            // A missing or blocked browser must not crash the app; offer the URL instead.
            val reportUnavailable = {
                scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = privacyUnavailableText,
                        actionLabel = copyLinkText,
                        withDismissAction = true,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText(copyLinkText, AppLinks.PRIVACY_POLICY))
                    }
                }
                Unit
            }
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, AppLinks.PRIVACY_POLICY.toUri()))
            } catch (_: ActivityNotFoundException) {
                reportUnavailable()
            } catch (_: SecurityException) {
                reportUnavailable()
            }
        },
    )

    TravelTransferHost(
        state = transferState,
        events = transferViewModel.events,
        onAction = transferViewModel::onAction,
        allCountries = state.allCountries,
        abandonedPickers = transferAbandonedPickers,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CountryListScreen(
    state: CountryListState,
    onAction: (CountryListAction) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState? = null,
    mapState: WorldMapState = WorldMapState(),
    transferEnabled: Boolean = false,
    onExportClick: () -> Unit = {},
    onImportClick: () -> Unit = {},
    onPrivacyPolicyClick: () -> Unit = {},
) {
    val windowSizeClass = LocalWindowSizeClass.current
    val hPadding = windowSizeClass.horizontalPadding()
    val cPadding = windowSizeClass.contentPadding()
    val iSpacing = windowSizeClass.itemSpacing()
    val scope = rememberCoroutineScope()
    var showTransferMenu by rememberSaveable { mutableStateOf(false) }
    val startupResult = state.startupResult

    // Tab state
    val tabItems = listOf(
        TabItem(
            title = stringResource(R.string.tab_countries),
            selectedIcon = Icons.AutoMirrored.Filled.List,
            unselectedIcon = Icons.AutoMirrored.Outlined.List,
        ),
        TabItem(
            title = stringResource(R.string.tab_map),
            selectedIcon = Icons.Filled.Map,
            unselectedIcon = Icons.Outlined.Map,
        ),
    )
    // Save the current tab index to survive process death
    val savedPageIndex = rememberSaveable { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(
        initialPage = savedPageIndex.intValue,
        pageCount = { tabItems.size },
    )
    // Update saved index when page changes
    LaunchedEffect(pagerState.currentPage) {
        savedPageIndex.intValue = pagerState.currentPage
    }

    Scaffold(
        modifier = modifier.imePadding(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                TopBarGradientStart,
                                PrimaryGreen,
                                TopBarGradientEnd,
                            ),
                        ),
                    ),
            ) {
                TopAppBar(
                    title = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.title_country_tracker),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 24.sp,
                                letterSpacing = 0.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { showTransferMenu = true },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = stringResource(R.string.transfer_more_options),
                                    tint = Color.White,
                                )
                            }
                            DropdownMenu(
                                expanded = showTransferMenu,
                                onDismissRequest = { showTransferMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.transfer_export)) },
                                    enabled = transferEnabled,
                                    onClick = {
                                        showTransferMenu = false
                                        onExportClick()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.transfer_import)) },
                                    enabled = transferEnabled,
                                    onClick = {
                                        showTransferMenu = false
                                        onImportClick()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.privacy_policy)) },
                                    // Always available: the policy link does not depend on
                                    // transfer readiness or catalog state.
                                    onClick = {
                                        showTransferMenu = false
                                        onPrivacyPolicyClick()
                                    },
                                )
                            }
                        }
                    },
                    // The activity owns the status-bar inset; the app bar only needs
                    // horizontal safe-drawing protection for cutouts and side bars.
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = Color.White,
                        actionIconContentColor = Color.White,
                    ),
                )
            }
        },
        snackbarHost = {
            if (snackbarHostState != null) {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    val colors = MaterialTheme.colorScheme
                    Snackbar(
                        snackbarData = data,
                        containerColor = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                        // The default action colour targets the standard inverse
                        // snackbar, not this error container.
                        actionColor = colors.errorOnErrorContainer,
                        actionContentColor = colors.errorOnErrorContainer,
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .background(MaterialTheme.colorScheme.background)
                // Startup marker for UiAutomator macrobenchmarks: exactly one of
                // "country_list_loading", "country_list_error" or "country_list_ready"
                // is present. Keep in sync with baselineprofile/.../TargetApp.kt.
                .testTag(startupResult.marker),
        ) {
            // Tab Row with enhanced styling using M3 Expressive PrimaryTabRow
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                PrimaryTabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.actionOnSurface,
                    indicator = {
                        TabRowDefaults.PrimaryIndicator(
                            // Keep PrimaryTabRow's default sizing: match the
                            // selected tab's content width.
                            modifier = Modifier.tabIndicatorOffset(
                                selectedTabIndex = pagerState.currentPage,
                                matchContentSize = true,
                            ),
                            width = Dp.Unspecified,
                            // Explicit so the rendered indicator is the role
                            // the contrast tests actually check.
                            color = MaterialTheme.colorScheme.graphicOnSurface,
                        )
                    },
                ) {
                    tabItems.forEachIndexed { index, tabItem ->
                        Tab(
                            selected = pagerState.currentPage == index,
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage(index)
                                }
                            },
                            text = {
                                Text(
                                    text = tabItem.title,
                                    fontWeight = if (pagerState.currentPage == index) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Medium
                                    },
                                    fontSize = 15.sp,
                                )
                            },
                            icon = {
                                Icon(
                                    imageVector = if (pagerState.currentPage == index) {
                                        tabItem.selectedIcon
                                    } else {
                                        tabItem.unselectedIcon
                                    },
                                    // Tabs already have text labels.
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            selectedContentColor = MaterialTheme.colorScheme.actionOnSurface,
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Pager content
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                if (state.catalogStatus == DataReadStatus.Unavailable) {
                    CatalogFailure(onAction = onAction, modifier = Modifier.fillMaxSize())
                } else {
                    when (page) {
                        0 -> ListTab(
                            state = state,
                            onAction = onAction,
                            contentPadding = cPadding,
                            itemSpacing = iSpacing,
                            gridColumns = windowSizeClass.gridColumns(),
                        )
                        1 -> MapTab(
                            state = state,
                            mapState = mapState,
                            onAction = onAction,
                            horizontalPadding = hPadding,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Map Tab - Shows world map, statistics, and an accessible country alternative.
 * Uses scrollable layout to handle landscape orientation properly.
 */
@Composable
private fun MapTab(
    state: CountryListState,
    mapState: WorldMapState,
    onAction: (CountryListAction) -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    // Visited codes are global, never derived from list filters.
    val visitedCountryCodes = state.visitedCountryCodes
    // Visits without drawable geometry cannot be highlighted on the map; the
    // legend says so instead of implying every visited country is visible.
    val mapOutlineCodes = remember(mapState.status, mapState.paths) {
        if (mapState.status == DataReadStatus.Ready) {
            mapState.paths.mapTo(mutableSetOf()) { it.code }
        } else {
            emptySet()
        }
    }
    val trackedWithoutOutline = if (mapState.status == DataReadStatus.Ready) {
        visitedCountryCodes.count { it !in mapOutlineCodes }
    } else {
        0
    }
    val scrollState = rememberScrollState()
    val retry = { onAction(CountryListAction.OnRetry) }
    var showCountryList by rememberSaveable { mutableStateOf(false) }
    val showListLabel = stringResource(R.string.map_show_country_list)
    val hideListLabel = stringResource(R.string.map_hide_country_list)
    // The state description reports the expanded/collapsed state, not the
    // action, so it is not announced twice with the button label.
    val expandedState = stringResource(
        if (showCountryList) R.string.map_country_list_expanded else R.string.map_country_list_collapsed,
    )
    val mapIsReady = mapState.status == DataReadStatus.Ready &&
        state.visitedCodesStatus == DataReadStatus.Ready

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(scrollState),
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // World Map in a card for elevation. Errors are not constrained to a
        // fixed aspect ratio so retry controls stay reachable at large text.
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            shape = RoundedCornerShape(20.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            when {
                state.visitedCodesStatus == DataReadStatus.Unavailable -> {
                    ReadFailureNotice(
                        message = UiText.StringResource(R.string.error_load_visited),
                        onRetry = retry,
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surface,
                    )
                }
                mapState.status == DataReadStatus.Unavailable -> {
                    ReadFailureNotice(
                        message = mapState.error ?: UiText.StringResource(R.string.error_load_map),
                        onRetry = retry,
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surface,
                    )
                }
                mapIsReady -> {
                    WorldMapCanvas(
                        visitedCountryCodes = visitedCountryCodes,
                        countryPaths = mapState.paths,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .padding(8.dp),
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator(color = MaterialTheme.colorScheme.graphicOnSurface)
                    }
                }
            }
        }

        // Localized legend plus the accessible alternative toggle. At large
        // font scales the two controls stack so neither is squeezed to zero.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 4.dp),
        ) {
            val stackControls = maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.5f
            val legend: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendItem(color = MapVisitedLight, label = stringResource(R.string.map_legend_visited))
                    LegendItem(color = LandColor, label = stringResource(R.string.map_legend_not_visited))
                }
            }
            // Kept out of the legend row: this notice is wider than both controls
            // together and would leave the toggle with zero width beside it.
            val missingOutlineNotice: @Composable () -> Unit = {
                if (trackedWithoutOutline > 0) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.map_visited_without_outline,
                            trackedWithoutOutline,
                            trackedWithoutOutline,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val toggle: @Composable () -> Unit = {
                TextButton(
                    onClick = { showCountryList = !showCountryList },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { stateDescription = expandedState },
                ) {
                    Text(
                        text = if (showCountryList) hideListLabel else showListLabel,
                        color = MaterialTheme.colorScheme.actionOnBackground,
                    )
                    Icon(
                        imageVector = if (showCountryList) {
                            Icons.Default.KeyboardArrowUp
                        } else {
                            Icons.Default.KeyboardArrowDown
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.actionOnBackground,
                    )
                }
            }
            if (stackControls) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    legend()
                    toggle()
                    missingOutlineNotice()
                }
            } else {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        legend()
                        toggle()
                    }
                    missingOutlineNotice()
                }
            }
        }

        if (showCountryList) {
            if (state.countriesStatus == DataReadStatus.Unavailable) {
                ReadFailureNotice(
                    message = UiText.StringResource(R.string.error_load_countries),
                    onRetry = retry,
                    modifier = Modifier.padding(horizontal = horizontalPadding),
                )
            } else {
                MapCountryList(
                    countries = state.allCountries,
                    visitedCountryCodes = visitedCountryCodes,
                    onCountryClick = { onAction(CountryListAction.OnCountryClick(it)) },
                    mappedCountryCodes = if (mapState.status == DataReadStatus.Ready) {
                        mapOutlineCodes
                    } else {
                        null
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Statistics are hidden when the read failed so a failure is not shown as zero visited.
        when {
            state.statisticsStatus == DataReadStatus.Unavailable -> {
                ReadFailureNotice(
                    message = UiText.StringResource(R.string.error_load_statistics),
                    onRetry = retry,
                    modifier = Modifier.padding(horizontal = horizontalPadding),
                )
            }
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator(color = MaterialTheme.colorScheme.graphicOnBackground)
                }
            }
            else -> {
                StatsCard(
                    visitedCount = state.visitedCount,
                    totalCount = state.totalCount,
                    percentage = state.percentage,
                    modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 12.dp),
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        ) {
            Text(
                text = stringResource(R.string.map_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 12.dp),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(color = color, shape = CircleShape)
                // The visited and land swatches are close to the screen
                // background, so the boundary carries the shape instead.
                .border(width = 1.dp, color = MaterialTheme.colorScheme.outline, shape = CircleShape),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

/**
 * List Tab - Shows search, filters, and country list
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListTab(
    state: CountryListState,
    onAction: (CountryListAction) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: Dp = 20.dp,
    itemSpacing: Dp = 12.dp,
    gridColumns: Int = 1,
) {
    // One scroll state for every layout: the standard and constrained areas and
    // every column count share it, so changing the window size or opening the
    // keyboard cannot reveal a different position.
    val gridState = rememberLazyGridState()
    val searchIndex = rememberCountrySearchIndex(state.allCountries)
    val visibleCountries = remember(
        searchIndex,
        state.debouncedSearchQuery,
        state.selectedRegion,
        state.showOnlyVisited,
        state.visitedCountryCodes,
    ) {
        searchIndex.filter(
            query = state.debouncedSearchQuery,
            region = state.selectedRegion,
            visitedOnly = state.showOnlyVisited,
            visitedCodes = state.visitedCountryCodes,
        )
    }

    // Reset only when the query or filters actually change. A new composition
    // (returning from detail, rotation, process restoration) restores the saved
    // country anchor instead of jumping to the first item; a window-size or
    // available-height change keeps the shared position.
    val filterKey = "${state.debouncedSearchQuery}|${state.selectedRegion.id}|${state.showOnlyVisited}"
    // The initial state is a loading placeholder with default filters, not the
    // restored selection. Comparing against it would reset the restored position
    // before the real filters arrive, so only an authoritative state can signal
    // a change, and the first one establishes the baseline.
    val filtersAreAuthoritative = state.catalogStatus == DataReadStatus.Ready && !state.isLoading

    // The header moves between the fixed layout and the lazy-list fallback when the
    // IME changes the available height. Movable content keeps the same composition
    // (and therefore the search field's focus) across that switch.
    val latestState by rememberUpdatedState(state)
    val latestOnAction by rememberUpdatedState(onAction)
    val latestItemSpacing by rememberUpdatedState(itemSpacing)
    val listHeader = remember {
        movableContentOf<Modifier> { headerModifier ->
            ListHeader(
                state = latestState,
                onAction = latestOnAction,
                itemSpacing = latestItemSpacing,
                modifier = headerModifier,
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Short landscape viewports, or a large font scale, can let the fixed
        // controls consume all available result space, so in those cases they
        // scroll as headers of the results list.
        val largeText = LocalDensity.current.fontScale >= 1.5f
        val constrained = maxHeight < 400.dp || largeText
        RestoreScrollPosition(
            gridState = gridState,
            visibleCountries = visibleCountries,
            filterKey = filterKey,
            filtersAreAuthoritative = filtersAreAuthoritative,
            includesHeader = constrained,
        )
        if (constrained) {
            ConstrainedCountryList(
                state = state,
                onAction = onAction,
                contentPadding = contentPadding,
                itemSpacing = itemSpacing,
                gridColumns = gridColumns,
                gridState = gridState,
                visibleCountries = visibleCountries,
                header = listHeader,
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.height(16.dp))

                listHeader(Modifier.padding(horizontal = contentPadding))

                Spacer(modifier = Modifier.height(itemSpacing))

                CountryResults(
                    state = state,
                    onAction = onAction,
                    contentPadding = contentPadding,
                    itemSpacing = itemSpacing,
                    gridColumns = gridColumns,
                    gridState = gridState,
                    visibleCountries = visibleCountries,
                )
            }
        }
    }
}

/**
 * Restores and tracks the results scroll position independently of the lazy
 * state.
 *
 * The saved anchor is country-relative (stable country code plus pixel offset,
 * or the header at the top), so it survives a recreation that switches between
 * the standard and constrained layouts, where the constrained grid has a
 * leading header item. While loading or non-authoritative content is shown the
 * lazy state may be clamped to the top; the pending restore is kept separately
 * and consumed exactly once when authoritative countries return. Only then does
 * tracking begin, so the clamped placeholder position can never overwrite it.
 */
@Composable
private fun RestoreScrollPosition(
    gridState: LazyGridState,
    visibleCountries: List<CountryListItemModel>,
    filterKey: String,
    filtersAreAuthoritative: Boolean,
    includesHeader: Boolean,
) {
    var anchorCode by rememberSaveable { mutableStateOf<String?>(null) }
    var anchorOffset by rememberSaveable { mutableIntStateOf(0) }
    var hasAnchor by rememberSaveable { mutableStateOf(false) }
    // A constrained grid can anchor on its leading header item, whose offset is
    // not country-relative. Keeping the kind explicit stops a header offset from
    // being applied to a country row (and vice versa) when the layout changes.
    var anchorIsHeader by rememberSaveable { mutableStateOf(false) }
    // Whether the saved anchor was recorded in a layout with the leading header.
    // This distinguishes the absolute top of the standard list (where showing
    // the header again is intended) from a first-country row that is exactly at
    // the viewport top in the constrained layout.
    var anchorIncludesHeader by rememberSaveable { mutableStateOf(false) }
    var lastFilterKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Plain remember: a new composition (including process recreation) must
    // restore once, while a layout change in the same composition re-translates
    // the anchor into the new item index.
    var restoredForLayout by remember { mutableStateOf<Boolean?>(null) }
    // Read at emission time: a loading placeholder may clamp the lazy state
    // before this effect's collector is cancelled, and that clamped position
    // must never replace the saved anchor.
    val latestAuthoritative by rememberUpdatedState(filtersAreAuthoritative)

    LaunchedEffect(filtersAreAuthoritative, filterKey, visibleCountries, includesHeader) {
        if (!filtersAreAuthoritative) {
            // Authoritative content disappeared (loading, unavailable data or a
            // same-layout placeholder). The anchor is kept, but the next
            // authoritative content must restore again even if the layout has
            // not changed since the previous restore.
            restoredForLayout = null
            return@LaunchedEffect
        }

        val previousFilterKey = lastFilterKey
        if (previousFilterKey == null) {
            lastFilterKey = filterKey
        } else if (previousFilterKey != filterKey) {
            lastFilterKey = filterKey
            // A genuine filter change discards the pending restore and starts
            // from the top; the next authoritative content must not bring back
            // a country that the new filter may not even contain.
            hasAnchor = false
            anchorCode = null
            anchorOffset = 0
            anchorIsHeader = false
            anchorIncludesHeader = false
            restoredForLayout = null
        }

        if (visibleCountries.isEmpty()) {
            restoredForLayout = null
            return@LaunchedEffect
        }

        if (restoredForLayout != includesHeader) {
            val anchorIndex = if (anchorIsHeader) {
                -1
            } else {
                anchorCode?.let { code ->
                    visibleCountries.indexOfFirst { it.code == code }
                } ?: -1
            }
            val targetIndex: Int
            val targetOffset: Int
            when {
                !hasAnchor -> {
                    targetIndex = 0
                    targetOffset = 0
                }
                anchorIsHeader -> {
                    // The header exists only in the constrained layout. In the
                    // standard layout its scroll offset must never be applied to
                    // the first country.
                    targetIndex = 0
                    targetOffset = if (includesHeader) anchorOffset else 0
                }
                anchorIndex >= 0 -> {
                    if (includesHeader) {
                        if (anchorIndex == 0 && anchorOffset == 0 && !anchorIncludesHeader) {
                            // Absolute top recorded without a header: keep the
                            // constrained header visible on return.
                            targetIndex = 0
                            targetOffset = 0
                        } else {
                            // A first-country anchor is still country-relative:
                            // shift past the header without touching its offset.
                            targetIndex = anchorIndex + 1
                            targetOffset = anchorOffset
                        }
                    } else {
                        targetIndex = anchorIndex
                        targetOffset = anchorOffset
                    }
                }
                else -> {
                    targetIndex = 0
                    targetOffset = 0
                }
            }
            gridState.requestScrollToItem(targetIndex, targetOffset)
            restoredForLayout = includesHeader
        }

        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                if (!latestAuthoritative) return@collect
                if (includesHeader && index == 0) {
                    anchorIsHeader = true
                    anchorCode = null
                } else {
                    val countryIndex = if (includesHeader) index - 1 else index
                    anchorIsHeader = false
                    anchorCode = visibleCountries.getOrNull(countryIndex)?.code
                }
                anchorIncludesHeader = includesHeader
                anchorOffset = offset
                hasAnchor = true
            }
    }
}

/**
 * Search and filter controls shared by the standard and constrained-height layouts.
 */
@Composable
private fun ListHeader(
    state: CountryListState,
    onAction: (CountryListAction) -> Unit,
    itemSpacing: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SearchBar(
            query = state.searchQuery,
            onQueryChange = { onAction(CountryListAction.OnSearchQueryChange(it)) },
        )

        Spacer(modifier = Modifier.height(itemSpacing))

        FilterChips(
            allRegions = state.allRegions,
            selectedRegion = state.selectedRegion,
            showOnlyVisited = state.showOnlyVisited,
            onToggleVisited = { onAction(CountryListAction.OnToggleShowOnlyVisited) },
            onRegionSelect = { onAction(CountryListAction.OnRegionSelect(it)) },
        )

        if (state.regionsStatus == DataReadStatus.Unavailable) {
            Spacer(modifier = Modifier.height(itemSpacing))
            ReadFailureNotice(
                message = UiText.StringResource(R.string.error_load_regions),
                onRetry = { onAction(CountryListAction.OnRetry) },
            )
        }
    }
}

/**
 * Standard-height results area. The Scaffold is the only owner of system bar
 * padding, so no navigation bar padding is added here.
 */
@Suppress("LongParameterList")
@Composable
private fun CountryResults(
    state: CountryListState,
    onAction: (CountryListAction) -> Unit,
    contentPadding: Dp,
    itemSpacing: Dp,
    gridColumns: Int,
    gridState: LazyGridState,
    visibleCountries: List<CountryListItemModel>,
) {
    when {
        state.isLoading -> LoadingResults(modifier = Modifier.fillMaxSize())

        state.countriesStatus == DataReadStatus.Unavailable ->
            CountriesReadFailure(onAction = onAction, modifier = Modifier.fillMaxSize())

        visibleCountries.isEmpty() -> EmptyResults(modifier = Modifier.fillMaxSize())

        else -> {
            val listContentPadding = PaddingValues(
                start = contentPadding,
                end = contentPadding,
                top = 8.dp,
                bottom = 8.dp,
            )

            // One lazy layout type for every column count, sharing the scroll state
            // with the constrained layout below.
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(if (gridColumns > 1) "country_grid" else "country_list"),
                contentPadding = listContentPadding,
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            ) {
                gridItemsIndexed(
                    items = visibleCountries,
                    key = { _, country -> country.code },
                ) { index, country ->
                    AnimatedCountryEntry(
                        index = index,
                        country = country,
                        onAction = onAction,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

/**
 * Short-height (or large-text) layout: controls and results share one lazy
 * scrolling container so the results remain reachable.
 *
 * A single lazy layout type is used for every column count on purpose: the
 * header is movable content, and swapping the lazy layout under it while it is
 * scrolled deactivates its nodes mid-measure (a Compose crash).
 * The parameter list mirrors the lazy grid inputs plus the shared movable header.
 */
@Suppress("LongParameterList")
@Composable
private fun ConstrainedCountryList(
    state: CountryListState,
    onAction: (CountryListAction) -> Unit,
    contentPadding: Dp,
    itemSpacing: Dp,
    gridColumns: Int,
    gridState: LazyGridState,
    visibleCountries: List<CountryListItemModel>,
    header: @Composable (Modifier) -> Unit,
) {
    val constrainedPadding = PaddingValues(
        start = contentPadding,
        end = contentPadding,
        top = 8.dp,
        bottom = 8.dp,
    )

    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .testTag(if (gridColumns > 1) "country_grid" else "country_list"),
        contentPadding = constrainedPadding,
        verticalArrangement = Arrangement.spacedBy(itemSpacing),
        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            header(Modifier)
        }
        constrainedGridItems(state = state, onAction = onAction, visibleCountries = visibleCountries)
    }
}

private fun LazyGridScope.constrainedGridItems(
    state: CountryListState,
    onAction: (CountryListAction) -> Unit,
    visibleCountries: List<CountryListItemModel>,
) {
    when {
        state.isLoading ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                LoadingResults(modifier = Modifier.fillMaxWidth().height(120.dp))
            }

        state.countriesStatus == DataReadStatus.Unavailable ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                CountriesReadFailure(onAction = onAction, modifier = Modifier.fillMaxWidth())
            }

        visibleCountries.isEmpty() ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyResults(modifier = Modifier.fillMaxWidth().height(120.dp))
            }

        else -> gridItemsIndexed(
            items = visibleCountries,
            key = { _, country -> country.code },
        ) { index, country ->
            AnimatedCountryEntry(
                index = index,
                country = country,
                onAction = onAction,
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun AnimatedCountryEntry(
    index: Int,
    country: CountryListItemModel,
    onAction: (CountryListAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = true,
        enter = slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = tween(
                durationMillis = 500,
                delayMillis = index * 50,
            ),
        ) + fadeIn(
            animationSpec = tween(
                durationMillis = 500,
                delayMillis = index * 50,
            ),
        ),
    ) {
        CountryListItem(
            country = country,
            onClick = { onAction(CountryListAction.OnCountryClick(country.code)) },
            modifier = modifier,
        )
    }
}

@Composable
private fun LoadingResults(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        LoadingIndicator(color = MaterialTheme.colorScheme.graphicOnBackground)
    }
}

@Composable
private fun EmptyResults(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.no_countries_found),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun CatalogFailure(onAction: (CountryListAction) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        ReadFailureNotice(
            message = UiText.StringResource(R.string.error_load_catalog),
            onRetry = { onAction(CountryListAction.OnRetry) },
        )
    }
}

@Composable
private fun CountriesReadFailure(onAction: (CountryListAction) -> Unit, modifier: Modifier = Modifier) {
    ReadFailureNotice(
        message = UiText.StringResource(R.string.error_load_countries),
        onRetry = { onAction(CountryListAction.OnRetry) },
        modifier = modifier,
    )
}

// region Previews

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun StatsCardPreview() {
    PreviewWrapper {
        StatsCard(
            visitedCount = 42,
            totalCount = 195,
            percentage = 22,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun SearchBarPreview() {
    PreviewWrapper {
        Column(modifier = Modifier.padding(16.dp)) {
            SearchBar(query = "", onQueryChange = {})
            Spacer(modifier = Modifier.height(8.dp))
            SearchBar(query = "Japan", onQueryChange = {})
        }
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun FilterChipsPreview() {
    PreviewWrapper {
        FilterChips(
            allRegions = listOf(
                Region.AFRICA,
                Region.ASIA,
                Region.EUROPE,
                Region.NORTH_AMERICA,
                Region.SOUTH_AMERICA,
                Region.OCEANIA,
            ),
            selectedRegion = Region.EUROPE,
            showOnlyVisited = false,
            onToggleVisited = {},
            onRegionSelect = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun CountryListItemVisitedPreview() {
    PreviewWrapper {
        CountryListItem(
            country = PreviewCountryListItems.visited,
            onClick = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DevicePreviews
@Composable
private fun CountryListItemUnvisitedPreview() {
    PreviewWrapper {
        CountryListItem(
            country = PreviewCountryListItems.unvisited,
            onClick = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryListScreenPopulatedPreview() {
    PreviewWrapper {
        CountryListScreen(state = previewListState(), onAction = {})
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryListScreenActiveSearchPreview() {
    PreviewWrapper {
        CountryListScreen(
            state = previewListState(
                countries = listOf(PreviewCountryListItems.visited),
                searchQuery = "Ja",
                selectedRegion = Region.ASIA,
                showOnlyVisited = true,
            ),
            onAction = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryListScreenEmptyFilterPreview() {
    PreviewWrapper {
        CountryListScreen(
            state = previewListState(countries = emptyList(), searchQuery = "Atlantis"),
            onAction = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryListScreenLoadingPreview() {
    PreviewWrapper {
        CountryListScreen(state = CountryListState(isLoading = true), onAction = {})
    }
}

@ExcludeFromGeneratedCoverageReport
@DeviceThemePreviews
@Composable
private fun CountryListScreenReadFailurePreview() {
    PreviewWrapper {
        CountryListScreen(
            state = previewListState(countriesStatus = DataReadStatus.Unavailable),
            onAction = {},
        )
    }
}

@ExcludeFromGeneratedCoverageReport
@Preview(name = "Phone landscape", widthDp = 640, heightDp = 360, showBackground = true)
@Composable
private fun CountryListScreenShortLandscapePreview() {
    PreviewWrapper {
        CountryListScreen(
            state = previewListState(
                // Repeated items get distinct codes (and names) so lazy-grid keys stay unique.
                countries = PreviewCountryListItems.all + PreviewCountryListItems.all.map {
                    it.copy(code = "${it.code}_2", name = "${it.name} (2)")
                },
            ),
            onAction = {},
        )
    }
}

private fun previewListState(
    countries: List<CountryListItemModel> = PreviewCountryListItems.all,
    searchQuery: String = "",
    selectedRegion: Region = Region.ALL,
    showOnlyVisited: Boolean = false,
    isLoading: Boolean = false,
    countriesStatus: DataReadStatus = DataReadStatus.Ready,
): CountryListState {
    val visitedCount = countries.count { it.visited }
    return CountryListState(
        countries = countries,
        allCountries = countries,
        visitedCountryCodes = countries.filter { it.visited }.map { it.code }.toSet(),
        visitedCount = visitedCount,
        totalCount = countries.size,
        percentage = if (countries.isEmpty()) 0 else visitedCount * 100 / countries.size,
        selectedRegion = selectedRegion,
        searchQuery = searchQuery,
        debouncedSearchQuery = searchQuery,
        showOnlyVisited = showOnlyVisited,
        isLoading = isLoading,
        allRegions = previewRegions,
        countriesStatus = countriesStatus,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )
}

// endregion
