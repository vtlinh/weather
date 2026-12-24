package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class AddressSearchTest {
    private val context = RuntimeEnvironment.getApplication()

    /** In the shape Photon's documentation shows. */
    private val answer = sample("addresses.json")

    @Test
    fun `reads Photon's places, those in the phone's country first`() {
        val found = Photon.parsePlaces(answer, homeCountry = "US")
        assertEquals(
            listOf(
                "Empire State Building, 20 West 34th Street, New York, NY",
                "West 34th Street, New York, NY",
                "New York, NY",
                "Olympiastadion, 3 Olympischer Platz, Berlin, Germany",
                "Berlin, Germany",
            ),
            found.map(City::fullName),
        )
        assertEquals(Place("New York, NY", 40.7484, -73.9857, "US"), found.first().place)
    }

    @Test
    fun `asks Photon for the text as typed, in a language it knows`() {
        assertEquals(
            "https://photon.komoot.io/api?q=20%20W%2034th%20%26&limit=10&lang=en",
            Photon.searchUrl("20 W 34th &", "vi"),
        )
        assertTrue(Photon.searchUrl("Berlin", "de").endsWith("&lang=de"))
    }

    @Test
    fun `needs an answer from the web only when the phone has none`() {
        assertEquals(
            "Empire State Building",
            findAddresses(context, "20 W 34th") {
                answer
            }.first().fullName.substringBefore(","),
        )
        assertThrows(IOException::class.java) { findAddresses(context, "20 W 34th") { throw IOException() } }
    }
}
