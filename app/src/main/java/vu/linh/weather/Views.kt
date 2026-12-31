package vu.linh.weather

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.SeekBar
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

/** Calls [onChange] whenever the bar moves, and says whether the person moved it or the app did. */
fun SeekBar.onChange(onChange: (isByPerson: Boolean) -> Unit) =
    setOnSeekBarChangeListener(
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(
                bar: SeekBar,
                progress: Int,
                isByPerson: Boolean,
            ) = onChange(isByPerson)

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        },
    )
