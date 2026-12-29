@file:Suppress("PackageDirectoryMismatch")

package android.graphics

import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.TextAppearanceSpan
import android.text.style.TypefaceSpan
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFAttributedStringRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreGraphics.CGAffineTransformMakeScale
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextSetTextMatrix
import platform.CoreGraphics.CGContextSetTextPosition
import platform.CoreText.CTFontCopyFontDescriptor
import platform.CoreText.CTFontCreateUIFontForLanguage
import platform.CoreText.CTFontCreateWithFontDescriptor
import platform.CoreText.CTFontDescriptorCreateCopyWithAttributes
import platform.CoreText.CTFontRef
import platform.CoreText.CTLineCreateWithAttributedString
import platform.CoreText.CTLineDraw
import platform.CoreText.CTLineGetTypographicBounds
import platform.CoreText.CTLineRef
import platform.CoreText.kCTFontAttributeName
import platform.CoreText.kCTFontTraitsAttribute
import platform.CoreText.kCTFontUIFontSystem
import platform.CoreText.kCTFontWeightTrait
import platform.CoreText.kCTForegroundColorFromContextAttributeName
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMakeRange
import platform.Foundation.NSMutableAttributedString
import platform.Foundation.addAttributes
import platform.Foundation.create

/** The device's own font, in the weights that Android's has names for. */
class Typeface private constructor(
    /** As Apple counts it, from -1 to 1. */
    internal val weight: Double,
) {
    companion object {
        const val NORMAL = 0
        internal val DEFAULT = Typeface(0.0)
        private val LIGHT = Typeface(-0.4)

        @Suppress("UNUSED_PARAMETER")
        fun create(
            family: String?,
            style: Int,
        ) = if (family == "sans-serif-light") LIGHT else DEFAULT
    }
}

/** One line of [text], as large and in the font that its spans say. Sizes are in pixels. */
internal class TextLine(
    private val text: CharSequence,
    private val size: Float,
    private val typeface: Typeface,
) {
    val width: Float
    val ascent: Float
    val descent: Float

    init {
        val measures =
            withLine { line ->
                memScoped {
                    val ascent = alloc<DoubleVar>()
                    val descent = alloc<DoubleVar>()
                    val width = CTLineGetTypographicBounds(line, ascent.ptr, descent.ptr, null)
                    Triple(width.toFloat(), ascent.value.toFloat(), descent.value.toFloat())
                }
            }
        width = measures.first
        ascent = measures.second
        descent = measures.third
    }

    fun draw(
        canvas: Canvas,
        x: Float,
        baseline: Float,
        color: Int,
    ) {
        val shadow = (text as? Spanned)?.spans?.firstNotNullOfOrNull { it.span as? TextAppearanceSpan }
        val draw = {
            val parts = listOf(16, 8, 0, 24).map { (color ushr it and 0xFF) / 255.0 }
            CGContextSetRGBFillColor(canvas.context, parts[0], parts[1], parts[2], parts[3])
            // Apple's letters stand the other way up.
            CGContextSetTextMatrix(canvas.context, CGAffineTransformMakeScale(1.0, -1.0))
            CGContextSetTextPosition(canvas.context, x.toDouble(), baseline.toDouble())
            withLine { CTLineDraw(it, canvas.context) }
        }
        if (shadow == null) {
            canvas.saved(draw)
        } else {
            val blur = BlurMaskFilter(shadow.shadowRadius, BlurMaskFilter.Blur.NORMAL)
            canvas.shaded(blur, shadow.shadowColor, draw = draw)
        }
    }

    private fun <T> withLine(use: (CTLineRef) -> T): T {
        val styled = NSMutableAttributedString.create(string = text.toString())

        fun style(
            start: Int,
            end: Int,
            size: Float,
            typeface: Typeface,
        ) {
            val font = fontOf(size, typeface)
            styled.addAttributes(
                mapOf(
                    kCTFontAttributeName.toObject() to font,
                    kCTForegroundColorFromContextAttributeName.toObject() to true,
                ),
                NSMakeRange(start.toULong(), (end - start).toULong()),
            )
        }
        style(0, text.length, size, typeface)
        val spans = (text as? Spanned)?.spans.orEmpty()
        for ((range, ofRange) in spans.groupBy { it.start to it.end }) {
            val scale = ofRange.firstNotNullOfOrNull { it.span as? RelativeSizeSpan }?.scale ?: 1f
            val family = ofRange.firstNotNullOfOrNull { it.span as? TypefaceSpan }?.family
            val itsTypeface = if (family == null) typeface else Typeface.create(family, Typeface.NORMAL)
            style(range.first, range.second, size * scale, itsTypeface)
        }
        @Suppress("UNCHECKED_CAST")
        val source = CFBridgingRetain(styled) as CFAttributedStringRef?
        val line = checkNotNull(CTLineCreateWithAttributedString(source))
        CFRelease(source)
        return use(line).also { CFRelease(line) }
    }

    private companion object {
        fun CFStringRef?.toObject(): Any? = CFBridgingRelease(CFRetain(this))

        fun fontOf(
            size: Float,
            typeface: Typeface,
        ): Any? {
            val plain = checkNotNull(CTFontCreateUIFontForLanguage(kCTFontUIFontSystem, size.toDouble(), null))
            if (typeface.weight == 0.0) return CFBridgingRelease(plain)
            val traits = mapOf(kCTFontWeightTrait.toObject() to typeface.weight)
            val descriptor = CTFontCopyFontDescriptor(plain)
            CFRelease(plain)
            val attributes = CFBridgingRetain(mapOf(kCTFontTraitsAttribute.toObject() to traits))

            @Suppress("UNCHECKED_CAST")
            val changed = CTFontDescriptorCreateCopyWithAttributes(descriptor, attributes as CFDictionaryRef?)
            val font: CTFontRef? = CTFontCreateWithFontDescriptor(changed, size.toDouble(), null)
            listOf<CFTypeRef?>(attributes, descriptor, changed).forEach { CFRelease(it) }
            return CFBridgingRelease(font)
        }
    }
}
