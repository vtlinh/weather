package dev.vtlinh.weather

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `light home screen shows the brand`() = checkHomeScreen("home-light")

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `dark home screen shows the brand`() = checkHomeScreen("home-dark")

    private fun checkHomeScreen(screenshot: String) {
        val activity =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .setup()
                .get()
        val screen = activity.window.decorView
        screen.saveScreenshot(screenshot)

        val texts = screen.descendants().filterIsInstance<TextView>()
        assertEquals(
            listOf(activity.getString(R.string.app_name), activity.getString(R.string.purpose)),
            texts.map { it.text.toString() },
        )
        for (text in texts) {
            val visible = Rect()
            assertTrue("$text is on the screen", text.getGlobalVisibleRect(visible))
            assertEquals("$text is not clipped", text.height, visible.height())
            assertEquals("$text is not clipped", text.width, visible.width())
        }
    }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) {
            (0 until childCount).flatMap { getChildAt(it).descendants() }
        } else {
            listOf(this)
        }
}
