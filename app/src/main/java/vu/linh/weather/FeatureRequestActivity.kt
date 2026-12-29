package vu.linh.weather

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.util.concurrent.Executors

/** Where the person asks for something new in the app, or shows what is wrong with it. */
class FeatureRequestActivity : Activity() {
    internal val work = Executors.newSingleThreadExecutor()
    private val text by lazy { findViewById<EditText>(R.id.request) }
    private val name by lazy { findViewById<EditText>(R.id.requester) }
    private val status by lazy { findViewById<TextView>(R.id.request_status) }
    private var isSending = false

    private val screenshots = mutableListOf<Uri>()
    private val thumbnails = mutableMapOf<Uri, Bitmap>()

    /** Sends JSON to an address. Tests replace it. */
    internal var post: (String, String) -> Unit = ::httpPost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_feature_request)
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.add_screenshots).setOnClickListener { pickScreenshots() }
        findViewById<View>(R.id.send).setOnClickListener { send() }
        name.setText(FeatureRequest.lastName(this))
        text.onTextChange { showWhatCanBeDone() }
        addScreenshots(savedInstanceState?.getStringArrayList(SCREENSHOTS).orEmpty().map(Uri::parse))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(SCREENSHOTS, ArrayList(screenshots.map(Uri::toString)))
    }

    override fun onDestroy() {
        work.shutdown()
        super.onDestroy()
    }

    private fun pickScreenshots() {
        val pick =
            Intent(Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(pick, REQUEST_SCREENSHOTS)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        if (requestCode != REQUEST_SCREENSHOTS || resultCode != RESULT_OK || data == null) return
        val several = data.clipData?.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } }
        addScreenshots(several ?: listOfNotNull(data.data))
    }

    private fun addScreenshots(picked: List<Uri>) {
        val new = picked - screenshots.toSet()
        val added = new.take(FeatureRequest.MAX_SCREENSHOTS - screenshots.size)
        screenshots += added
        status.show(if (added.size < new.size) getText(R.string.too_many_screenshots) else null)
        showScreenshots()
        added.forEach(::openScreenshot)
    }

    private fun openScreenshot(screenshot: Uri) =
        work.execute {
            val thumbnail =
                try {
                    val height = resources.getDimensionPixelSize(R.dimen.screenshot_height)
                    // Its shorter side fills the frame, and the rest of a long one is cut off.
                    contentResolver.readPicture(screenshot, height, height * 10)
                } catch (_: IOException) {
                    null
                }
            runOnUiThread {
                if (thumbnail == null) {
                    screenshots -= screenshot
                    status.show(getText(R.string.screenshot_not_opened))
                } else {
                    thumbnails[screenshot] = thumbnail
                }
                showScreenshots()
            }
        }

    private fun showScreenshots() {
        val row = findViewById<ViewGroup>(R.id.screenshots)
        row.removeAllViews()
        for (screenshot in screenshots) {
            val view = layoutInflater.inflate(R.layout.screenshot, row, false)
            view.findViewById<ImageView>(R.id.screenshot).setImageBitmap(thumbnails[screenshot])
            view.findViewById<View>(R.id.remove_screenshot).setOnClickListener {
                screenshots -= screenshot
                thumbnails -= screenshot
                status.show(null)
                showScreenshots()
            }
            row.addView(view)
        }
        showWhatCanBeDone()
    }

    private fun showWhatCanBeDone() {
        val fitsMore = screenshots.size < FeatureRequest.MAX_SCREENSHOTS
        findViewById<View>(R.id.add_screenshots).visibility = if (fitsMore) View.VISIBLE else View.GONE
        findViewById<View>(R.id.send).isEnabled = !isSending && text.text.isNotBlank()
    }

    private fun send() {
        val wish = text.text.trim().toString()
        val requester = name.text.trim().toString()
        FeatureRequest.saveName(this, requester)
        val chosen = screenshots.toList()
        isSending = true
        showWhatCanBeDone()
        status.show(getText(R.string.sending))
        work.execute {
            val isSent =
                try {
                    val request = FeatureRequest(wish, requester, chosen.map(contentResolver::compressScreenshot))
                    post(FeatureRequest.SERVER, request.toJson(this).toString())
                    true
                } catch (_: IOException) {
                    false
                }
            runOnUiThread {
                isSending = false
                if (isSent) {
                    Toast.makeText(this, R.string.request_sent, Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    status.show(getText(R.string.request_not_sent))
                    showWhatCanBeDone()
                    // The person went back meanwhile, and would think it was sent.
                    if (isFinishing) Toast.makeText(this, R.string.request_not_sent, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private companion object {
        const val REQUEST_SCREENSHOTS = 1
        const val SCREENSHOTS = "screenshots"
    }
}
