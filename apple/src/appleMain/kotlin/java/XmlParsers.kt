@file:Suppress("PackageDirectoryMismatch")

package javax.xml.parsers

import org.w3c.dom.Element
import org.w3c.dom.parseXml
import org.xml.sax.InputSource

class DocumentBuilderFactory private constructor() {
    /** Names are always compared without their namespace here. */
    var isNamespaceAware = true

    fun newDocumentBuilder() = DocumentBuilder()

    companion object {
        fun newInstance() = DocumentBuilderFactory()
    }
}

class DocumentBuilder internal constructor() {
    fun parse(source: InputSource) = Document(parseXml(source.reader.text))
}

class Document internal constructor(
    val documentElement: Element,
)
