package com.joel.litesail.weather

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

internal data class CurrentWeather(
    val temperature: Int,
    val area: String?,
    val description: String,
    val airQuality: Int?
)

internal sealed interface WeatherResult {
    data class Available(val weather: CurrentWeather) : WeatherResult
    data class Rejected(val status: Int) : WeatherResult
    data object Unavailable : WeatherResult
}

internal class TencentWeather(private val key: String, private val signingKey: String) {
    internal fun requestUri(latitude: Double, longitude: Double): URI {
        val path = "/ws/weather/v1/"
        val coordinates = String.format(Locale.US, "%.3f,%.3f", latitude, longitude)
        val parameters = sortedMapOf("added_fields" to "air", "key" to key, "location" to coordinates, "type" to "now")
        val encodedQuery = parameters.entries.joinToString("&") { (name, value) ->
            "$name=${URLEncoder.encode(value, "UTF-8")}"
        }
        val query = if (signingKey.isEmpty()) {
            encodedQuery
        } else {
            // Tencent expects the original parameter values in the signature input.
            val rawQuery = parameters.entries.joinToString("&") { (name, value) -> "$name=$value" }
            val signature = MessageDigest.getInstance("MD5")
                .digest("$path?$rawQuery$signingKey".toByteArray(Charsets.UTF_8))
                .toHexString()
            "$encodedQuery&sig=$signature"
        }
        return URI.create("https://apis.map.qq.com$path?$query")
    }

    fun fetch(latitude: Double, longitude: Double): WeatherResult {
        return try {
            val connection = requestUri(latitude, longitude).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                connection.instanceFollowRedirects = false
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return WeatherResult.Unavailable
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { parseCurrentWeather(it.readText()) }
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            WeatherResult.Unavailable
        } catch (_: JSONException) {
            WeatherResult.Unavailable
        }
    }
}

private fun parseCurrentWeather(body: String): WeatherResult {
    val response = JSONObject(body)
    val status = response.optInt("status", -1)
    if (status < 0) return WeatherResult.Unavailable
    if (status != 0) return WeatherResult.Rejected(status)
    val realtime = response.optJSONObject("result")?.optJSONArray("realtime")?.optJSONObject(0)
        ?: return WeatherResult.Unavailable
    val info = realtime.optJSONObject("infos") ?: return WeatherResult.Unavailable
    val temperature = info.optDouble("temperature").takeIf(Double::isFinite) ?: return WeatherResult.Unavailable
    val description = info.nonEmptyText("weather") ?: return WeatherResult.Unavailable
    val area = realtime.nonEmptyText("district") ?: realtime.nonEmptyText("city")
    val air = realtime.optJSONObject("air") ?: info.optJSONObject("air")
    val airQuality = air?.optInt("aqi", -1)?.takeIf { it >= 0 }
    return WeatherResult.Available(CurrentWeather(temperature.roundToInt(), area, description, airQuality))
}

private fun JSONObject.nonEmptyText(name: String): String? =
    (opt(name) as? String)?.trim()?.takeIf(String::isNotEmpty)
