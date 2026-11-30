package com.joel.litesail.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class TencentWeatherTest {
    @Test
    fun signedRequestUsesRawSortedParametersAndEncodesCoordinatesForTransport() {
        val uri = TencentWeather("TEST-KEY", "test-secret").requestUri(39.905, 116.725)

        assertEquals("https", uri.scheme)
        assertEquals("apis.map.qq.com", uri.host)
        assertEquals("/ws/weather/v1/", uri.path)
        assertEquals(
            "added_fields=air&key=TEST-KEY&location=39.905%2C116.725&type=now&sig=9bb23c7a4b106f78b33bacb1ad66b9d5",
            uri.rawQuery
        )
    }

    @Test
    fun requestWithNoSigningKeyOmitsSignature() {
        val uri = TencentWeather("TEST-KEY", "").requestUri(39.905, 116.725)

        assertEquals("added_fields=air&key=TEST-KEY&location=39.905,116.725&type=now", uri.query)
    }
}
