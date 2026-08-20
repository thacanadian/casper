package com.casper.ai.assistant

import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Tiny no-key weather client for CASPER's daily brief. The location comes from CASPER MIND's
 * non-sensitive current home_location fact; CASPER never needs background GPS for this feature.
 * Open-Meteo is used only for public geocoding/forecast data.
 */
class WeatherClient {
    data class WeatherSummary(
        val location: String,
        val temperatureF: Double,
        val apparentF: Double,
        val highF: Double,
        val lowF: Double,
        val precipitationChance: Int,
        val weatherCode: Int,
    ) {
        fun text(): String = buildString {
            append(location)
            append(": ${temperatureF.round1()}°F, feels like ${apparentF.round1()}°F")
            append(" · high ${highF.round1()}° / low ${lowF.round1()}°")
            append(" · rain ${precipitationChance.coerceIn(0, 100)}%")
            condition(weatherCode).takeIf(String::isNotBlank)?.let { append(" · $it") }
        }
    }

    fun current(locationQuery: String): Result<WeatherSummary> = runCatching {
        val clean = locationQuery.trim()
        require(clean.length >= 2) { "Weather location is missing." }
        val geoUrl = Uri.parse("https://geocoding-api.open-meteo.com/v1/search")
            .buildUpon()
            .appendQueryParameter("name", clean)
            .appendQueryParameter("count", "1")
            .appendQueryParameter("language", "en")
            .appendQueryParameter("format", "json")
            .build().toString()
        val geo = JSONObject(get(geoUrl))
        val result = geo.optJSONArray("results")?.optJSONObject(0)
            ?: error("Weather location '$clean' was not found.")
        val latitude = result.getDouble("latitude")
        val longitude = result.getDouble("longitude")
        val label = buildString {
            append(result.optString("name").ifBlank { clean })
            result.optString("admin1").takeIf(String::isNotBlank)?.let { append(", $it") }
        }

        val forecastUrl = Uri.parse("https://api.open-meteo.com/v1/forecast")
            .buildUpon()
            .appendQueryParameter("latitude", latitude.toString())
            .appendQueryParameter("longitude", longitude.toString())
            .appendQueryParameter("temperature_unit", "fahrenheit")
            .appendQueryParameter("wind_speed_unit", "mph")
            .appendQueryParameter("precipitation_unit", "inch")
            .appendQueryParameter("timezone", "auto")
            .appendQueryParameter("current", "temperature_2m,apparent_temperature,weather_code")
            .appendQueryParameter("daily", "temperature_2m_max,temperature_2m_min,precipitation_probability_max")
            .appendQueryParameter("forecast_days", "1")
            .build().toString()
        val forecast = JSONObject(get(forecastUrl))
        val current = forecast.getJSONObject("current")
        val daily = forecast.getJSONObject("daily")
        WeatherSummary(
            location = label,
            temperatureF = current.getDouble("temperature_2m"),
            apparentF = current.optDouble("apparent_temperature", current.getDouble("temperature_2m")),
            highF = daily.getJSONArray("temperature_2m_max").getDouble(0),
            lowF = daily.getJSONArray("temperature_2m_min").getDouble(0),
            precipitationChance = daily.optJSONArray("precipitation_probability_max")?.optInt(0, 0) ?: 0,
            weatherCode = current.optInt("weather_code", -1),
        )
    }

    private fun get(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.9")
        }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Weather service returned HTTP $status: ${body.take(240)}" }
            body
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private fun Double.round1(): String = String.format(Locale.US, "%.1f", this)

        private fun condition(code: Int): String = when (code) {
            0 -> "clear"
            1, 2 -> "partly cloudy"
            3 -> "overcast"
            45, 48 -> "fog"
            51, 53, 55, 56, 57 -> "drizzle"
            61, 63, 65, 66, 67 -> "rain"
            71, 73, 75, 77 -> "snow"
            80, 81, 82 -> "showers"
            85, 86 -> "snow showers"
            95, 96, 99 -> "thunderstorms"
            else -> ""
        }
    }
}
