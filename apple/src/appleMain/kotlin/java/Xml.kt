@file:Suppress("PackageDirectoryMismatch")

package org.w3c.dom

import org.xml.sax.SAXException
import platform.Foundation.NSData
import platform.Foundation.NSXMLParser
import platform.Foundation.NSXMLParserDelegateProtocol
import platform.darwin.NSObject
import java.io.File
import java.io.toData
import java.io.toText

class Element internal constructor(
    /** As written, with the namespace's short name. */
    val tagName: String,
    val attributes: Map<String, String>,
) {
    val children = mutableListOf<Element>()
    private val text = StringBuilder()

    val textContent: String get() = text.toString()

    /** Empty when it isn't there. */
    fun getAttribute(name: String): String = attributes[name].orEmpty()

    /** One that Android gives a meaning to, as all of its own files do. */
    internal fun android(name: String): String = getAttribute("android:$name")

    @Suppress("UNUSED_PARAMETER")
    fun getElementsByTagNameNS(
        namespace: String,
        name: String,
    ) = NodeList(within().filter { it.tagName.substringAfter(':') == name })

    private fun within(): List<Element> = children.flatMap { listOf(it) + it.within() }

    internal fun addText(more: String) {
        text.append(more)
    }
}

class NodeList(
    private val elements: List<Element>,
) {
    val length get() = elements.size

    fun item(index: Int) = elements[index]
}

/** The outermost element of [xml]. Throws [SAXException] for anything else. */
internal fun parseXml(xml: String): Element {
    val reader = ElementReader()
    // It may still name the encoding from before it became a text.
    val text = xml.replaceFirst(Regex("^\\s*<\\?xml.*?\\?>"), "")
    val parser = NSXMLParser(text.toData())
    parser.delegate = reader
    if (!parser.parse()) throw SAXException(parser.parserError?.localizedDescription)
    return reader.root ?: throw SAXException("Empty")
}

internal fun parseXml(file: File): Element = parseXml(file.readText())

private class ElementReader :
    NSObject(),
    NSXMLParserDelegateProtocol {
    var root: Element? = null
    private val open = mutableListOf<Element>()

    override fun parser(
        parser: NSXMLParser,
        didStartElement: String,
        namespaceURI: String?,
        qualifiedName: String?,
        attributes: Map<Any?, *>,
    ) {
        val element =
            Element(didStartElement, attributes.entries.associate { (it.key as String) to (it.value as String) })
        open.lastOrNull()?.children?.add(element)
        if (root == null) root = element
        open += element
    }

    override fun parser(
        parser: NSXMLParser,
        didEndElement: String,
        namespaceURI: String?,
        qualifiedName: String?,
    ) {
        open.removeAt(open.lastIndex)
    }

    // As in Java, an element's text includes that of the elements in it.
    override fun parser(
        parser: NSXMLParser,
        foundCharacters: String,
    ) = open.forEach { it.addText(foundCharacters) }

    override fun parser(
        parser: NSXMLParser,
        foundCDATA: NSData,
    ) {
        val text = foundCDATA.toText()
        open.forEach { it.addText(text) }
    }
}
