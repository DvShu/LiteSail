package com.joel.litesail.weather

import com.joel.litesail.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeWeatherTest {
    @Test
    fun airQualityLabelsFollowCategoryBoundaries() {
        val labels = listOf(
            1..50 to R.string.home_weather_air_quality_excellent,
            51..100 to R.string.home_weather_air_quality_good,
            101..150 to R.string.home_weather_air_quality_light_pollution,
            151..200 to R.string.home_weather_air_quality_moderate_pollution,
            201..300 to R.string.home_weather_air_quality_heavy_pollution,
            301..500 to R.string.home_weather_air_quality_severe_pollution
        )

        for ((range, expectedLabel) in labels) {
            assertEquals(expectedLabel, airQualityLabelRes(range.first))
            assertEquals(expectedLabel, airQualityLabelRes(range.last))
        }
    }

    @Test
    fun airQualityLabelIsOmittedForInvalidValues() {
        assertNull(airQualityLabelRes(0))
        assertNull(airQualityLabelRes(501))
    }
}
