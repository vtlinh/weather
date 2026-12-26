package vu.linh.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MoonTest {
    @Test
    fun `is new at eclipses of the sun and full at those of the moon`() {
        val known =
            listOf(
                // Eclipses, when the three stand in a line.
                "2024-04-08T18:21:00Z" to 0.0,
                "2026-08-12T17:37:00Z" to 0.0,
                "2025-03-14T06:55:00Z" to 180.0,
                "2026-03-03T11:38:00Z" to 180.0,
            )
        for ((time, angle) in known) {
            val off = (Moon.angleAt(Instant.parse(time)) - angle + 180).mod(360.0) - 180
            assertTrue("$time is $off degrees off", abs(off) < 1)
        }
    }

    /** The share of the pixels in one half of the moon that are lit. */
    private fun litShare(
        moon: Moon,
        half: IntRange,
    ): Double {
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val context = RuntimeEnvironment.getApplication()
        val full =
            IconPack.CLASSIC
                .pictures(context, IconPart.MOON, isOnLight = false)
                .single()
                .loadDrawable(context)!!
        moon.draw(Canvas(bitmap), MoonSpot(100f, 100f, radius = 100f), full)
        val inside =
            half
                .flatMap { x ->
                    (0 until 200).map { y -> Color.alpha(bitmap.getPixel(x, y)) }
                }.filter { it > Moon.SHADE / 2 }
        // The pixels along an edge are in between, and belong to the side they are closer to.
        return inside.count { it > (Moon.SHADE + 255) / 2 } / inside.size.toDouble()
    }

    @Test
    fun `is lit on the side and as far as it is in the sky`() {
        val left = 0 until 100
        val right = 100 until 200

        fun check(
            angle: Double,
            litLeft: Double,
            litRight: Double,
        ) {
            assertEquals("left at $angle", litLeft, litShare(Moon(angle, isSouthern = false), left), 0.02)
            assertEquals("right at $angle", litRight, litShare(Moon(angle, isSouthern = false), right), 0.02)
            assertEquals("left at $angle, south", litRight, litShare(Moon(angle, isSouthern = true), left), 0.02)
        }
        check(0.0, 0.0, 0.0)
        check(60.0, 0.0, 0.5)
        check(90.0, 0.0, 1.0)
        check(120.0, 0.5, 1.0)
        check(180.0, 1.0, 1.0)
        check(240.0, 1.0, 0.5)
        check(270.0, 1.0, 0.0)
        check(300.0, 0.5, 0.0)
    }
}
