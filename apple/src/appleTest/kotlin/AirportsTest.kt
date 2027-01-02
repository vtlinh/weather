package vu.linh.weather

import android.content.Context
import android.content.res.Resources
import platform.Foundation.NSTemporaryDirectory
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AirportsTest {
    private val resources = Resources(File(folder("RESOURCES")), density = 1f, isNight = false)
    private val context = Context(File(NSTemporaryDirectory()), resources)

    @Test
    fun readsThemFromTheAndroidAppsResources() {
        assertEquals("John F. Kennedy Airport", Airports.nameAt(context, Spot(40.6413, -73.7781)))
        assertNull(Airports.nameAt(context, Spot(40.7128, -74.006)))
    }
}
