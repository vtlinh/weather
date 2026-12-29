@file:Suppress("PackageDirectoryMismatch")

package android.text

/** What part of a text looks different, by the span that says how. */
class PlacedSpan(
    val span: Any,
    val start: Int,
    val end: Int,
)

interface Spanned : CharSequence {
    val spans: List<PlacedSpan>

    companion object {
        const val SPAN_EXCLUSIVE_EXCLUSIVE = 33
    }
}

open class SpannableStringBuilder(
    text: CharSequence,
) : Spanned {
    private val content = StringBuilder(text)
    override val spans = (text as? Spanned)?.spans.orEmpty().toMutableList()
    override val length get() = content.length

    override fun get(index: Int) = content[index]

    override fun subSequence(
        startIndex: Int,
        endIndex: Int,
    ) = content.subSequence(startIndex, endIndex)

    override fun toString() = content.toString()

    fun append(more: CharSequence) = apply { content.append(more) }

    @Suppress("UNUSED_PARAMETER")
    fun setSpan(
        span: Any,
        start: Int,
        end: Int,
        flags: Int,
    ) {
        spans += PlacedSpan(span, start, end)
    }
}

class SpannableString(
    text: CharSequence,
) : SpannableStringBuilder(text)
