package vu.linh.weather

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.TextView

/** Takes room on the screen only while there is a [message]. */
fun TextView.show(message: CharSequence?) {
    // Before its text, because a screen reader hears only of what is shown.
    visibility = if (message == null) View.GONE else View.VISIBLE
    text = message
}

/** Calls [onChange] with each new text. */
fun TextView.onTextChange(onChange: (CharSequence) -> Unit) =
    addTextChangedListener(
        object : TextWatcher {
            override fun afterTextChanged(text: Editable) = onChange(text)

            override fun beforeTextChanged(
                text: CharSequence,
                start: Int,
                count: Int,
                after: Int,
            ) = Unit

            override fun onTextChanged(
                text: CharSequence,
                start: Int,
                before: Int,
                count: Int,
            ) = Unit
        },
    )
