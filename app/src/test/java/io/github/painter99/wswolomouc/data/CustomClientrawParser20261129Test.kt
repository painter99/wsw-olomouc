package io.github.painter99.wswolomouc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/**
 * Regression tests for the WeatherDisplay format change observed live
 * 2026-11-29 (station upgraded to version 10.37R build 81): numeric values
 * now carry UNITS inside the quoted strings ("temp":"-7.3°C",
 * "press":"1035.5 hpa", "wspeed":"3.1 km/h", "bearing":"251 °",
 * "rfall":"  0.0 mm"). The file itself is cp1250-encoded, so the parser must
 * not depend on the byte encoding of unit suffixes.
 *
 * The previous parser required pure numbers (`toFloatOrNull` on the whole
 * string), so every fetch failed as ParseError and the widget showed
 * Infopocasi as dead for ~3 days while the source was live
 * (root cause verified 29. 11. 2026 against the live endpoint).
 *
 * Fixture = real station payload captured 2026-11-29 23:08 local time.
 */
class CustomClientrawParser20261129Test {

    private fun fixture(): String =
        javaClass.getResourceAsStream("/customclientraw_fixture_20261129.json")!!
            .bufferedReader().use { it.readText() }

    @Test
    fun parse_unitsInsideStrings_newFormat() {
        val m = CustomClientrawParser.parse(fixture())

        assertNotNull(m)
        assertEquals(-7.3f, m!!.temperatureC!!, 0.01f)
        assertEquals(89, m.humidityPct)
        assertEquals(1035.5f, m.pressureHpa!!, 0.01f)
        assertEquals(3.1f, m.windSpeedKmh!!, 0.01f)
        assertEquals(4.8f, m.windGustKmh!!, 0.01f)
        assertEquals(251, m.windDirDeg)
        assertEquals(0.0f, m.rainTodayMm!!, 0.01f)
    }

    @Test
    fun parse_measuredAt_fromTimeUTC_newFormat() {
        val m = CustomClientrawParser.parse(fixture())!!
        assertEquals(
            Instant.parse("2026-11-29T22:08:42Z").toEpochMilli(),
            m.measuredAtEpochMs!!
        )
    }

    @Test
    fun parse_oldPureNumberFormat_stillSupported() {
        // September wire format (customclientraw_fixture.json) must keep working.
        val old = javaClass.getResourceAsStream("/customclientraw_fixture.json")!!
            .bufferedReader().use { it.readText() }
        val m = CustomClientrawParser.parse(old)
        assertNotNull(m)
        assertEquals(13.6f, m!!.temperatureC!!, 0.01f)
    }

    /** R1 finding #3: a number buried in text must NOT be extracted. */
    @Test
    fun parse_numberBuriedInText_isRejected() {
        val raw = fixture().replace(Regex("\"hum\":\"[^\"]*\""), "\"hum\":\"error 404\"")
        val m = CustomClientrawParser.parse(raw)
        assertNotNull(m) // temp still parses, so the file itself stays usable
        assertNull(m!!.humidityPct)
    }

    /** R1 finding #3: a leading short decimal ("-​.5") parses with its sign. */
    @Test
    fun parse_shortDecimalWithSign_isAccepted() {
        val raw = fixture().replace(Regex("\"temp\":\"[^\"]*\""), "\"temp\":\"-.5°C\"")
        assertEquals(-0.5f, CustomClientrawParser.parse(raw)!!.temperatureC!!, 0.01f)
    }
}
