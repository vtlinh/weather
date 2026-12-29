package vu.linh.weather

import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import java.io.IOException

/** Remembers no answers, as on Android. In seconds, the longest silence and the longest it may take in all. */
private val session =
    NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
            URLCache = null
            timeoutIntervalForRequest = 15.0
            timeoutIntervalForResource = 60.0
        },
    )

/** What [url] answers. Blocking; throws [IOException] for anything but a normal answer. */
fun httpGet(url: String): String {
    val request = NSMutableURLRequest(NSURL.URLWithString(url) ?: throw IOException("Not an address"))
    // The Aviation Weather Center blocks apps that don't name themselves.
    request.setValue("WeatherWidget/1.0", forHTTPHeaderField = "User-Agent")
    var answer: NSData? = null
    var status = 0L
    val isAnswered = dispatch_semaphore_create(0)
    session
        .dataTaskWithRequest(request) { data, response, _ ->
            answer = data
            status = (response as? NSHTTPURLResponse)?.statusCode ?: 0
            dispatch_semaphore_signal(isAnswered)
        }.resume()
    // The session gives up after a while.
    dispatch_semaphore_wait(isAnswered, DISPATCH_TIME_FOREVER)
    // "No content" is how the Aviation Weather Center says that there is no station.
    if (status == 204L) return ""
    if (status != 200L) throw IOException("${request.URL?.host} answered $status")
    return answer?.let { NSString.create(it, NSUTF8StringEncoding)?.toString() }.orEmpty()
}
