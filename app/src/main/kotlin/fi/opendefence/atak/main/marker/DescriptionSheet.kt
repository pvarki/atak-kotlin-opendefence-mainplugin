package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.text.Editable
import android.text.InputFilter
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.Remarks
import java.util.Locale

/**
 * A mark's description, on its own sheet: a field of three to six wrapping lines with the keyboard up at once. The
 * keyboard's action key is Done, which keeps the text, as do the Done button, ✕, a pull down, Back (after it hides the
 * keyboard) and a touch beside the sheet; only Cancel throws away what was typed here, and it asks first when the text
 * changed.
 * Typing stops at 500 characters, a paste over that is cut, and control and format characters never get in.
 */
internal class DescriptionSheet(
    private val context: Context,
    private val look: Look,
) {
    /** Shows [initial]; [done] gets the text kept, cleaned. */
    fun show(
        initial: String,
        done: (String) -> Unit,
    ) {
        lateinit var sheet: Dialog
        var cancelled = false
        var cut = false
        val counter = look.caption()
        val field =
            EditText(context).apply {
                // Multi-line for the view, but the keyboard sees one line, so its action key is Done, not Enter.
                inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE
                setRawInputType(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)
                imeOptions = EditorInfo.IME_ACTION_DONE
                setHorizontallyScrolling(false)
                minLines = MIN_LINES
                maxLines = MAX_LINES
                gravity = Gravity.TOP or Gravity.START
                textSize = 16f // sp
                setTextColor(TEXT)
                background = null
                setPadding(look.dp(12), look.dp(10), look.dp(12), look.dp(10))
                filters = arrayOf(Clean { cut = true })
                setText(initial)
                setSelection(text.length)
            }
        val count = {
            val left = Remarks.left(field.text.length)
            counter.text = left?.let { String.format(Locale.ROOT, "%d", it) }.orEmpty()
            counter.setTextColor(if (cut) AGING else Look.MUTED)
        }
        field.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable) = count()
            },
        )
        field.setOnEditorActionListener(
            object : TextView.OnEditorActionListener {
                override fun onEditorAction(
                    v: TextView,
                    actionId: Int,
                    event: KeyEvent?,
                ): Boolean {
                    sheet.dismiss()
                    return true
                }
            },
        )
        count()
        val cancel = {
            if (field.text.toString() == initial) {
                cancelled = true
                sheet.dismiss()
            } else {
                look.confirm(
                    context.getString(R.string.discard_changes),
                    context.getString(R.string.keep),
                    context.getString(R.string.discard),
                ) {
                    cancelled = true
                    sheet.dismiss()
                }
            }
        }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.fieldRow(field))
                val foot =
                    LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(look.caption(context.getString(R.string.description_seen)), LinearLayout.LayoutParams(0, WRAP, 1f))
                        addView(counter)
                    }
                addView(foot, look.rowParams())
                val buttons =
                    listOf(
                        look.cancel(cancel),
                        look.chip(context.getString(R.string.done), { sheet.dismiss() }, Look.Kind.STRONG),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        sheet =
            look.sheet(
                body,
                Look.ASK_WIDTH_DP,
                context.getString(R.string.description),
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE,
                onClose = { if (!cancelled) done(Remarks.clean(field.text.toString())) },
            )
        field.requestFocus()
    }

    /** Keeps control and format characters out, and stops at [Remarks.MAX] characters; [cut] hears of a paste cut. */
    private class Clean(
        private val cut: () -> Unit,
    ) : InputFilter {
        override fun filter(
            source: CharSequence,
            start: Int,
            end: Int,
            dest: Spanned,
            dstart: Int,
            dend: Int,
        ): CharSequence? {
            val typed = source.subSequence(start, end).toString()
            val room = (Remarks.MAX - (dest.length - (dend - dstart))).coerceAtLeast(0)
            val clean = Remarks.clean(typed)
            var fit = clean.take(room)
            if (fit.isNotEmpty() && fit.last().isHighSurrogate()) fit = fit.dropLast(1)
            if (fit.length < clean.length) cut()
            return if (fit == typed) null else fit
        }
    }

    private companion object {
        const val MIN_LINES = 3
        const val MAX_LINES = 6
        const val TEXT = android.graphics.Color.WHITE
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}

/**
 * The popup's Description row: the mark's placing [dtg], muted and fixed, when it has one; then the label, muted, until
 * there is text, and then its first line.
 */
internal fun descriptionRow(
    context: Context,
    look: Look,
    dtg: String?,
    remarks: String,
    onClick: () -> Unit,
): View {
    val first = Remarks.firstLine(remarks)
    val text = if (first.isEmpty()) context.getString(R.string.description) else first
    val lead = "$PENCIL  "
    val row = SpannableString(lead + dtg?.let { "$it  " }.orEmpty() + text)
    dtg?.let { row.setSpan(ForegroundColorSpan(Look.MUTED), lead.length, lead.length + it.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    return look.lineRow(row, first.isNotEmpty(), onClick)
}

private const val PENCIL = "✎"
