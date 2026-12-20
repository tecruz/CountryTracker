# UX audit and visual proposal — Issue #132

Review and improve the visual experience of the main user flows.

- **Issue:** [#132](https://github.com/tecruz/countrytracker/issues/132) (repository reference; no remote link is assumed)
- **Baseline revision:** `734e161314c1530898483219d68af71e3610c175`
- **Refreshed:** 2026-12-17 against `70528e2`. See the refresh table below; the original review is kept as history.
- **Status:** Partial implementation delivered. Broader visual work is **pending owner review**.
- **Screens and components reviewed:** `CountryListScreen` (list/grid, map, search, filters, statistics), `CountryDetailScreen` (hero, visit status, rating, notes, date picker), `NotesDialog`, `UnvisitedConfirmationDialog`, `SearchBar`, `FilterChips`, `CountryListItem`, `StatsCard`, `WorldMapCanvas`, `ReadFailureNotice`, `Theme.kt`, `Color.kt`, `MainActivity`, `AndroidManifest.xml` and the preview infrastructure.

## Methodology

This is a **source review** of the current implementation, cross-checked against the existing Robolectric and instrumented test suite. Findings are classified as:

- **Confirmed implementation finding** — visible directly in source, reproducible without a device.
- **Visual risk requiring device verification** — likely from the code, but only a screenshot or a running device can establish contrast, clipping or obscuring.

No device screenshots were captured in this environment (no emulator is available); the owner-approved Roborazzi regression goldens listed below are host-rendered comparisons, not device screenshots. Inferred visual problems are **not** presented as observed evidence. Screenshot slots without an approved golden remain placeholders, not fabricated images.

## Prioritized findings (original review at `734e161`)

Priorities describe user impact, not authorization to implement the whole backlog.

| Priority | Flow | Current implementation / problem | Class | Proposed improvement |
|---|---|---|---|---|
| P0 | Cross-screen | `Theme.kt` mutates the deprecated `window.statusBarColor`; `MainActivity` fixes the status bar to the green brand color and the navigation bar to a permanently light style | Confirmed | Single edge-to-edge configuration with automatic icon contrast and a themed backing surface |
| P0 | Search/filter | `CountryListScreen` combines `WindowInsets.safeDrawing` with extra navigation-bar padding on the list and map | Confirmed | One inset owner; Scaffold padding is consumed and the list no longer adds navigation-bar padding |
| P0 | Notes | `NotesDialog` has a fixed 150dp minimum editor height and five minimum lines, leaving little room in landscape with the IME open | Confirmed | Responsive editor height, scrollable dialog content and IME padding |
| P0 | Remove visit | Confirmation exists, but the destructive action is the generic “Remove”, and the dialog forces a fixed `Surface` container that can conflict with dark theme | Confirmed | Explicit “Remove visit” action, irreversible-data warning and the themed Material 3 dialog surface |
| P1 | Search/filter | Search and filter surfaces are hardcoded white, bypassing dynamic/dark theme roles | Confirmed | Semantic Material color roles |
| P1 | Search/filter | Filter changes scroll the list state to the top but not the grid state | Confirmed | Align compact and grid behavior after approval |
| P1 | Map | Fixed map palette, white card, empty `map_hint` and no visible legend | Confirmed | Evaluate a visited/unvisited legend and an accessible palette |
| P1 | Record visit | Large decorative hero card and fixed-size content can push the primary action below the fold | Visual risk | Review content hierarchy and adaptive hero sizing |
| P1 | Rating | Filled and outlined stars share the same yellow tint; fixed 48dp targets across layouts | Visual risk | Improve selected-state distinction and accessibility semantics |
| P1 | Notes | Draft uses `remember`, so a configuration change discards unsaved text | Confirmed | Preserve the draft with `rememberSaveable` |
| P1 | Detail errors | The null-country branch returns a loading indicator before rendering the snackbar host | Confirmed | Design a recoverable error state |
| P2 | Cross-screen | Typography, spacing, elevation, gradients and corner radii are frequently specified locally | Confirmed | Consolidate usage around existing design-system primitives |

## Refresh 2026-12-17 (review at `70528e2`)

Each original finding is re-checked against the current source and tests. No device screenshots were available, so "needs device" means the code is in place but visual/accessibility evidence is still missing.

| Original finding | Status now | Evidence | Remaining |
|---|---|---|---|
| P0 deprecated status bar mutation | **Implemented** | `MainActivity` calls `enableEdgeToEdge()`; no `statusBarColor` assignment remains | Device screenshot |
| P0 duplicated insets | **Implemented** | Scaffold is the single inset owner and screens call `consumeWindowInsets` | Device check |
| P0 notes dialog height with IME | **Implemented** | Editor lines derive from available height; content scrolls; `safeDrawing` includes the IME | Real keyboard at 200% in EN and pt-PT |
| P0 remove-visit action and surface | **Implemented** | Explicit "Remove visit" confirmation with loss warning on a themed surface | Device check |
| P1 hardcoded white search/filter surfaces | **Implemented** | Components use `MaterialTheme.colorScheme` roles; contrast tests cover the pairs | Dynamic-theme device check |
| P1 grid not reset on filter change | **Implemented** (#219) | The filter effect resets only the active layout, and only on a real filter change | - |
| P1 map palette, hint, legend | **Implemented (partial)** | Localized hint and legend; map card uses a surface role; visited countries get outline and hatching | Palette stays intentionally branded; verify on device |
| P1 hero pushes the primary action | **Outstanding** | `HeroCard` keeps a 240dp minimum plus a 300dp pulse | Landscape/large-font device review |
| P1 rating selected-state distinction | **Needs device** | Theme-aware star tints and 48dp targets | Visual check |
| P1 notes draft lost on recreation | **Implemented** | `rememberSaveable` plus a hoisted session draft | - |
| P1 detail error branch | **Implemented** | Explicit NotFound/Unavailable states with Retry and Back | - |
| P2 locally specified typography/spacing | **Outstanding** | Partially consolidated | Owner priorities |

New observations since the original audit:

- The detail top bar still fixes white content on `PrimaryGreen` (4.71:1 for normal text). It passes, but it bypasses the theme role pattern used elsewhere.
- The approved screenshot goldens now cover list compact/expanded/dark, detail visited/unvisited, the real world map, the notes dialog in short landscape, the import preview and the Replace confirmation.

## Implemented in this change set

These low-risk, clearly-required fixes were authorized by the current request:

1. Deprecated status bar mutation removed; edge-to-edge uses automatic system bar styles with a themed status-bar backing surface.
2. Inset ownership corrected on the list and detail screens; Scaffold padding is consumed; IME padding is applied at the list scaffold boundary.
3. Search keyboard action dismisses the IME while keeping the query and filtered results.
4. Notes editing uses a responsive, scrollable, IME-aware dialog and the draft survives recreation. A focused instrumented test covers editing in a constrained viewport; reachability with a real IME open still requires device validation.
5. Visit removal now says what is lost, uses an explicit “Remove visit” action and the themed dialog surface.
6. Preview size classes derive from the actual preview dimensions.
7. Regression tests added/updated for the changes above.

Everything else in the table is deferred until the owner approves the proposal.

## Visual proposal

Reuse the existing infrastructure rather than introducing a new theme or component library.

| Area | Proposed convention |
|---|---|
| Typography | `MaterialTheme.typography.titleLarge` for screen titles, `titleMedium` for card headings, `bodyLarge`/`bodyMedium` for content and `labelLarge` for actions |
| Spacing | Reuse `horizontalPadding()`, `contentPadding()` and `itemSpacing()` from `WindowSizeClassExt.kt` |
| Colors | Prefer `MaterialTheme.colorScheme` roles with matching foreground/background pairs; retain dynamic color support |
| Cards | Reuse `ResponsiveCard` where appropriate; standardize elevation, padding and corner treatments |
| Navigation | Preserve Countries/Map tabs, pager interaction, detail back navigation and saved tab state |
| Adaptive layout | Preserve one, two and three country columns for compact, medium and expanded widths |
| Touch targets | Use the existing `minTouchTarget()` values of 48/52/56dp |
| Empty states | Distinguish an empty filtered result from unavailable data; propose a clear-filter action |
| Loading | Retain Expressive loading indicators and avoid unnecessary layout movement |
| Errors | Preserve `ReadFailureNotice`, retry actions and snackbars; propose an explicit detail load-failure state |
| Destructive actions | Explain the consequence before dispatch, provide Cancel and an explicit destructive action |
| Accessibility | Review contrast, selected states, font scaling, screen-reader descriptions and non-color indicators |

## Screenshot and comparison matrix

Screenshots must use equivalent data, viewport, theme, font scale and navigation mode. Capture the baseline from the recorded pre-change revision. Entries still marked `Pending capture` are placeholders; approved entries name the exact golden they are backed by.

Since the original audit, nine owner-approved Roborazzi goldens were added (`app/src/test/screenshots/`): list compact light, list compact dark, list expanded, detail visited, detail unvisited, the real world map, the notes dialog in short landscape, the import preview and the Replace confirmation. The remaining adaptive, error and removal entries are still pending.

| Screenshot ID | Scenario | Before | After |
|---|---|---|---|
| UX-01 | Countries list, compact, light | Pending capture | Approved: `country_list_compact.png` (expanded: `country_list_expanded.png`) |
| UX-02 | Active search, filters and open IME | Pending capture | Pending capture |
| UX-03 | No matching countries | Pending capture | Pending approval |
| UX-04 | Map with visited countries and statistics | Pending capture | Approved: `world_map_visited.png` (statistics pending) |
| UX-05 | Unvisited detail and date picker | Pending capture | Approved: `country_detail_unvisited.png` (date picker pending) |
| UX-06 | Visited detail with rating and notes | Pending capture | Approved: `country_detail_visited.png` |
| UX-07 | Edit notes, landscape and open IME | Pending capture | Approved: `notes_dialog_short_landscape.png` (open IME pending) |
| UX-08 | Remove-visit confirmation | Pending capture | Pending capture |
| UX-09 | Loading and error states | Pending capture | Pending approval |
| UX-10 | Medium and expanded layouts | Pending capture | Pending capture |
| UX-11 | Dark and dynamic themes | Pending capture | Partially approved: `country_list_compact_dark.png` |
| UX-12 | Import preview | Pending capture | Approved: `import_preview.png` |
| UX-13 | Replace confirmation | Pending capture | Approved: `confirm_replace.png` |

### Priority improvement records

| Improvement | Current behavior | Expected change | Acceptance condition | Evidence |
|---|---|---|---|---|
| Edge-to-edge ownership | Deprecated status bar color mutation and conflicting bar configuration | One activity-level edge-to-edge configuration; screens own remaining insets | No `statusBarColor` or fixed system bar style remains; no content under bars | Code review complete; device screenshots pending |
| Inset duplication | Scaffold and list/map each add navigation-bar padding | Scaffold is the single inset owner; padding is consumed | Bottom content is reachable without double spacing | Unit/instrumented coverage pending device |
| Notes with IME | Fixed editor height | Responsive height, scrollable content, IME-aware dialog | Title, counter, Save and Cancel reachable with keyboard open | Focused instrumented test added; real-IME device validation pending |
| Remove visit | Generic “Remove” and fixed surface | Explicit warning and action, themed surface | Warning names date, notes, rating and irreversibility; exactly one action on confirm | Tests added |
| Search IME action | Default keyboard action | Search action clears focus and keeps results | Query and filtered results remain after dismissal | Test added |
| Preview size classes | Always 360×640dp | Derived from actual preview configuration | Medium/expanded previews exercise their own logic | Code review |

## Approval gate

- [ ] Baseline screenshots attached.
- [ ] Audit reviewed and approved by owner.
- [ ] Visual proposal reviewed and approved by owner.
- [ ] Broader visual priorities agreed.
- [ ] Before/after comparisons reviewed.
- [ ] Device validation completed.

The technical fixes listed under “Implemented in this change set” are a separate, limited implementation authorized by the current request; they do not constitute approval of the broader proposal.
