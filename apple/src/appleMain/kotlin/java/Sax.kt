@file:Suppress("PackageDirectoryMismatch")

package org.xml.sax

import java.io.StringReader

class SAXException(
    message: String?,
) : Exception(message)

class InputSource(
    internal val reader: StringReader,
)
