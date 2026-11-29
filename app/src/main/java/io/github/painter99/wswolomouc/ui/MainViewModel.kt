package io.github.painter99.wswolomouc.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.painter99.wswolomouc.BuildConfig
import io.github.painter99.wswolomouc.Sources
import io.github.painter99.wswolomouc.data.WeatherRepository
import io.github.painter99.wswolomouc.ui.Trend
import io.github.painter99.wswolomouc.ui.TrendItem
import io.github.painter99.wswolomouc.update.AppVersion
import io.github.painter99.wswolomouc.update.UpdateStore
import javax.inject.Inject
import kotlin.math.ceil
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Main screen ViewModel (M1.5). Cache-first start (NF3): the initial
 * [refresh] call fetches with the repository's fallback + rate limit
 * (F1.4/F1.5) and maps the snapshot to UI state.
 */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: WeatherRepository,
    private val themeStore: ThemeStore,
    private val updateStore: UpdateStore,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState(isLoading = true))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    /** Persisted theme preference (round 2) — collected in the UI. */
    val themeMode: Flow<ThemeMode> = themeStore.mode

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { themeStore.set(mode) }
    }

    init {
        viewModelScope.launch {
            // Cache-first (NF3; round 6): show the last known values
            // IMMEDIATELY — the startup spinner must never wait for the
            // network (10 s timeouts made the app look frozen).
            val cached = repository.latestFromCache()
            val now0 = clock()
            // Update banner (Pavel 29. 11. 2026): the check itself runs in the
            // periodic sync worker; the UI only surfaces the persisted result,
            // revalidated against the INSTALLED version (R1 finding #4) so a
            // tag cannot outlive its own update.
            val available = validatedAvailable()
            // Round 7 fix (Pavel 23. 9.): when the newest cached measurement
            // is fresher than the rate limit, do NOT touch the network on
            // startup — opening the app must not burn the 10-min manual
            // refresh budget (the "limit za 10 min" right after opening).
            val newestCachedAt = cached.values.maxOfOrNull { it.measuredAtMs } ?: 0L
            val willRefresh = now0 - newestCachedAt >= Sources.FETCH_RATE_LIMIT_MS
            // ONE atomic assignment (isRefreshing included) — otherwise
            // awaiters could observe the cache-first state between it and
            // the refresh and read a half-final state (CI run #86).
            _uiState.value = (if (cached.isNotEmpty()) {
                val freshness = if (
                    cached.values.all {
                        now0 - it.measuredAtMs <= Sources.STALE_THRESHOLD_MIN * 60_000
                    }
                ) {
                    WeatherRepository.Freshness.FRESH
                } else {
                    WeatherRepository.Freshness.STALE
                }
                val snapshot =
                    WeatherRepository.Snapshot(freshness = freshness, measurements = cached)
                // M1.7c (Pavel 25. 9.): trends must come from the cache too —
                // with a fresh cache the startup refresh never runs (round 7),
                // so without this the trend row appeared only after pressing
                // "Aktualizovat".
                MainUiStateMapper.from(snapshot, now0)
                    .copy(trends = trendItems(snapshot, now0), updateAvailable = available)
            } else {
                // First launch, nothing cached: placeholders, no spinner.
                MainUiState(
                    isLoading = false,
                    primary = MainUiStateMapper.placeholder(Sources.STATION_INFOPOCASI),
                    secondary = MainUiStateMapper.placeholder(Sources.STATION_CHMU),
                    updateAvailable = available
                )
            }).copy(isRefreshing = willRefresh)
            if (willRefresh) {
                refreshInFlight = true
                viewModelScope.launch {
                    try {
                        doRefresh()
                    } finally {
                        refreshInFlight = false
                    }
                }
            }
        }
    }

    private var refreshInFlight = false

    /** Manual/button refresh — single-flight (round 7, merge run #88). */
    fun refresh() {
        if (refreshInFlight) return
        refreshInFlight = true
        viewModelScope.launch {
            try {
                doRefresh()
            } finally {
                refreshInFlight = false
            }
        }
    }

    /** The refresh body (shared by manual refresh and the startup refresh). */
    private suspend fun doRefresh() {
        run {
            _uiState.value = _uiState.value.copy(isRefreshing = true, rateLimitMessage = null)
            val snapshot = repository.refresh()
            val nowMs = clock()
            val rateLimitMessage = if (snapshot.skippedByRateLimit) {
                snapshot.nextRefreshAllowedAtMs
                    ?.takeIf { it > nowMs }
                    ?.let {
                        val minutes = ceil((it - nowMs) / 60_000.0).toInt()
                        // 24. 9. 2026: the tap was SKIPPED — the text must not
                        // read like a completed update. The data age is NOT
                        // part of this message anymore (the station cards
                        // right above already show it); only the wait time.
                        "Aktualizace přeskočena – ruční aktualizace za $minutes min"
                    }
            } else {
                null
            }
            _uiState.value = MainUiStateMapper.from(snapshot, nowMs).copy(
                isRefreshing = false,
                rateLimitMessage = rateLimitMessage,
                trends = trendItems(snapshot, nowMs),
                // R1 finding #1: weather updates must never erase the banner.
                updateAvailable = validatedAvailable()
            )
        }
    }

    /**
     * Persisted update-check result, revalidated against the installed
     * version (R1 finding #4): a tag that is not newer than the running app
     * (e.g. after the user installed the advertised release) never shows.
     * R2 finding #1: a store READ failure keeps the current banner — only a
     * successful read may clear it.
     */
    private suspend fun validatedAvailable(): String? = try {
        updateStore.availableVersion()
            ?.takeIf { AppVersion.isNewer(BuildConfig.VERSION_NAME, it) }
    } catch (t: Throwable) {
        _uiState.value.updateAvailable
    }

    /** Trend arrows for the primary station (1 h / 3 h / 6 h, Pavel 23. 9.). */
    private suspend fun trendItems(
        snapshot: WeatherRepository.Snapshot,
        nowMs: Long
    ): List<TrendItem> {
        val primary = snapshot.measurements[Sources.STATION_INFOPOCASI] ?: return emptyList()
        val current = primary.temperatureC ?: return emptyList()
        return Trend.APP_WINDOWS_MS.map { (windowMs, label) ->
            TrendItem(
                label,
                Trend.compute(
                    current,
                    repository.pastTemperature(primary.station, nowMs - windowMs)
                )
            )
        }.filter { it.direction != null } // windows without history stay hidden (round 2)
    }
}
