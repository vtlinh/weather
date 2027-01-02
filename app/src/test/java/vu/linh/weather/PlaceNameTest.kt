package vu.linh.weather

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.location.Address
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class PlaceNameTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    @Test
    fun `names the state in the United States and the country elsewhere`() {
        assertEquals("Austin, TX", placeName("Austin", "Texas", "United States", "US"))
        assertEquals("New York, NY", placeName("New York", "New York", "United States", "US"))
        assertEquals("New York, Nueva York", placeName("New York", "Nueva York", "Estados Unidos", "US"))
        assertEquals("London, Canada", placeName("London", "Ontario", "Canada", "CA"))
        assertEquals("Singapore", placeName("Singapore", null, "Singapore", "SG"))
        assertNull(placeName(null, "Texas", "United States", "US"))
        assertNull(placeName("Austin", null, "United States", "US"))
        assertNull(placeName("London", "Ontario", "", "CA"))
    }

    @Test
    fun `finds the city in whichever of the phone's answers has it`() {
        val newYork = PlaceName("New York, NY", "US")
        assertEquals(newYork, placeName(listOf(address(null, "New Jersey"), address("New York", "New York"))))
        assertNull(placeName(listOf(address(null, "New York"))))
        val withoutState = address("New York", "New York").apply { adminArea = null }
        assertEquals(newYork, placeName(listOf(withoutState, address("New York", "New York"))))
        assertNull(placeName(emptyList()))
    }

    @Test
    fun `asks the web when the phone has no name`() {
        phoneIsInNewYork()
        val answer =
            """{"city":null,"locality":"New York","principalSubdivision":"New York","countryCode":"US"}"""
        assertTrue(
            WeatherUpdater.followPhone(context, { url ->
                if ("bigdatacloud" in url) {
                    assertTrue(url, "latitude=40.71&longitude=-74.01&localityLanguage=en" in url)
                    answer
                } else {
                    forecastOnly(url)
                }
            }),
        )
        assertEquals("New York, NY", store.forecast?.placeName)
        assertEquals("US", store.place?.countryCode)
    }

    @Test
    fun `keeps the last place rather than one without a name`() {
        phoneIsInNewYork()
        WeatherUpdater.followPhone(context, ::forecastOnly)
        assertNull(store.place)
    }

    @Test
    fun `names what has no city`() {
        fun nameOf(answer: String) = BigDataCloud.parsePlaceName(answer, atSea = "At sea")?.text
        assertEquals("At sea", nameOf("""{"city":"","locality":"","countryName":"","countryCode":""}"""))
        val coast =
            """{"city":"","locality":"","principalSubdivision":"Cornwall","countryName":"United Kingdom",
            "countryCode":"GB"}"""
        assertEquals("Cornwall, United Kingdom", nameOf(coast))
        assertEquals("At sea", nameOf(coast.replace("Cornwall", "")))
    }

    @Test
    fun `never shows the name of a sea zone`() {
        for (zone in listOf("United States (Contiguous Zone)", "American waters", "Atlantic Ocean")) {
            for (field in listOf("city", "locality", "principalSubdivision", "countryName")) {
                val name = BigDataCloud.parsePlaceName("""{"$field":"$zone"}""", atSea = "At sea")
                assertEquals("$zone as $field", PlaceName("At sea", null, isCity = false), name)
            }
            val inCountry = """{"locality":"$zone","countryName":"$zone","countryCode":"US"}"""
            assertEquals("At sea", BigDataCloud.parsePlaceName(inCountry, atSea = "At sea")?.text)
            val offNewYork = inCountry.replace("{", """{"principalSubdivision":"New York",""")
            assertEquals("New York, NY", BigDataCloud.parsePlaceName(offNewYork, atSea = "At sea")?.text)
        }
    }

    @Test
    fun `asks for the closest town when the phone knows none`() {
        val spot = Spot(40.004, -9.47)
        val town =
            """{"features":[{"properties":{"osm_key":"boundary","state":"Leiria","countrycode":"PT"}},
            {"properties":{"osm_key":"boundary","name":"Marinha Grande","state":"Leiria","country":"Portugal",
            "countrycode":"PT"}}]}"""
        val asked = mutableListOf<String>()
        var atSea = """{"locality":"Atlantic Ocean"}"""

        fun nameWith(photon: () -> String) =
            placeNameAt(context, spot, get = { url ->
                asked += url
                if ("layer=city" in url) photon() else atSea
            })
        assertEquals(PlaceName("Marinha Grande, Portugal", "PT"), nameWith { town })
        val url = "https://photon.komoot.io/reverse?lat=40.004&lon=-9.470&limit=10&lang=en&radius=80&layer=city"
        assertEquals(url, asked.last())
        assertEquals("none", "At sea", nameWith { """{"features":[]}""" }?.text)
        assertEquals("offline", "At sea", nameWith { throw IOException("offline") }?.text)
        assertEquals("no answer in JSON", "At sea", nameWith { "busy" }?.text)
        atSea = """{"city":"Nazaré","countryName":"Portugal","countryCode":"PT"}"""
        assertEquals("its own city", "Nazaré, Portugal", nameWith { town }?.text)
    }

    @Test
    fun `never names a town around the phone when only the answer about its own place failed`() {
        val spot = Spot(40.0, -9.0)
        val inLeiria = address("Leiria", "Leiria").apply { countryName = "Portugal" }
        val nearby = address("Nazaré", "Leiria").apply { countryName = "Portugal" }
        for (town in listOf(inLeiria, nearby)) town.countryCode = "PT"
        nearby.latitude = 40.1
        nearby.longitude = -9.0
        val web = """{"city":"Leiria","countryName":"Portugal","countryCode":"PT"}"""

        fun nameWith(
            web: String,
            here: () -> List<Address>?,
        ) = placeNameAt(context, spot, get = { web }) { if (it == spot) here() else listOf(nearby) }?.text
        assertEquals("the web knows it", "Leiria, Portugal", nameWith(web) { null })
        assertEquals("nobody knows it", "Nazaré, Portugal", nameWith("busy") { null })
        assertEquals("it has none", "Nazaré, Portugal", nameWith(web) { emptyList() })
        var asked = 0
        val answers = { if (asked++ == 0) null else listOf(inLeiria) }
        assertEquals("the second try works", "Leiria, Portugal", nameWith("busy", answers))
    }

    @Test
    fun `names the city of most addresses around the phone, before the municipality`() {
        val spot = Spot(40.0, -9.0)

        fun inCity(name: String) =
            """{"properties":{"name":"Station","city":"$name","country":"Portugal","countrycode":"PT"}}"""
        val addresses = listOf("Leiria", "Batalha", "Batalha").joinToString(",", transform = ::inCity)
        val asked = mutableListOf<String>()
        val get = { url: String ->
            asked += url
            when {
                "radius=5" in url -> """{"features":[{"properties":{"name":"Hill"}},$addresses]}"""
                "layer=city" in url -> """{"features":[]}"""
                else -> ""
            }
        }
        val municipality = address(null, "Leiria").apply { subAdminArea = "Leiria" }
        assertEquals(PlaceName("Batalha, Portugal", "PT"), placeNameAt(context, spot, get) { listOf(municipality) })
        assertEquals("https://photon.komoot.io/reverse?lat=40.000&lon=-9.000&limit=10&lang=en&radius=5", asked.first())
        assertEquals("offline", "Leiria, Leiria", placeNameAt(context, spot, { "" }) { listOf(municipality) }?.text)
        asked.clear()
        val city = address("New York", "New York")
        assertEquals("New York, NY", placeNameAt(context, spot, get) { listOf(municipality, city) }?.text)
        val towns = "https://photon.komoot.io/api?q=New%20York&limit=10&lang=en&lat=40.0&lon=-9.0&layer=city"
        assertEquals("the phone knows it", listOf(towns), asked)
    }

    @Test
    fun `names the town the phone is in rather than a municipality whose own town is far away`() {
        val spot = Spot(40.0, -9.0)
        val inPortugal = """"country":"Portugal","countrycode":"PT""""

        fun townAt(
            latitude: Double,
            name: String,
        ) = """{"features":[{"properties":{"name":"$name",$inPortugal},"geometry":{"coordinates":[-9.0,$latitude]}}]}"""
        val none = """{"features":[]}"""
        val batalha = """{"properties":{"city":"Leiria","district":"Batalha",$inPortugal}}"""

        fun named(
            leiria: String,
            town: String = townAt(40.01, "Batalha"),
            addresses: String = batalha,
            last: Place? = null,
            here: List<Address> = emptyList(),
        ) = placeNameAt(context, spot, last = last, get = { url ->
            when {
                "radius=5" in url -> """{"features":[$addresses]}"""
                "api?q=Leiria&" in url && "layer=city" in url -> leiria
                "api?q=Batalha&" in url && "layer=district&osm_tag=place:town&" in url -> town
                else -> throw IOException("offline")
            }
        }) { here }?.text
        val far = townAt(40.3, "Leiria")
        assertEquals("33 km away", "Batalha, Portugal", named(far))
        val fromPhone = address("Leiria", "Leiria").apply { countryName = "Portugal (in another language)" }
        fromPhone.countryCode = "PT"
        assertEquals("the phone says it, too", "Batalha, Portugal", named(far, here = listOf(fromPhone)))
        fromPhone.countryCode = null
        assertEquals("without the country's code", "Batalha, Portugal", named(far, here = listOf(fromPhone)))
        assertEquals("11 km away", "Leiria, Portugal", named(townAt(40.1, "Leiria")))
        assertEquals("no such town", "Leiria, Portugal", named(none))
        assertEquals("only a part of the city", "Leiria, Portugal", named(far, town = none))
        assertEquals("another with its name", "Leiria, Portugal", named(far, town = townAt(41.0, "Batalha")))
        val withoutDistrict = """{"properties":{"city":"Leiria",$inPortugal}}"""
        assertEquals("no better name", "Leiria, Portugal", named(far, addresses = withoutDistrict))

        val last = Place("Batalha, Portugal", 40.001, -9.0, "PT")
        assertEquals("nobody can say", "Leiria, Portugal", named("busy"))
        assertEquals("still there", last.name, named("busy", last = last))
        assertEquals("still there", last.name, named(far, town = "busy", last = last))
        assertEquals("still there", last.name, named(far, addresses = "busy", last = last))
        assertEquals("gone", "Leiria, Portugal", named("busy", last = last.copy(latitude = 40.1)))
        assertEquals("known better", "Leiria, Portugal", named(none, last = last))
    }

    @Test
    fun `names the airport while the phone is at it`() {
        fun named(
            latitude: Double,
            longitude: Double,
            vararg here: Address,
            web: String = "",
            last: Place? = null,
        ) = placeNameAt(context, Spot(latitude, longitude), get = { web }, last = last) { here.toList() }

        fun city(
            name: String,
            country: String,
            code: String,
        ) = address(name, "").apply {
            countryName = country
            countryCode = code
        }
        val newYork = address("New York", "New York")
        val atKennedy = named(40.6413, -73.7781, newYork)
        assertEquals(PlaceName("John F. Kennedy Airport, NY", "US"), atKennedy)
        assertEquals("NY", atKennedy?.at(Spot(40.6413, -73.7781))?.area)
        assertEquals("3 km away", "New York, NY", named(40.6690, -73.8180, newYork)?.text)
        val lastSpot = Spot(40.6650, -73.7950)
        val justInside = named(lastSpot.latitude, lastSpot.longitude, newYork)?.at(lastSpot)
        assertEquals("John F. Kennedy Airport, NY", justInside?.name)
        assertEquals("just left", "New York, NY", named(40.6715, -73.7950, newYork, last = justInside)?.text)
        val losAngeles = address("Los Angeles", "California")
        assertEquals("only private flights", "Los Angeles, CA", named(34.2098, -118.49, losAngeles)?.text)
        val london = city("London", "United Kingdom", "GB")
        for ((latitude, longitude) in listOf(51.4723 to -0.4887, 51.4592 to -0.4473)) {
            assertEquals(
                "a terminal",
                "London Heathrow Airport, United Kingdom",
                named(latitude, longitude, london)?.text,
            )
        }
        val singapore = city("Singapore", "Singapore", "SG")
        assertEquals("Singapore Changi Airport, Singapore", named(1.3592, 103.9894, singapore)?.text)
        assertEquals(
            "no runway recorded",
            "King Mswati III Airport, Eswatini",
            named(-26.3585, 31.7170, city("Siteki", "Eswatini", "SZ"))?.text,
        )
        assertEquals("nobody knows the country", "John F. Kennedy Airport", named(40.6413, -73.7781, web = "{}")?.text)
    }

    private fun forecastOnly(url: String): String =
        if ("api.open-meteo" in url) sample("forecast.json") else throw IOException("offline")

    private fun phoneIsInNewYork() {
        shadowOf(context).grantPermissions(ACCESS_FINE_LOCATION)
        val manager = shadowOf(context.getSystemService(LocationManager::class.java))
        manager.setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply {
                accuracy = 10f
                latitude = NEW_YORK.latitude
                longitude = NEW_YORK.longitude
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
        store.followPhone()
    }

    private fun address(
        city: String?,
        state: String,
    ) = Address(Locale.US).apply {
        locality = city
        adminArea = state
        countryName = "United States"
        countryCode = "US"
    }

    @Test
    fun `knows the code of a country by its name`() {
        assertEquals("GB", countryCodeOf("United Kingdom"))
        assertEquals("US", countryCodeOf("NY"))
        assertNull(countryCodeOf("Atlantis"))
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMAN)
            assertEquals("in the phone's language", "GB", countryCodeOf("Vereinigtes Königreich"))
            assertEquals("in English, too", "GB", countryCodeOf("United Kingdom"))
        } finally {
            Locale.setDefault(before)
        }
    }
}
