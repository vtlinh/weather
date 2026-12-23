package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class GoogleMapsTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun find(
        text: String,
        redirects: Map<String, String> = emptyMap(),
    ): List<City> =
        GoogleMaps.findShared(context, text, redirects::get, { _, _ -> "New York, NY" }) {
            listOf(City(NEW_YORK, fullName = "found $it"))
        }

    @Test
    fun `follows a shared link to the exact place, not the middle of the map`() {
        val short = "https://maps.app.goo.gl/abc123"
        val long =
            "https://www.google.com/maps/place/Empire+State+Building/@40.7000000,-73.9000000,17z/" +
                "data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d40.7484405!4d-73.9856644"
        val found = find("Empire State Building\n$short", mapOf(short to long)).single()
        assertEquals(Place("New York, NY", 40.7484405, -73.9856644), found.place)
        assertEquals("Empire State Building", found.fullName)
    }

    @Test
    fun `reads a dropped pin, also behind the page that asks for consent`() {
        assertEquals(40.7484, find("https://maps.google.com/?q=40.7484,-73.9857").single().place.latitude, 0.0)
        val short = "https://maps.app.goo.gl/abc123"
        val pin = "https://www.google.com/maps/search/40.7484,+-73.9857?entry=tts"
        assertEquals(-73.9857, find(short, mapOf(short to pin)).single().place.longitude, 0.0)
        val consent = "https://consent.google.com/m?continue=https://www.google.com/maps/@40.7484,-73.9857,15z&gl=DE"
        assertEquals(-73.9857, find(short, mapOf(short to consent)).single().place.longitude, 0.0)
    }

    @Test
    fun `searches for the address when the link has no position`() {
        val short = "https://maps.app.goo.gl/abc123"
        val long = "https://www.google.com/maps?q=20+W+34th+St,+New+York&ftid=0x89c259a9:0x1"
        assertEquals("found 20 W 34th St, New York", find(short, mapOf(short to long)).single().fullName)
        assertEquals("found 20 W 34th St, New York", find("20 W 34th St\nNew York").single().fullName)
    }

    @Test
    fun `prefers the position in a later link to the address in an earlier one`() {
        val short = "https://maps.app.goo.gl/abc123"
        val named = "https://www.google.com/maps/place/Main+Street"
        val placed = "$named/@40.7,-73.9,17z/data=!3d40.7484!4d-73.9857"
        assertEquals(40.7484, find(short, mapOf(short to named, named to placed)).single().place.latitude, 0.0)
    }

    @Test
    fun `follows only Google's links`() {
        assertTrue(GoogleMaps.isLink("https://maps.app.goo.gl/abc123"))
        assertTrue(GoogleMaps.isLink("https://www.google.com.ar/maps/@1.0,2.0,3z"))
        for (other in listOf(
            "20 W 34th St",
            "https://google.com.example.org/",
            "http://maps.app.goo.gl/a",
            "https://notgoo.gl/",
        )) {
            assertFalse(other, GoogleMaps.isLink(other))
        }
        val short = "https://maps.app.goo.gl/abc123"
        assertEquals(emptyList<City>(), find(short, mapOf(short to "https://example.org/@1.0,2.0")))
    }
}
