package io.github.painter99.wswolomouc.update

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val Context.updateDataStore by preferencesDataStore(name = "wsw_update")

/**
 * Pure dotted-version comparison ("0.1.0" vs "v0.1.1"). Non-numeric segments
 * count as 0; a shorter version is padded with zeros ("0.2" == "0.2.0").
 * A leading "v" (GitHub tag convention) is ignored.
 */
object AppVersion {

    fun isNewer(current: String, candidate: String?): Boolean {
        if (candidate.isNullOrBlank()) return false
        val a = parse(current)
        val b = parse(candidate)
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (y != x) return y > x
        }
        return false
    }

    private fun parse(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .split('.')
            // Strict segment rule (R1 finding #5): a segment counts ONLY when
            // it is fully numeric — "2garbage" is 0, never 2.
            .map { segment -> segment.toIntOrNull() ?: 0 }
}

/** Minimal extraction of "tag_name" from the GitHub releases/latest JSON. */
object ReleaseJson {

    fun tagName(raw: String): String? =
        Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.get(1)
}

/** Persistent state of the update check (last run + discovered version). */
interface UpdateStore {
    suspend fun lastCheckAtMs(): Long
    suspend fun setLastCheckAtMs(ms: Long)
    suspend fun availableVersion(): String?
    suspend fun setAvailableVersion(version: String?)
}

/** DataStore-backed [UpdateStore] — survives process death like the rate limiter. */
@Singleton
class DataStoreUpdateStore @Inject constructor(
    @ApplicationContext private val context: Context
) : UpdateStore {

    override suspend fun lastCheckAtMs(): Long = try {
        context.updateDataStore.data.first()[KEY_LAST_CHECK] ?: 0L
    } catch (e: Exception) {
        0L // defense in depth: a broken store only re-enables the check
    }

    override suspend fun setLastCheckAtMs(ms: Long) {
        try {
            context.updateDataStore.edit { it[KEY_LAST_CHECK] = ms }
        } catch (e: Exception) {
            // update state is best-effort; never break the caller
        }
    }

    override suspend fun availableVersion(): String? =
        // R2 finding #1: read failures PROPAGATE so the UI can distinguish
        // "no update" from "store unreadable" and keep its last banner.
        context.updateDataStore.data.first()[KEY_AVAILABLE]

    override suspend fun setAvailableVersion(version: String?) {
        try {
            context.updateDataStore.edit { prefs ->
                if (version == null) prefs.remove(KEY_AVAILABLE)
                else prefs[KEY_AVAILABLE] = version
            }
        } catch (e: Exception) {
            // write failures stay best-effort: the next daily check rewrites it
        }
    }

    private companion object {
        val KEY_LAST_CHECK = longPreferencesKey("upd_last_check_ms")
        val KEY_AVAILABLE = stringPreferencesKey("upd_available_version")
    }
}

/**
 * Daily update check against the GitHub releases of this repo
 * (Pavel 29. 11. 2026, active from v0.1.1).
 *
 * Runs inside the periodic WorkManager sync; network or parse failures are
 * SILENT — the update check must never break the weather sync (F1.4
 * defense-in-depth style). At most one request per [CHECK_INTERVAL_MS].
 * No credentials, no telemetry: one public GET to api.github.com.
 *
 * Known limitation (R2 finding #2, accepted 29. 11. 2026): the result is
 * read by the UI at startup and after weather refreshes, not observed as a
 * flow — a release discovered while the screen stays open appears at the
 * next refresh or app start.
 */
class UpdateChecker @Inject constructor(
    private val client: OkHttpClient,
    private val currentVersion: String,
    private val store: UpdateStore,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /** In-process guard: overlapping workers must not double-fetch (R1 finding #2). */
    private val mutex = Mutex()

    /** In-memory floor for the throttle — covers DataStore persistence failures. */
    @Volatile
    private var lastCheckInMemoryMs = 0L

    /**
     * Runs the check when due and persists the result. Returns the newer
     * version tag when one is available, null otherwise. EVERY returned tag
     * (fresh or persisted) is validated against the installed version
     * (R2 finding #4) — a throttled or failed check can never advertise a
     * tag the running app already satisfies.
     */
    suspend fun checkIfNeeded(url: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = clock()
            val lastCheck = maxOf(store.lastCheckAtMs(), lastCheckInMemoryMs)
            if (now - lastCheck < CHECK_INTERVAL_MS) {
                return@withLock validated(store.availableVersion())
            }
            lastCheckInMemoryMs = now
            store.setLastCheckAtMs(now)
            val latest = try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "WSW-Olomouc-update-check")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null
                    else response.body?.string()?.let { ReleaseJson.tagName(it) }
                }
            } catch (e: Exception) {
                null
            }
            when {
                latest == null -> validated(store.availableVersion())
                AppVersion.isNewer(currentVersion, latest) -> {
                    store.setAvailableVersion(latest)
                    latest
                }
                else -> {
                    store.setAvailableVersion(null)
                    null
                }
            }
        }
    }

    private fun validated(tag: String?): String? =
        tag?.takeIf { AppVersion.isNewer(currentVersion, it) }

    /** Last persisted result of a check (the UI banner reads this). */
    suspend fun availableVersion(): String? = validated(store.availableVersion())

    companion object {
        /** At most one GitHub request per day. */
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}
