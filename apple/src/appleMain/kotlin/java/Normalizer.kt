@file:Suppress("PackageDirectoryMismatch", "CAST_NEVER_SUCCEEDS")

package java.text

import platform.Foundation.NSString
import platform.Foundation.decomposedStringWithCanonicalMapping

object Normalizer {
    enum class Form {
        /** Letters and their accents apart. */
        NFD,
    }

    @Suppress("UNUSED_PARAMETER")
    fun normalize(
        text: String,
        form: Form,
    ): String = (text as NSString).decomposedStringWithCanonicalMapping
}
