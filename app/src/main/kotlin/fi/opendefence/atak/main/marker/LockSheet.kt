package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout
import fi.opendefence.atak.main.R

/**
 * A mark of mine in a feed Data Sync no longer lists as writable (screen 11): its owner keeps it up to date, and
 * nothing here changes it, so this phone never quietly differs from the feed. [copy], when given, offers Edit a copy:
 * a new mark, only here, with the same content.
 */
internal object LockSheet {
    fun show(
        context: Context,
        look: Look,
        feed: String,
        copy: (() -> Unit)?,
    ) {
        lateinit var sheet: Dialog
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.getString(R.string.lock_title, feed).uppercase()))
                addView(look.caption(context.getString(R.string.lock_owner)).apply { setTextColor(Color.WHITE) }, look.rowParams())
                val ok = look.chip(context.getString(R.string.ok), { sheet.dismiss() }, Look.Kind.STRONG)
                val buttons =
                    listOfNotNull(
                        copy?.let { then ->
                            look.chip(
                                context.getString(R.string.edit_copy),
                                look.once {
                                    sheet.dismiss()
                                    then()
                                },
                            )
                        },
                        ok,
                    )
                addView(look.grid(buttons, buttons.size), look.rowParams())
            }
        sheet = look.sheet(body, Look.ASK_WIDTH_DP)
    }
}
