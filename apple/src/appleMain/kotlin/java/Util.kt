@file:Suppress("PackageDirectoryMismatch")

package java.util

import platform.Foundation.ISOCountryCodes
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.countryCode
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.languageCode
import platform.Foundation.preferredLanguages
import java.time.Instant

class Locale internal constructor(
    internal val value: NSLocale,
    private val region: String? = null,
) {
    val language: String get() = value.languageCode
    val country: String get() = region ?: value.countryCode.orEmpty()

    /** What a person who reads the language of [locale] calls this country. */
    fun getDisplayCountry(locale: Locale): String =
        locale.value.displayNameForKey(checkNotNull(NSLocaleCountryCode), country).orEmpty()

    class Builder {
        private var region: String? = null

        fun setRegion(code: String) = apply { region = code }

        fun build() = Locale(NSLocale("en_US_POSIX"), region)
    }

    companion object {
        val ROOT = Locale(NSLocale("en_US_POSIX"))
        val ENGLISH = Locale(NSLocale("en"))

        fun getDefault() = Locale(NSLocale.currentLocale)

        fun getISOCountries(): List<String> = NSLocale.ISOCountryCodes.map { it as String }
    }
}

class Date private constructor(
    internal val value: NSDate,
) {
    companion object {
        fun from(instant: Instant) = Date(NSDate.dateWithTimeIntervalSince1970(instant.toEpochMilli() / 1000.0))
    }
}

class UUID private constructor(
    private val text: String,
) {
    override fun toString() = text

    companion object {
        /** The same for the same [bytes], and in practice another one for others. Not Java's, but only ever a file's name. */
        fun nameUUIDFromBytes(bytes: ByteArray): UUID {
            val halves =
                listOf(0xcbf29ce484222325uL, 0x84222325cbf29ce4uL).map { seed ->
                    bytes.fold(seed) { hash, byte -> (hash xor byte.toUByte().toULong()) * 0x100000001b3uL }
                }
            return UUID(halves.joinToString("-") { it.toString(16) })
        }
    }
}
