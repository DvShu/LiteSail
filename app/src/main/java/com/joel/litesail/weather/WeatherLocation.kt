package com.joel.litesail.weather

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import java.util.concurrent.Executor

private const val MAX_CACHED_LOCATION_AGE_MS = 5 * 60_000L
private const val LOCATION_TIMEOUT_MS = 15_000L

// The caller checks location permission and supplies its main-thread executor.
@SuppressLint("MissingPermission")
internal fun requestWeatherLocation(
    manager: LocationManager,
    mainExecutor: Executor,
    signal: CancellationSignal,
    onResult: (Location?) -> Unit
) {
    val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .filter(manager::isProviderEnabled)
    val cached = (providers + LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        .filter { it.elapsedRealtimeAgeMillis in 0L..MAX_CACHED_LOCATION_AGE_MS }
        .maxByOrNull { it.elapsedRealtimeNanos }
    if (cached != null || providers.isEmpty()) {
        onResult(cached)
        return
    }

    val attempts = providers.associateWith { CancellationSignal() }
    signal.setOnCancelListener { attempts.values.forEach(CancellationSignal::cancel) }
    var remaining = attempts.size
    var completed = false
    fun receiveLocation(location: Location?) {
        if (signal.isCanceled || completed) return
        if (location == null && --remaining > 0) return
        completed = true
        attempts.values.forEach(CancellationSignal::cancel)
        onResult(location)
    }

    val options = LocationRequest.Builder(0).setDurationMillis(LOCATION_TIMEOUT_MS).build()
    for ((provider, attempt) in attempts) {
        try {
            manager.getCurrentLocation(provider, options, attempt, mainExecutor) { receiveLocation(it) }
        } catch (_: SecurityException) {
            receiveLocation(null)
        } catch (_: IllegalArgumentException) {
            receiveLocation(null)
        }
    }
}
