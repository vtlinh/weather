package vu.linh.weather

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What [url] answers. Blocking; throws [IOException] for anything but a normal answer. */
fun httpGet(url: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        // The Aviation Weather Center blocks apps that don't name themselves.
        connection.setRequestProperty("User-Agent", "WeatherWidget/1.0")
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        return when (val status = connection.responseCode) {
            HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }
            HttpURLConnection.HTTP_NO_CONTENT -> ""
            else -> throw IOException("${connection.url.host} answered $status")
        }
    } finally {
        connection.disconnect()
    }
}
