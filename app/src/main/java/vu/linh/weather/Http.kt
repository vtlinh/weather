package vu.linh.weather

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What [url] answers. Blocking; throws [IOException] for anything but a normal answer. */
fun httpGet(url: String): String =
    request(url) { connection ->
        // "No content" is how the Aviation Weather Center says that there is no station.
        if (connection.responseCode == HttpURLConnection.HTTP_NO_CONTENT) return@request ""
        connection.requireOk()
        connection.inputStream.bufferedReader().use { it.readText() }
    }

/** Saves what [url] answers as [file]. Blocking; throws [IOException] for anything but a normal answer. */
fun httpDownload(
    url: String,
    file: File,
) = request(url) { connection ->
    connection.requireOk()
    connection.inputStream.use { answer -> file.outputStream().use { answer.copyTo(it) } }
    Unit
}

/** Where [url] leads, or null when it is a page itself. Blocking. */
fun httpRedirect(url: String): String? =
    request(url, followRedirects = false) { connection ->
        if (connection.responseCode in 300..399) connection.getHeaderField("Location") else null
    }

private fun <T> request(
    url: String,
    followRedirects: Boolean = true,
    read: (HttpURLConnection) -> T,
): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        // The Aviation Weather Center blocks apps that don't name themselves.
        connection.setRequestProperty("User-Agent", "WeatherWidget/1.0")
        connection.instanceFollowRedirects = followRedirects
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        return read(connection)
    } finally {
        connection.disconnect()
    }
}

private fun HttpURLConnection.requireOk() {
    if (responseCode != HttpURLConnection.HTTP_OK) throw IOException("${url.host} answered $responseCode")
}
