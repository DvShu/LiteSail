package com.joel.litesail.weather

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import com.joel.litesail.BuildConfig
import com.joel.litesail.R
import com.joel.litesail.databinding.ViewStartWeatherBinding
import java.util.concurrent.Executors

internal class HomeWeather(
    private val activity: Activity,
    private val binding: ViewStartWeatherBinding,
    openSearch: () -> Unit
) {
    private val key = BuildConfig.TENCENT_WEATHER_KEY
    private val signingKey = BuildConfig.TENCENT_WEATHER_SK
    private val client = TencentWeather(key, signingKey)
    private val worker = Executors.newSingleThreadExecutor()
    private val locationManager by lazy { activity.getSystemService(LocationManager::class.java) }
    private val preferences by lazy { activity.getSharedPreferences("home_weather", Context.MODE_PRIVATE) }
    private var weather: CurrentWeather? = null
    private var failureHint: String? = null
    private var request: CancellationSignal? = null
    private var active = false
    private var nextAttempt = 0L

    init {
        binding.weatherSearch.setOnClickListener { openSearch() }
        binding.weatherEnableLocation.setOnClickListener { enableLocation() }
        render()
    }

    fun update(visible: Boolean, foreground: Boolean) {
        binding.root.visibility = if (visible) View.VISIBLE else View.GONE
        active = visible && foreground
        if (active && key.isNotEmpty()) {
            binding.root.post { if (active) refresh() }
        } else {
            cancelRefresh()
        }
    }

    fun close() {
        active = false
        cancelRefresh()
        worker.shutdownNow()
    }

    private fun hasLocationPermission(): Boolean =
        activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun enableLocation() {
        val manager = locationManager ?: return
        when {
            !manager.isLocationEnabled -> activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            hasLocationPermission() -> refresh(force = true)
            preferences.getBoolean(ASKED_LOCATION, false) &&
                !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) -> {
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
            }
            else -> {
                preferences.edit().putBoolean(ASKED_LOCATION, true).apply()
                activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), LOCATION_REQUEST)
            }
        }
    }

    private fun refresh(force: Boolean = false) {
        val manager = locationManager ?: return
        val allowed = hasLocationPermission() && manager.isLocationEnabled
        if (!allowed) {
            cancelRefresh()
            nextAttempt = 0L
            weather = null
            failureHint = null
            binding.weatherEnableLocation.setText(R.string.home_weather_enable_location)
            binding.weatherEnableLocation.visibility = View.VISIBLE
            render()
            return
        }
        if (request != null || (!force && SystemClock.elapsedRealtime() < nextAttempt)) return
        binding.weatherEnableLocation.visibility = View.GONE
        failureHint = null
        render()
        val signal = CancellationSignal()
        request = signal
        requestWeatherLocation(manager, activity.mainExecutor, signal) { location ->
            if (request !== signal) return@requestWeatherLocation
            if (!hasLocationPermission() || !manager.isLocationEnabled) {
                refresh()
                return@requestWeatherLocation
            }
            if (location == null) {
                finishRefresh(signal, null)
                return@requestWeatherLocation
            }
            worker.execute {
                val result = if (signal.isCanceled) null else client.fetch(location.latitude, location.longitude)
                activity.runOnUiThread { finishRefresh(signal, result) }
            }
        }
    }

    private fun cancelRefresh() {
        request?.cancel()
        request = null
    }

    private fun finishRefresh(signal: CancellationSignal, result: WeatherResult?) {
        if (request !== signal) return
        request = null
        weather = (result as? WeatherResult.Available)?.weather
        failureHint = when (result) {
            is WeatherResult.Available -> null
            is WeatherResult.Rejected -> when (result.status) {
                111 -> activity.getString(
                    if (signingKey.isEmpty()) R.string.home_weather_signing_key_missing else R.string.home_weather_signature_failed
                )
                DAILY_QUOTA_EXCEEDED -> activity.getString(R.string.home_weather_daily_quota_exceeded)
                199 -> activity.getString(R.string.home_weather_webservice_disabled)
                else -> activity.getString(R.string.home_weather_rejected, result.status)
            }
            WeatherResult.Unavailable -> activity.getString(R.string.home_weather_unavailable)
            null -> activity.getString(R.string.home_weather_location_unavailable)
        }
        if (result == null) {
            binding.weatherEnableLocation.setText(R.string.home_weather_retry_location)
            binding.weatherEnableLocation.visibility = View.VISIBLE
        }
        val quotaExceeded = (result as? WeatherResult.Rejected)?.status == DAILY_QUOTA_EXCEEDED
        nextAttempt = SystemClock.elapsedRealtime() + if (weather != null || quotaExceeded) 600_000L else 60_000L
        render()
    }

    private fun render() = with(binding) {
        val current = weather
        val temperature = current?.let { activity.getString(R.string.home_weather_temperature, it.temperature) }
        val summary = current?.let { listOfNotNull(it.area, it.description).joinToString(" · ") }
            ?: activity.getString(R.string.home_weather_search)
        val detail = current?.airQuality?.let(::airQualityLabelRes)?.let(activity::getString) ?: failureHint
        weatherTemperature.text = temperature
        weatherTemperature.visibility = if (temperature == null) View.GONE else View.VISIBLE
        weatherIcon.visibility = if (temperature == null) View.VISIBLE else View.GONE
        weatherSummary.text = summary
        weatherDetail.text = detail
        weatherDetail.visibility = if (detail == null) View.GONE else View.VISIBLE
        weatherSearch.contentDescription = listOfNotNull(temperature, summary, detail).joinToString("，")
    }

    companion object {
        const val LOCATION_REQUEST = 108
        private const val ASKED_LOCATION = "asked_location"
        private const val DAILY_QUOTA_EXCEEDED = 121
    }
}

// Air quality categories from HJ 633–2026, Table 1.
internal fun airQualityLabelRes(aqi: Int): Int? = when (aqi) {
    in 1..50 -> R.string.home_weather_air_quality_excellent
    in 51..100 -> R.string.home_weather_air_quality_good
    in 101..150 -> R.string.home_weather_air_quality_light_pollution
    in 151..200 -> R.string.home_weather_air_quality_moderate_pollution
    in 201..300 -> R.string.home_weather_air_quality_heavy_pollution
    in 301..500 -> R.string.home_weather_air_quality_severe_pollution
    else -> null
}
