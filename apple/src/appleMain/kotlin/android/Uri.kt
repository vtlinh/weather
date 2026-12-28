@file:Suppress("PackageDirectoryMismatch")

package android.net

object Uri {
    private const val PLAIN = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~"

    fun encode(text: String): String =
        text.encodeToByteArray().joinToString("") {
            val char = it.toInt().toChar()
            if (char in PLAIN) {
                char.toString()
            } else {
                "%" +
                    it
                        .toUByte()
                        .toString(16)
                        .uppercase()
                        .padStart(2, '0')
            }
        }
}
