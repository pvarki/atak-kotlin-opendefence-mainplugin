package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.Space
import android.widget.TextView
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Shape
import fi.opendefence.atak.main.R

/**
 * How ODMain's popups look: dark, rounded and flat, in iOS dark-mode colours, so they read as one designed thing on top
 * of ATAK. Every sheet, button and tile comes from here.
 */
internal class Look(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val density = context.resources.displayMetrics.density

    // The sheets on screen and their covers, the top one last.
    private val sheets = mutableListOf<Dialog>()
    private val open = mutableListOf<View>()

    // When a tap on a sheet last did something, or a sheet opened: the second tap of a double tap lands on what the
    // first one opened, wherever that tap was.
    private var tappedAt = 0L

    /**
     * Plain for most buttons, strong for the one that moves on, quiet for text on the sheet itself, destructive for
     * quiet red text that deletes, danger for the one red button that removes something for everyone.
     */
    enum class Kind { PLAIN, STRONG, QUIET, DESTRUCTIVE, DANGER }

    /** What a line's sample shows besides its stroke: a fighting position's teeth, an arrowhead, a route's ends. */
    enum class Mark { NONE, TEETH, ARROW, ENDS }

    fun dp(value: Int): Int = (value * density).toInt()

    /** Where a view goes over the map: the first layout above it that stacks its children, not the map's own parent. */
    fun mapHost(): ViewGroup? =
        generateSequence(MapView.getMapView().parent) { it.parent }
            .filterIsInstance<ViewGroup>()
            .firstOrNull { it is FrameLayout || it is RelativeLayout }

    /**
     * Shows [content] on a rounded dark sheet over the map, [widthDp] wide or the screen less a margin; [onClose] runs
     * when it closes, however it closes. Back or a touch beside it closes it only when [mayCancel] says so; it can ask
     * first instead.
     */
    fun sheet(
        content: View,
        widthDp: Int,
        mayCancel: (() -> Boolean)? = null,
        onClose: (() -> Unit)? = null,
    ): Dialog {
        val cover =
            Cover(context).apply {
                background = rounded(COVERED, 24)
                visibility = View.GONE
            }
        val card =
            FrameLayout(context).apply {
                background = rounded(SHEET, 24).apply { setStroke(dp(1), HAIRLINE) } // apart from a dark map
                val pad = dp(16)
                setPadding(pad, pad, pad, pad)
                addView(content)
            }
        val frame =
            FrameLayout(context).apply {
                addView(card)
                addView(cover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        // Typed as a Dialog, so the surface lock still sees the calls on it.
        val dialog: Dialog =
            object : Dialog(MapView.getMapView().context) {
                // A touch beside a sheet closes it, but not the second tap of a double tap, which can land beside the
                // sheet the first one opened or shrank.
                override fun onTouchEvent(event: MotionEvent): Boolean =
                    event.downTime - tappedAt < TAP_GUARD_MS || super.onTouchEvent(event)

                override fun cancel() {
                    if (mayCancel?.invoke() != false) super.cancel()
                }
            }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(frame)
        // A sheet over a sheet darkens the one beneath, so only one ever looks active; closing it lifts that again.
        open.lastOrNull()?.visibility = View.VISIBLE
        open.add(cover)
        sheets.add(dialog)
        dialog.setOnDismissListener(
            object : DialogInterface.OnDismissListener {
                override fun onDismiss(closed: DialogInterface) {
                    sheets.remove(dialog)
                    open.remove(cover)
                    open.lastOrNull()?.visibility = View.GONE
                    onClose?.invoke()
                    engine.busyChanged()
                }
            },
        )
        dialog.show()
        engine.busyChanged() // the card after Place waits behind a sheet
        tappedAt = SystemClock.uptimeMillis()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(dp(widthDp), MapView.getMapView().width - dp(24)), ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(DIM)
        }
        return dialog
    }

    /** Whether any ODMain sheet is on screen. */
    val showing: Boolean get() = sheets.isNotEmpty()

    /** Closes every sheet on screen, whoever opened it: when ODMain stops, none may outlive it. */
    fun dismissAll() = sheets.toList().forEach { it.dismiss() }

    /** A flat button; [selected] outlines it, e.g. modifiers that are set. One not [enabled] is greyed out. */
    fun chip(
        label: String,
        onClick: () -> Unit,
        kind: Kind = Kind.PLAIN,
        selected: Boolean = false,
        enabled: Boolean = true,
    ): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 15f // sp
            typeface = MEDIUM
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(44) // gloves
            minimumHeight = dp(44)
            minWidth = 0
            minimumWidth = 0
            stateListAnimator = null // flat, no Material shadow
            setTextColor(TEXT)
            background =
                when (kind) {
                    Kind.PLAIN -> pressable(SURFACE, 12, selected)
                    Kind.STRONG -> pressable(ACCENT, 12, selected)
                    Kind.DANGER -> pressable(RED, 12, selected)
                    Kind.QUIET, Kind.DESTRUCTIVE -> pressable(null, 12, selected)
                }
            if (kind == Kind.DESTRUCTIVE) setTextColor(RED)
            setPadding(dp(12), 0, dp(12), 0)
            if (enabled) setOnClickListener(click(onClick)) else alpha = DISABLED
        }

    /**
     * A setting in a popup, like an iOS cell: a small grey [caption] over its [value]. [selected] outlines it, when the
     * value is set.
     */
    fun cell(
        caption: String,
        value: String,
        onClick: () -> Unit,
        selected: Boolean = false,
        tint: Int = TEXT,
        dot: Boolean = false, // an unread dot after the caption, the same as on rows
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(64)
            background = pressable(SURFACE, 14, outlined = selected)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener(click(onClick))
            addView(
                TextView(context).apply {
                    text =
                        if (dot) {
                            SpannableString("${caption.uppercase()} $DOT").apply {
                                setSpan(ForegroundColorSpan(ACCENT), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        } else {
                            caption.uppercase()
                        }
                    textSize = 11f // sp
                    letterSpacing = 0.08f
                    setTextColor(MUTED)
                    gravity = Gravity.CENTER
                    maxLines = 1
                },
            )
            addView(
                TextView(context).apply {
                    text = value
                    textSize = 16f // sp
                    typeface = MEDIUM
                    setTextColor(tint)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }

    /** A small round-ended button for one short value, e.g. the size mark above the symbol. [muted] greys a placeholder. */
    fun pill(
        text: String,
        onClick: () -> Unit,
        muted: Boolean = false,
    ): Button =
        chip(text, onClick).apply {
            textSize = if (muted) 13f else 18f // sp
            if (muted) setTextColor(MUTED)
            minHeight = dp(34)
            minimumHeight = dp(34)
            background = pressable(SURFACE, 17)
            setPadding(dp(18), 0, dp(18), 0)
        }

    /**
     * A symbol to tap, on a card: its icon, [iconDp] large, with [label] under it if there is one. [hero] is the one
     * symbol a popup is about: a larger card and a white label.
     */
    fun tile(
        sidc: String,
        label: String,
        iconDp: Int,
        hero: Boolean = false,
        selected: Boolean = false,
        icon: Drawable? = null,
        onClick: () -> Unit,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = pressable(SURFACE, if (hero) 20 else 14, outlined = selected)
            if (hero) setPadding(dp(8), dp(12), dp(8), dp(12)) else setPadding(dp(6), dp(8), dp(6), dp(8))
            setOnClickListener(click(onClick))
            // One box height for every symbol, size mark or not, so tiles in a row line up.
            val image =
                ImageView(context).apply {
                    setImageDrawable(icon ?: engine.icon(sidc, dp(iconDp)))
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }
            addView(image, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(iconDp * ICON_BOX_PERCENT / 100)))
            if (label.isNotEmpty()) {
                val text =
                    TextView(context).apply {
                        text = label
                        gravity = Gravity.CENTER
                        textSize = if (hero) 15f else 12f // sp
                        setTextColor(if (hero) TEXT else MUTED)
                        if (hero) maxLines = 2 else setLines(2) // cards in a row keep one height
                        ellipsize = TextUtils.TruncateAt.END
                    }
                addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

    /**
     * A list row: a symbol and a [title], a grey [subtitle] under it if given, and a muted [detail] at the end, e.g.
     * how many units are under it or a state. A tap on the row is [onClick]; with [onOpen], a wide chevron at the end
     * opens what is under it instead, big enough for gloves. [selected] outlines the current choice; a row not
     * [enabled] is greyed out and does nothing.
     */
    fun row(
        sidc: String,
        title: String,
        selected: Boolean,
        onClick: () -> Unit,
        onOpen: (() -> Unit)?,
        detail: String? = null,
        subtitle: String? = null,
        enabled: Boolean = true,
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            background = pressable(SURFACE, 12, outlined = selected)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            if (enabled) setOnClickListener(click(onClick)) else alpha = DISABLED
            addView(symbol(sidc), LinearLayout.LayoutParams(dp(ROW_ICON_DP + 16), dp(ROW_ICON_DP + 12)))
            val name = rowTitle(title, TEXT)
            val text =
                if (subtitle == null) {
                    name
                } else {
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(name)
                        addView(caption(subtitle).apply { setPadding(dp(12), 0, dp(8), 0) })
                    }
                }
            addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            detail?.let { addView(rowDetail(it)) }
            onOpen?.let { open ->
                val chevron =
                    TextView(context).apply {
                        this.text = "›"
                        textSize = 28f // sp
                        gravity = Gravity.CENTER
                        setTextColor(MUTED)
                        background = pressable(RAISED, 10)
                        if (enabled) setOnClickListener(click(open))
                    }
                addView(chevron, LinearLayout.LayoutParams(dp(64), dp(48)))
            }
        }

    /**
     * A list row with a [glyph] where a symbol would be: a [title], a grey [subtitle] under it if given, and a muted
     * [detail] at the end. One [muted] is drawn faint but keeps its tap, which says why; [strong] fills it with the
     * accent, as the one row a sheet is for.
     */
    fun glyphRow(
        glyph: String,
        title: String,
        detail: String?,
        onClick: () -> Unit,
        muted: Boolean = false,
        strong: Boolean = false,
        subtitle: String? = null,
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (strong) STRONG_ROW_DP else 56)
            background = pressable(if (strong) ACCENT else SURFACE, 12)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener(click(onClick))
            if (muted) alpha = DISABLED
            val mark =
                TextView(context).apply {
                    text = glyph
                    textSize = 20f // sp
                    gravity = Gravity.CENTER
                    setTextColor(TEXT)
                }
            addView(mark, LinearLayout.LayoutParams(dp(ROW_ICON_DP + 8), ViewGroup.LayoutParams.WRAP_CONTENT))
            val words =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(rowTitle(title, TEXT))
                    subtitle?.let { addView(caption(it).apply { if (strong) setTextColor(TEXT) }) }
                }
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            detail?.let { addView(rowDetail(it)) }
        }

    /** A 1 dp line across a sheet, between what it lists and the one row under the thumb. */
    fun hairline(): View = View(context).apply { setBackgroundColor(HAIRLINE) }

    /** The parts of an [itemRow] that change in place: its words, arrow and read dot, never its place in the list. */
    class ItemRow(
        val view: View,
        val title: TextView,
        val caption: TextView,
        val arrow: TextView,
        val distance: TextView,
        val dot: View,
    )

    /**
     * A row for one item in a list, the whole row its target: a read dot, its [icon], a one-line title over a muted
     * caption, then an arrow and a distance. [outline] draws its edge in that colour, e.g. a close enemy's red. No
     * chevron, no swipe and no long press.
     */
    fun itemRow(
        icon: Drawable?,
        outline: Int?,
        onClick: () -> Unit,
    ): ItemRow {
        val dot =
            View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL }.apply { setColor(ACCENT) }
                visibility = View.INVISIBLE
            }
        val image =
            ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
        val title = line(17f, TEXT, MEDIUM)
        val caption = line(14f, MUTED, null)
        val arrow = line(17f, TEXT, MEDIUM).apply { gravity = Gravity.CENTER }
        val distance = line(15f, TEXT, MEDIUM)
        val text =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(caption)
            }
        val view =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(ITEM_ROW_DP)
                background = pressable(SURFACE, 12, stroke = outline)
                setPadding(dp(8), dp(6), dp(12), dp(6))
                setOnClickListener(click(onClick))
                addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) })
                addView(image, LinearLayout.LayoutParams(dp(ROW_ICON_DP), dp(ROW_ICON_DP)))
                addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                addView(arrow, LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(distance)
            }
        return ItemRow(view, title, caption, arrow, distance, dot)
    }

    // One line of text at [sp], cut with an ellipsis.
    private fun line(
        sp: Float,
        colour: Int,
        face: Typeface?,
    ) = TextView(context).apply {
        textSize = sp
        setTextColor(colour)
        face?.let { typeface = it }
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    /**
     * A dashed row for what one tap would add: its symbol, its [title] in accent and a muted [detail], e.g. “like 4J”.
     * A tap is [onAdd]; the wide ⋯ at the end is [onMore], for something else.
     */
    fun ghostRow(
        sidc: String,
        title: String,
        detail: String?,
        onAdd: () -> Unit,
        onMore: () -> Unit,
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            background = pressable(null, 12, dashed = true)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener(click(onAdd))
            addView(symbol(sidc), LinearLayout.LayoutParams(dp(ROW_ICON_DP + 16), dp(ROW_ICON_DP + 12)))
            addView(rowTitle(title, ACCENT), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            detail?.let { addView(rowDetail(it)) }
            val more =
                TextView(context).apply {
                    this.text = "⋯"
                    textSize = 22f // sp
                    gravity = Gravity.CENTER
                    setTextColor(TEXT)
                    background = pressable(RAISED, 10)
                    setOnClickListener(click(onMore))
                }
            addView(more, LinearLayout.LayoutParams(dp(64), dp(48)))
        }

    /**
     * [action], run by the first call only: a button that adds or commits stays one change, however often a glove
     * taps it before its sheet redraws or closes.
     */
    fun once(action: () -> Unit): () -> Unit {
        var done = false
        return {
            if (!done) {
                done = true
                action()
            }
        }
    }

    /** [row], a [fieldRow], outlined in red while what it holds cannot be used. */
    fun markError(
        row: View,
        error: Boolean,
    ) {
        row.background = rounded(SURFACE, 12).apply { if (error) setStroke(dp(2), RED) }
    }

    private fun symbol(sidc: String) =
        ImageView(context).apply {
            setImageDrawable(engine.icon(sidc, dp(ROW_ICON_DP)))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

    private fun rowTitle(
        title: String,
        colour: Int,
    ) = TextView(context).apply {
        this.text = title
        textSize = 17f // sp
        typeface = MEDIUM
        setTextColor(colour)
        setPadding(dp(12), 0, dp(8), 0)
    }

    private fun rowDetail(detail: String) =
        TextView(context).apply {
            this.text = detail
            textSize = 14f // sp
            setTextColor(MUTED)
            maxLines = 1
            setPadding(0, 0, dp(12), 0)
        }

    /** A round spot of [colour], [sizeDp] across, as ATAK draws a coloured point. */
    fun dot(
        colour: Int,
        sizeDp: Int = DOT_DP,
    ): Drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colour)
            setStroke(dp(2), Color.WHITE)
            setSize(dp(sizeDp), dp(sizeDp))
        }

    /** The background of a small card on the map, e.g. the pen's gesture hint. */
    fun card(): Drawable = rounded(SHEET, 16).apply { setStroke(dp(1), HAIRLINE) }

    /**
     * Like [tile], for an item with no APP-6D icon: a sample of its stroke, a line or the outline of an area, in
     * [style] (solid, dashed or dotted).
     */
    fun strokeTile(
        area: Boolean,
        style: Int,
        label: String,
        iconDp: Int,
        hero: Boolean = false,
        selected: Boolean = false,
        colour: Int = ACCENT,
        mark: Mark = Mark.NONE,
        onClick: () -> Unit,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = pressable(SURFACE, if (hero) 20 else 14, outlined = selected)
            if (hero) setPadding(dp(8), dp(12), dp(8), dp(12)) else setPadding(dp(6), dp(8), dp(6), dp(8))
            setOnClickListener(click(onClick))
            addView(
                StrokeSample(context).apply {
                    this.area = area
                    this.mark = mark
                    stroke(dp(3).toFloat(), style, colour)
                },
                LinearLayout.LayoutParams(
                    dp(iconDp),
                    dp(iconDp * ICON_BOX_PERCENT / 100),
                ),
            )
            val text =
                TextView(context).apply {
                    this.text = label
                    gravity = Gravity.CENTER
                    textSize = if (hero) 15f else 12f // sp
                    setTextColor(if (hero) TEXT else MUTED)
                    if (hero) maxLines = 2 else setLines(2)
                    ellipsize = TextUtils.TruncateAt.END
                }
            addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

    /** Headed groups of cells in one scrolling sheet body: a heading, then its cells in rows of [columns]. */
    fun sections(
        groups: List<Pair<String, List<View>>>,
        columns: Int,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            groups.filter { it.second.isNotEmpty() }.forEach { (heading, cells) ->
                addView(caption(heading.uppercase()), rowParams())
                addView(grid(cells, columns))
            }
        }

    /** A segmented control, like iOS: the selected option is the knob, filled with its colour. [enabled] greys the rest. */
    fun segmented(
        options: List<Pair<String, Int>>,
        selected: Int,
        enabled: (Int) -> Boolean = { true },
        toggles: Boolean = false, // a tap on the selected option clears it: an optional choice
        onSelect: (Int) -> Unit,
    ): View {
        val track =
            LinearLayout(context).apply {
                background = rounded(SURFACE, 12)
                setPadding(dp(3), dp(3), dp(3), dp(3))
            }
        options.forEachIndexed { index, (label, colour) ->
            val on = index == selected
            val knob =
                TextView(context).apply {
                    text = label
                    textSize = 15f // sp
                    typeface = MEDIUM
                    gravity = Gravity.CENTER
                    minHeight = dp(38)
                    setTextColor(if (on) Color.BLACK else MUTED)
                    if (on) background = rounded(colour, 10)
                    if (enabled(index)) setOnClickListener(click { if (!on || toggles) onSelect(index) }) else alpha = DISABLED
                }
            track.addView(knob, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return track
    }

    /**
     * Asks for one line of text on its own sheet, starting from [initial]; OK hands it to [accept], which keeps the
     * sheet open by returning false.
     */
    fun ask(
        hint: String,
        initial: String,
        accept: (String) -> Boolean,
    ) {
        val input =
            field(hint).apply {
                setText(initial)
                inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
        lateinit var sheet: Dialog
        val buttons =
            listOf(
                chip(context.getString(R.string.cancel), { sheet.dismiss() }),
                chip(context.getString(R.string.ok), { if (accept(input.text.toString().trim())) sheet.dismiss() }, Kind.STRONG),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(fieldRow(input))
                addView(grid(buttons, 2))
            }
        sheet = sheet(body, ASK_WIDTH_DP)
    }

    /** Asks [question] on its own sheet: [keep] closes it, [drop] closes it and runs [onDrop]. */
    fun confirm(
        question: String,
        keep: String,
        drop: String,
        onDrop: () -> Unit,
    ) {
        lateinit var sheet: Dialog
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(caption(question).apply { setTextColor(TEXT) })
                val buttons =
                    listOf(
                        chip(keep, { sheet.dismiss() }),
                        chip(
                            drop,
                            once {
                                sheet.dismiss()
                                onDrop()
                            },
                            Kind.DESTRUCTIVE,
                        ),
                    )
                addView(grid(buttons, 2), rowParams())
            }
        sheet = sheet(body, ASK_WIDTH_DP)
    }

    /**
     * A full-width one-line row that never changes height, so nothing below it moves: [text] muted while [set] is
     * false, white and outlined in accent once it is.
     */
    fun lineRow(
        text: String,
        set: Boolean,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 16f // sp
            setTextColor(if (set) TEXT else MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            height = dp(44) // gloves
            background = pressable(SURFACE, 12, outlined = set)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener(click(onClick))
        }

    /** A text field on a sheet: rounded, no underline. */
    fun field(hint: String): EditText =
        EditText(context).apply {
            this.hint = hint
            setSingleLine()
            textSize = 16f // sp
            setTextColor(TEXT)
            setHintTextColor(MUTED)
            background = null
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

    /** A rounded field row: an optional fixed [prefix] before [field], e.g. the stamp before a name. */
    fun fieldRow(
        field: EditText,
        prefix: TextView? = null,
    ): LinearLayout =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(SURFACE, 12)
            prefix?.let { addView(it) }
            addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }

    /** Small grey text; [mono] for codes such as the stamp. */
    fun caption(
        text: String = "",
        mono: Boolean = false,
    ): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 14f // sp
            setTextColor(MUTED)
            if (mono) typeface = Typeface.MONOSPACE
            setPadding(dp(12), 0, 0, 0)
        }

    /** [cells] in rows of [columns], all as wide; a short last row keeps the same cell width. */
    fun grid(
        cells: List<View>,
        columns: Int,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            cells.chunked(columns).forEach { chunk ->
                val line =
                    LinearLayout(context).apply { isBaselineAligned = false }
                chunk.forEach { line.addView(it, cellParams(1f)) }
                repeat(columns - chunk.size) { line.addView(Space(context), cellParams(1f)) } // margins and all
                addView(line, rowParams())
            }
        }

    /** A full-width row on a sheet, a little apart from the one above; [wrap] keeps it as wide as its content. */
    fun rowParams(wrap: Boolean = false) =
        LinearLayout
            .LayoutParams(
                if (wrap) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }

    /** A cell in a row, sharing its width by [weight]. */
    fun cellParams(weight: Float) =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight).apply {
            val m = dp(4)
            setMargins(m, 0, m, 0)
        }

    /** [then] on a tap; on a sheet, not within [TAP_GUARD_MS] of the last tap there or of a sheet opening. */
    private fun click(then: () -> Unit) =
        object : View.OnClickListener {
            override fun onClick(v: View) {
                if (sheets.any { it.window?.peekDecorView() === v.rootView }) {
                    val now = SystemClock.uptimeMillis()
                    if (now - tappedAt < TAP_GUARD_MS) return
                    tappedAt = now
                }
                then()
            }
        }

    /**
     * [fill] with a touch ripple; null is transparent until pressed. [outlined] marks the current choice; [dashed] is
     * the outline of something not there yet.
     */
    private fun pressable(
        fill: Int?,
        radius: Int,
        outlined: Boolean = false,
        dashed: Boolean = false,
        stroke: Int? = null,
    ): Drawable {
        val content = fill?.let { rounded(it, radius) } ?: rounded(Color.TRANSPARENT, radius)
        if (outlined) content.setStroke(dp(2), ACCENT)
        stroke?.let { content.setStroke(dp(2), it) }
        if (dashed) content.setStroke(dp(2), MUTED, dp(DASH_DP).toFloat(), dp(DASH_DP).toFloat())
        return RippleDrawable(ColorStateList.valueOf(RIPPLE), content, rounded(Color.WHITE, radius))
    }

    private fun rounded(
        colour: Int,
        radius: Int,
    ) = GradientDrawable().apply {
        setColor(colour)
        cornerRadius = dp(radius).toFloat()
    }

    companion object {
        // iOS dark mode: background, secondary and tertiary fills, labels and system blue.
        private val SHEET = Color.rgb(0x1C, 0x1C, 0x1E)
        private val SURFACE = Color.rgb(0x2C, 0x2C, 0x2E)
        private val HAIRLINE = Color.rgb(0x3A, 0x3A, 0x3C)
        private val RAISED = Color.rgb(0x3A, 0x3A, 0x3C)
        private val RIPPLE = Color.argb(0x40, 0xFF, 0xFF, 0xFF)
        private val TEXT = Color.WHITE
        private val MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private const val DIM = 0.45f
        private const val DISABLED = 0.35f
        private const val ICON_BOX_PERCENT = 135 // room for the size mark above the frame
        private const val ROW_ICON_DP = 32
        private const val ITEM_ROW_DP = 72
        private const val STRONG_ROW_DP = 64
        private const val DOT = "●"
        private const val TAP_GUARD_MS = 600L // a gloved double tap, with room to spare
        private const val DASH_DP = 6
        val MUTED = Color.rgb(0x8E, 0x8E, 0x93)
        val ACCENT = Color.rgb(0x0A, 0x84, 0xFF)
        val RED = Color.rgb(0xFF, 0x45, 0x3A) // iOS dark-mode red: text that deletes, a name that cannot be used
        val LIGHT = Color.rgb(0xF2, 0xF2, 0xF7) // a neutral knob
        const val DOT_DP = 22
        val COVERED = Color.argb(0x8C, 0, 0, 0) // a sheet under another one
        const val ASK_WIDTH_DP = 360
    }
}

/**
 * Darkens a sheet while another is on top. It takes no room of its own, so the sheet keeps its size; the frame then
 * stretches it exactly over the sheet.
 */
private class Cover(
    context: Context,
) : View(context) {
    override fun onMeasure(
        widthSpec: Int,
        heightSpec: Int,
    ) {
        val exact = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY && MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
        if (exact) super.onMeasure(widthSpec, heightSpec) else setMeasuredDimension(0, 0)
    }
}

/** A sample of a stroke: a gentle line, or the outline of an area, solid, dashed or dotted. */
private class StrokeSample(
    context: Context,
) : View(context) {
    var area = false
    var mark = Look.Mark.NONE
    private val path = Path()
    private val ink =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Look.ACCENT
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

    /** The stroke's [width] in pixels, ATAK's basic line [style] and its [colour]. */
    fun stroke(
        width: Float,
        style: Int,
        colour: Int,
    ) {
        ink.color = colour
        ink.strokeWidth = width
        ink.pathEffect =
            when (style) {
                Shape.BASIC_LINE_STYLE_DASHED -> DashPathEffect(floatArrayOf(width * 4, width * 3), 0f)
                Shape.BASIC_LINE_STYLE_DOTTED -> DashPathEffect(floatArrayOf(width, width * 2.5f), 0f)
                else -> null
            }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        path.reset()
        if (area) {
            path.moveTo(w * 0.2f, h * 0.3f)
            path.lineTo(w * 0.75f, h * 0.2f)
            path.lineTo(w * 0.85f, h * 0.7f)
            path.lineTo(w * 0.3f, h * 0.8f)
            path.close()
        } else if (mark == Look.Mark.TEETH) { // teeth ahead, and a stroke at each end along its limits
            path.moveTo(w * 0.05f, h * 0.2f)
            path.lineTo(w * 0.15f, h * 0.75f)
            for (i in 0 until TEETH) {
                val x = w * (0.2f + i * 0.17f)
                path.lineTo(x, h * 0.75f)
                path.lineTo(x + w * 0.04f, h * 0.5f)
                path.lineTo(x + w * 0.08f, h * 0.75f)
            }
            path.lineTo(w * 0.85f, h * 0.75f)
            path.lineTo(w * 0.95f, h * 0.2f)
        } else if (mark == Look.Mark.ARROW) {
            path.moveTo(w * 0.1f, h * 0.75f)
            path.lineTo(w * 0.88f, h * 0.3f)
            path.lineTo(w * 0.66f, h * 0.3f)
            path.moveTo(w * 0.88f, h * 0.3f)
            path.lineTo(w * 0.8f, h * 0.55f)
        } else {
            path.moveTo(w * 0.1f, h * 0.65f)
            path.cubicTo(w * 0.35f, h * 0.25f, w * 0.6f, h * 0.85f, w * 0.9f, h * 0.4f)
        }
        canvas.drawPath(path, ink)
        if (mark == Look.Mark.ENDS) { // a route's start and end points
            canvas.drawCircle(w * 0.1f, h * 0.65f, ink.strokeWidth * 1.6f, ink)
            canvas.drawCircle(w * 0.9f, h * 0.4f, ink.strokeWidth * 1.6f, ink)
        }
    }

    private companion object {
        const val TEETH = 4
    }
}
