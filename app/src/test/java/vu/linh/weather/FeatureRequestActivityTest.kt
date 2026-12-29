package vu.linh.weather

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class FeatureRequestActivityTest {
    private val controller = Robolectric.buildActivity(FeatureRequestActivity::class.java)
    private val sent = mutableListOf<JSONObject>()

    private fun open(): FeatureRequestActivity {
        val activity = controller.get()
        activity.post = { url, json ->
            assertEquals(FeatureRequest.SERVER, url)
            sent += JSONObject(json)
        }
        return controller.setup().get()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `light form fits`() = checkForm("feature-request-light")

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `dark form fits`() = checkForm("feature-request-dark")

    @Test
    @Config(qualifiers = "w320dp-h640dp-notnight-xhdpi", fontScale = 1.5f)
    fun `form fits with large texts`() = checkForm("feature-request-large")

    private fun checkForm(screenshot: String) {
        val activity = open()
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("$screenshot-empty")
        activity.type("Show the tides next to the wind, for days at the beach.")
        activity.pick(List(3) { picture("screen$it", 1080, 2400) })
        val screen = activity.window.decorView
        shadowOf(Looper.getMainLooper()).idle()
        screen.saveScreenshot(screenshot)
        for (view in screen.descendants().filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }) {
            assertTrue("${view.text} is as wide as its text", view.layout.height <= view.height)
        }
        val removes =
            activity.findViewById<ViewGroup>(R.id.screenshots).descendants().filter {
                it.id ==
                    R.id.remove_screenshot
            }
        assertEquals(3, removes.size)
        assertTrue(removes.all { it.height >= 48 * activity.resources.displayMetrics.density })
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `the settings lead to it`() {
        val settings = Robolectric.buildActivity(MainActivity::class.java)
        settings.get().get = { throw IOException("offline") }
        val button = settings.setup().get().findViewById<View>(R.id.feature_request)
        button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height), true)
        button.rootView.saveScreenshot("feature-request-button")
        button.performClick()
        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(FeatureRequestActivity::class.java.name, opened.component?.className)
        settings.destroy()
    }

    @Test
    fun `sends the request with the phone and small screenshots`() {
        val activity = open()
        assertFalse("nothing to send yet", activity.findViewById<View>(R.id.send).isEnabled)
        activity.type("  Show the tides ")
        activity.pick(listOf(picture("phone", 1080, 2400), picture("scrolled", 1080, 8000), picture("small", 300, 200)))
        activity.send()

        val request = sent.single()
        assertEquals("Show the tides", request.getString("text"))
        val phone = request.getJSONObject("phone")
        assertEquals("en-US", phone.getString("language"))
        for (fact in listOf("model", "android", "app", "screen")) assertTrue(fact, phone.getString(fact).isNotBlank())
        val pictures = request.getJSONArray("screenshots")
        val sizes =
            List(pictures.length()) {
                val bytes = Base64.getDecoder().decode(pictures.getString(it))
                assertTrue("${bytes.size} bytes", bytes.size <= 400_000)
                assertEquals("WEBP", String(bytes, 8, 4))
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                bitmap.width to bitmap.height
            }
        assertEquals(listOf(720 to 1600, 720 to 5333, 300 to 200), sizes)
        assertEquals(activity.getString(R.string.request_sent), ShadowToast.getTextOfLatestToast())
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `makes even a picture that hardly compresses small`() {
        val noise = Bitmap.createBitmap(2000, 2000, Bitmap.Config.ARGB_8888)
        val random = Random(1)
        noise.setPixels(IntArray(2000 * 2000) { random.nextInt() or Color.BLACK }, 0, 2000, 0, 0, 2000, 2000)
        val bytes = RuntimeEnvironment.getApplication().contentResolver.compressScreenshot(noise.save("noise"))
        assertTrue("${bytes.size} bytes", bytes.size <= 400_000)
    }

    @Test
    fun `keeps no more than three screenshots, and says so`() {
        val activity = open()
        val pictures = List(4) { picture("picture$it", 100, 100) }
        activity.pick(pictures.take(2))
        activity.pick(pictures)
        assertEquals(activity.getString(R.string.too_many_screenshots), activity.status())
        assertEquals(3, activity.findViewById<ViewGroup>(R.id.screenshots).childCount)
        assertFalse(activity.findViewById<View>(R.id.add_screenshots).isShown)

        activity.findViewById<View>(R.id.remove_screenshot).performClick()
        assertEquals(2, activity.findViewById<ViewGroup>(R.id.screenshots).childCount)
        assertTrue(activity.findViewById<View>(R.id.add_screenshots).isShown)
    }

    @Test
    fun `leaves out what is not a picture`() {
        val activity = open()
        val file = File(activity.cacheDir, "broken.png").apply { writeText("not a picture") }
        activity.pick(listOf(Uri.fromFile(file), picture("fine", 100, 100)))
        assertEquals(activity.getString(R.string.screenshot_not_opened), activity.status())
        assertEquals(1, activity.findViewById<ViewGroup>(R.id.screenshots).childCount)
    }

    @Test
    fun `keeps what it could not send, and sends the same request again`() {
        val activity = open()
        activity.type("Show the tides")
        val working = activity.post
        activity.post = { url, json ->
            working(url, json)
            throw IOException("no connection")
        }
        activity.send()
        assertEquals(activity.getString(R.string.request_not_sent), activity.status())
        assertFalse(activity.isFinishing)

        activity.post = working
        activity.send()
        assertEquals("stored once", sent[0].getString("id"), sent[1].getString("id"))
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `sends a name only when there is one, and remembers it`() {
        val activity = open()
        activity.type("Show the tides")
        activity.send()
        assertFalse(sent.single().has("name"))

        val named = Robolectric.buildActivity(FeatureRequestActivity::class.java).setup().get()
        named.post = activity.post
        named.type("Show the moon")
        named.findViewById<TextView>(R.id.requester).text = " Ada "
        named.send()
        assertEquals("Ada", sent.last().getString("name"))

        val next = Robolectric.buildActivity(FeatureRequestActivity::class.java).setup().get()
        assertEquals("Ada", next.findViewById<TextView>(R.id.requester).text.toString())
        assertTrue("writes the request first", next.findViewById<View>(R.id.request).isFocused)
    }

    @Test
    fun `says that it could not send also after going back`() {
        val activity = open()
        activity.type("Show the tides")
        activity.post = { _, _ -> throw IOException("no connection") }
        activity.findViewById<View>(R.id.send).performClick()
        activity.finish()
        activity.finishWork()
        assertEquals(activity.getString(R.string.request_not_sent), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `tells requests apart, but not their sender`() {
        val application = RuntimeEnvironment.getApplication()
        val (one, other) =
            listOf(
                "Tides",
                "Moon",
            ).map { FeatureRequest(it, name = "", emptyList()).toJson(application) }
        assertNotEquals(one.getString("id"), other.getString("id"))
        assertEquals(one.getString("user"), other.getString("user"))
    }

    @Test
    fun `keeps the draft when Android closes it meanwhile`() {
        val activity = open()
        activity.type("Show the tides")
        activity.pick(listOf(picture("kept", 100, 100)))
        val before = sentBy(activity)

        controller.recreate()
        val reopened = controller.get()
        reopened.post = activity.post
        reopened.finishWork()
        assertEquals(1, reopened.findViewById<ViewGroup>(R.id.screenshots).childCount)
        assertArrayEquals(before, sentBy(reopened))
    }

    /** The first screenshot that a request now would have. */
    private fun sentBy(activity: FeatureRequestActivity): ByteArray {
        activity.post = { _, json ->
            sent += JSONObject(json)
            throw IOException("kept open")
        }
        activity.send()
        val request = sent.removeAt(0)
        assertEquals("Show the tides", request.getString("text"))
        return Base64.getDecoder().decode(request.getJSONArray("screenshots").getString(0))
    }

    private fun FeatureRequestActivity.type(text: String) = findViewById<TextView>(R.id.request).setText(text)

    private fun FeatureRequestActivity.status() = findViewById<TextView>(R.id.request_status).text.toString()

    private fun FeatureRequestActivity.send() {
        findViewById<View>(R.id.send).performClick()
        finishWork()
    }

    private fun FeatureRequestActivity.pick(pictures: List<Uri>) {
        findViewById<View>(R.id.add_screenshots).performClick()
        val picked = ClipData.newRawUri(null, pictures.first())
        pictures.drop(1).forEach { picked.addItem(ClipData.Item(it)) }
        val request = shadowOf(this).nextStartedActivityForResult
        shadowOf(this).receiveResult(request.intent, Activity.RESULT_OK, Intent().apply { clipData = picked })
        finishWork()
    }

    /** What runs in the background, and then what that shows. */
    private fun FeatureRequestActivity.finishWork() {
        work.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Looks a little like the widget, so that the saved screenshots show something. */
    private fun picture(
        name: String,
        width: Int,
        height: Int,
    ): Uri {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(40, 90, 150))
        val paint = Paint().apply { color = Color.WHITE }
        paint.textSize = width / 12f
        for (line in 1..height / 120) canvas.drawText("New York, NY 18° $line", width / 20f, line * 120f, paint)
        return bitmap.save(name)
    }

    private fun Bitmap.save(name: String): Uri {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "$name.png")
        file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }
}
