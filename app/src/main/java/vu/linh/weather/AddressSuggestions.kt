package vu.linh.weather

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.widget.ArrayAdapter
import android.widget.Filter
import org.json.JSONException
import java.io.IOException

/** The list under an address being typed, whose text it must watch, filled with what [find] finds for it. */
class AddressSuggestions(
    context: Context,
    private val find: (String) -> List<City>,
) : ArrayAdapter<String>(context, R.layout.suggestion, android.R.id.text1),
    TextWatcher {
    private var cities = emptyList<City>()

    /** The text as it is now. Answers for an older one are dropped. */
    @Volatile
    private var typed = ""

    /** Before the text asks for its suggestions, which it does once it has changed. */
    override fun onTextChanged(
        text: CharSequence,
        start: Int,
        before: Int,
        count: Int,
    ) {
        typed = text.trim().toString()
    }

    override fun beforeTextChanged(
        text: CharSequence,
        start: Int,
        count: Int,
        after: Int,
    ) = Unit

    override fun afterTextChanged(text: Editable) = Unit

    fun placeAt(position: Int): Place = cities[position].place

    override fun getFilter(): Filter = search

    private val search =
        object : Filter() {
            /** Android calls this off the main thread, for one text at a time. */
            override fun performFiltering(text: CharSequence?): FilterResults {
                val address = text?.trim()?.toString().orEmpty()
                if (address.isEmpty()) return resultsOf(emptyList())
                Thread.sleep(TYPING_PAUSE)
                if (address != typed) return resultsOf(cities)
                val found =
                    try {
                        find(address)
                    } catch (_: IOException) {
                        emptyList()
                    } catch (_: JSONException) {
                        emptyList()
                    }
                return resultsOf(if (address == typed) found else cities)
            }

            override fun publishResults(
                text: CharSequence?,
                results: FilterResults,
            ) {
                @Suppress("UNCHECKED_CAST")
                cities = results.values as? List<City> ?: emptyList()
                clear()
                addAll(cities.map(City::fullName))
            }

            private fun resultsOf(found: List<City>) =
                FilterResults().apply {
                    values = found
                    count = found.size
                }
        }

    private companion object {
        /** In milliseconds, so that not every letter is a search. */
        const val TYPING_PAUSE = 500L
    }
}
