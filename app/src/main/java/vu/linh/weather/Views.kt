package vu.linh.weather

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import java.util.concurrent.Executor

/** Whether it takes room on the screen. */
var View.isVisible: Boolean
    get() = visibility == View.VISIBLE
    set(value) {
        visibility = if (value) View.VISIBLE else View.GONE
    }

/** Takes room on the screen only while there is a [message]. */
fun TextView.show(message: CharSequence?) {
    // Before its text, because a screen reader hears only of what is shown.
    isVisible = !message.isNullOrEmpty()
    text = message
}

/** As [show], with the text of a resource. */
fun TextView.say(message: Int?) = show(message?.let(context::getText))

/** These [dp] in whole pixels of the screen. */
fun Context.px(dp: Number): Int = (dp.toFloat() * resources.displayMetrics.density).toInt()

/** Runs [work] with [executor], then [show] with its result on the main thread, unless the screen is gone. */
fun <T> Activity.runThenShow(
    executor: Executor,
    work: () -> T,
    show: (T) -> Unit,
) = executor.execute {
    val result = work()
    runOnUiThread { if (!isDestroyed) show(result) }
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
