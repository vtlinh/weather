@file:Suppress("PackageDirectoryMismatch")

package java.net

import android.net.Uri

object URLEncoder {
    @Suppress("UNUSED_PARAMETER")
    fun encode(
        text: String,
        encoding: String,
    ): String = Uri.encode(text).replace("%20", "+")
}
