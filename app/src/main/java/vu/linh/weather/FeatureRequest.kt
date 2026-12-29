package vu.linh.weather

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID

/** What the person asks for. `requests/` in the repository is the server that stores it. */
class FeatureRequest(
    val text: String,
    /** Of who asks, if they want to say. */
    val name: String,
    /** From [compressScreenshot]. */
    val screenshots: List<ByteArray>,
) {
    fun toJson(context: Context): JSONObject {
        val user = userId(context)
        return JSONObject()
            .put("id", idFrom(user))
            .put("user", user)
            .put("text", text)
            .put("name", name.ifEmpty { null })
            .put("phone", JSONObject(phoneFacts(context)))
            .put("screenshots", JSONArray(screenshots.map(Base64.getEncoder()::encodeToString)))
    }

    /** The same for the same request, so that the server stores it once when the answer to the first try got lost. */
    private fun idFrom(user: String): String {
        val content = ByteArrayOutputStream()
        content.write("$user $text".toByteArray())
        screenshots.forEach(content::write)
        return UUID.nameUUIDFromBytes(content.toByteArray()).toString()
    }

    companion object {
        const val MAX_SCREENSHOTS = 3

        const val SERVER = "https://br-dry-pine-blklseev-requests.compute.c-17.us-east-1.aws.neon.tech/"

        /** Tells the requests of one person apart from the others', without saying who that is. */
        private fun userId(context: Context): String {
            val preferences = preferences(context)
            return preferences.getString("user", null)
                ?: UUID.randomUUID().toString().also { preferences.edit().putString("user", it).apply() }
        }

        /** The name given with the last request, so that nobody has to type it again. */
        fun lastName(context: Context): String = preferences(context).getString("name", null).orEmpty()

        fun saveName(
            context: Context,
            name: String,
        ) = preferences(context).edit().putString("name", name).apply()

        private fun preferences(context: Context) =
            context.getSharedPreferences("feature_requests", Context.MODE_PRIVATE)

        private fun phoneFacts(context: Context): Map<String, String> {
            val screen = context.resources.displayMetrics
            val configuration = context.resources.configuration
            return mapOf(
                "model" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "android" to Build.VERSION.RELEASE,
                "app" to Updater(context).installedVersion,
                "screen" to "${screen.widthPixels}x${screen.heightPixels}, ${screen.densityDpi} dpi",
                "font scale" to configuration.fontScale.toString(),
                "language" to configuration.locales[0].toLanguageTag(),
            ).mapValues { (_, fact) -> fact.take(MAX_FACT) }
        }

        private const val MAX_FACT = 100
    }
}
