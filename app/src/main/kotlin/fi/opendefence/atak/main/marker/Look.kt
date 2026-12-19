package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.method.DigitsKeyListener
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Shape
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.MapArea
import fi.opendefence.atak.main.core.inbox.Tone
import fi.opendefence.atak.main.core.inbox.ToneColours
import fi.opendefence.atak.main.core.sheet.swipeDismisses
import fi.opendefence.atak.main.core.sheet.wordFitSize
import kotlin.math.abs
import kotlin.math.ceil

/**
 * How ODMain's popups look: dark, rounded and flat, in iOS dark-mode colours, so they read as one designed thing on top
 * of ATAK. Every sheet, button and tile comes from here.
 */
internal class Look(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    /** The screen's px to the dp. */
    val density = context.resources.displayMetrics.density

    // The sheets on screen and their covers, the top one last.
    private val sheets = mutableListOf<Dialog>()
    private val open = mutableListOf<View>()
    private val titles = HashMap<Dialog, TextView>()
    private val frames = HashMap<Dialog, SwipeFrame>()

    // Views outside a sheet whose taps are guarded as a sheet's are: a pane whose page changes under the finger.
    private val guarded = mutableListOf<View>()

    // When a tap on a sheet last did something, or a sheet opened: the second tap of a double tap lands on what the
    // first one opened, wherever that tap was.
    private var tappedAt = 0L

    /**
     * Plain for most buttons, strong for the one that moves on, quiet for text on the sheet itself, destructive for the one
     * style of what deletes or removes, red words on a plain button, cancel for Cancel, plain on every sheet. Plain, destructive and
     * cancel fill with the family hairline grey, which shows on a card, whose own colour is Surface.
     */
    enum class Kind { PLAIN, STRONG, QUIET, DESTRUCTIVE, CANCEL }

    /** What a line's sample shows besides its stroke: a fighting position's teeth, an arrowhead, a route's ends. */
    enum class LineEnd { NONE, TEETH, ARROW, ENDS }

    fun dp(value: Int): Int = (value * density).toInt()

    /** Where a view goes over the map: the first layout above it that stacks its children, not the map's own parent. */
    fun mapHost(): ViewGroup? =
        generateSequence(MapView.getMapView().parent) { it.parent }
            .filterIsInstance<ViewGroup>()
            .firstOrNull { it is FrameLayout || it is RelativeLayout }

    /**
     * Shows [content] on a rounded dark sheet over the map, [widthDp] wide or the screen less a margin, under a header:
     * a grabber, [title], [top] if any, and ✕. ✕, Back, a pull down and a touch beside it all cancel it, which closes it
     * only when [mayCancel] says so; it can ask first instead. [onClose] runs when it closes, however it closes.
     * [keyboard] is the window's soft input state, e.g. hidden until a field is tapped. The title is a [heading].
     *
     * Where the screen has room for its [wide] form (a phone on its side), the sheet is [wideDp] wide, without the margin
     * above and below it; [onTurn] runs when turning the phone changes that while the sheet is open. A sheet [alone] on
     * screen hides the one beneath it while it is open, so the two never look stacked, and shows it again as it closes.
     * A [low] sheet sits at the bottom of the screen instead of its middle, where the map above it stays in view; not in
     * its wide form, on a phone's side, where it lies in the middle over the map.
     */
    fun sheet(
        content: View,
        widthDp: Int,
        title: String? = null,
        keyboard: Int = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED,
        wideDp: Int = widthDp,
        top: View? = null,
        onTurn: (() -> Unit)? = null,
        alone: Boolean = false,
        low: Boolean = false,
        mayCancel: (() -> Boolean)? = null,
        onClose: (() -> Unit)? = null,
    ): Dialog {
        // Typed as a Dialog, so the surface lock still sees the calls on it.
        val dialog: Dialog =
            object : Dialog(MapView.getMapView().context) {
                override fun cancel() {
                    if (mayCancel?.invoke() != false) super.cancel()
                }
            }
        val cover =
            Cover(context).apply {
                background = rounded(COVERED, 24)
                visibility = View.GONE
            }
        val titled = heading(title.orEmpty()) // never cut, so a question in it reads whole
        val header = header(titled, top) { dialog.cancel() }
        val card =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(SHEET, 24).apply { setStroke(dp(1), HAIRLINE) } // apart from a dark map
                val pad = dp(PAD_DP)
                setPadding(pad, dp(GRABBER_TOP_DP), pad, pad)
                addView(header)
                addView(content)
            }
        // The card and its cover move together, so a sheet pulled down stays dimmed while another is on top.
        val box =
            FrameLayout(context).apply {
                addView(card)
                addView(cover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        // The window is the whole screen, so the card can follow a finger down past where it sat.
        val frame =
            SwipeFrame(
                box,
                header,
                widthDp,
                wideDp,
                onTurn,
                slides = mayCancel == null,
                low = low,
                // A touch beside a sheet closes it, but not the second tap of a double tap, which can land beside the
                // sheet the first one opened or shrank.
                onBeside = { downTime -> if (downTime - tappedAt >= TAP_GUARD_MS) dialog.cancel() },
                onPulled = {
                    tappedAt = SystemClock.uptimeMillis() // a quick next tap is not for the sheet below
                    dialog.cancel()
                },
            )
        // The frame sets the width and the room above and below as it measures.
        frame.addView(
            box,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(frame)
        // A sheet over a sheet darkens the one beneath, so only one ever looks active; closing it lifts that again.
        val beneath = sheets.lastOrNull()?.takeIf { alone }
        open.lastOrNull()?.visibility = View.VISIBLE
        open.add(cover)
        sheets.add(dialog)
        titles[dialog] = titled
        frames[dialog] = frame
        dialog.setOnDismissListener(
            object : DialogInterface.OnDismissListener {
                override fun onDismiss(closed: DialogInterface) {
                    sheets.remove(dialog)
                    titles.remove(dialog)
                    frames.remove(dialog)
                    open.remove(cover)
                    open.lastOrNull()?.visibility = View.GONE
                    // Back, unless it closed too: a hidden dialog is never isShowing, but its window stays until it closes.
                    if (beneath?.window?.decorView?.isAttachedToWindow == true) beneath.show()
                    onClose?.invoke()
                    engine.busyChanged()
                }
            },
        )
        // Before show: the window asks for the keyboard, or not, as it gains focus. Android pans or resizes it above it.
        dialog.window?.setSoftInputMode(keyboard)
        dialog.show()
        engine.busyChanged() // the card after Place waits behind a sheet
        tappedAt = SystemClock.uptimeMillis()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setDimAmount(DIM)
        }
        beneath?.hide() // its window and its dim, until this one closes
        return dialog
    }

    /**
     * Where [sheet]'s card is on the screen now, in pixels from the screen's top-left corner; null where it is not laid
     * out yet or is not one of the sheets on screen.
     */
    fun area(sheet: Dialog): MapArea? = frames[sheet]?.area()

    /** A new [title] in [sheet]'s header, e.g. a count that changed; null takes it away, and the top view has its room. */
    fun retitle(
        sheet: Dialog,
        title: String?,
    ) {
        titles[sheet]?.apply {
            text = title.orEmpty()
            visibility = if (title == null) View.GONE else View.VISIBLE
        }
    }

    /**
     * Keeps [sheet]'s top where it is, while [keep], as what it shows grows or shrinks, e.g. under the finger on the
     * slider that changed it; it grows downward, as far as the screen lets it. A `low` sheet already rests on the bottom
     * edge, so it grows upward instead, its top rising by what it grew. Else it lies in the middle again, or at the
     * bottom for a sheet that is `low`, upright.
     */
    fun keepTop(
        sheet: Dialog,
        keep: Boolean,
    ) {
        frames[sheet]?.keepTop(keep)
    }

    // A sheet's header: a grabber to pull it down by, then [title], [top] and ✕, which [close]s it as Back does.
    private fun header(
        title: TextView,
        top: View?,
        close: () -> Unit,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val grabber = View(context).apply { background = rounded(MUTED, GRABBER_HEIGHT_DP) }
            addView(
                grabber,
                LinearLayout.LayoutParams(dp(GRABBER_WIDTH_DP), dp(GRABBER_HEIGHT_DP)).apply { gravity = Gravity.CENTER_HORIZONTAL },
            )
            val wide = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(titleRow(title, null, close, top), wide)
        }

    // A header's one row: [leading], if any, then [title], [trailing], if any and shown, as wide, and ✕, which [close]s.
    private fun titleRow(
        title: TextView,
        leading: View?,
        close: () -> Unit,
        trailing: View? = null,
    ): LinearLayout =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(TARGET_DP)
            leading?.let { addView(it) }
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            trailing?.let {
                val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                params.topMargin = dp(TRAILING_GAP_DP) // clear of the grabber above and the rows below
                params.bottomMargin = dp(TRAILING_GAP_DP)
                params.marginEnd = dp(8)
                addView(it, params)
            }
            addView(cross(close), LinearLayout.LayoutParams(dp(TARGET_DP), dp(TARGET_DP)))
        }

    /** ✕, which [close]s a sheet, a pane or a card on the map, named for TalkBack and as wide as a gloved finger. */
    fun cross(
        close: () -> Unit,
        kind: Kind = Kind.QUIET,
    ): Button {
        val words = context.getString(R.string.close) // the plugin's words, not the button's context
        return chip(CROSS, close, kind).apply {
            contentDescription = words
            setPadding(0, 0, 0, 0)
            minWidth = dp(TARGET_DP)
            minimumWidth = dp(TARGET_DP)
        }
    }

    /**
     * The header of a page in ATAK's pane, one row: ‹ and the title of the page before, [back], when there is one,
     * which runs [onBack]; then [title], a [heading] as a sheet's, and ✕, which [close]s the pane.
     */
    fun paneHeader(
        title: String,
        back: String?,
        onBack: () -> Unit,
        close: () -> Unit,
    ): View {
        val titled =
            heading(title).apply {
                maxLines = 2 // a page's title is short; a long one is cut, never the header taller
                ellipsize = TextUtils.TruncateAt.END
            }
        return titleRow(titled, back?.let { chip("‹ $it", onBack, Kind.QUIET).apply { maxLines = 1 } }, close)
    }

    /** The background of ATAK's pane under a page: the sheet's colour, edge to edge, since no theme lies under it. */
    fun paneBackground(): Drawable = ColorDrawable(SHEET)

    /**
     * Guards taps on [root] and everything in it as a sheet's are, until [unguard]: e.g. a pane's pages. Like a sheet
     * opening, it arms the guard, so the second tap of a double tap that showed [root] does nothing on it.
     */
    fun guard(root: View) {
        if (root !in guarded) guarded.add(root)
        tappedAt = SystemClock.uptimeMillis()
    }

    /** Stops guarding [root], e.g. when its pane goes. */
    fun unguard(root: View) {
        guarded.remove(root)
    }

    /** Whether any ODMain sheet is on screen. */
    val showing: Boolean get() = sheets.isNotEmpty()

    /** Closes every sheet on screen, whoever opened it: when ODMain stops, none may outlive it. */
    fun dismissAll() = sheets.toList().forEach { it.dismiss() }

    /**
     * A flat button; [selected] outlines it, e.g. modifiers that are set. One not [enabled] is greyed out. A [glyph] goes before
     * its words.
     */
    fun chip(
        label: CharSequence,
        onClick: () -> Unit,
        kind: Kind = Kind.PLAIN,
        selected: Boolean = false,
        enabled: Boolean = true,
        glyph: Drawable? = null,
    ): Button = chip(Button(context), label, onClick, kind, selected, enabled, glyph)

    /**
     * A chip for a row that shares its width among several, e.g. a card's: its words stay on one line, 6 dp of padding across,
     * and shrink from 15 sp down to 75 % of that until they fit, so they are never cut while there is room at that size. Give
     * it a weight of 1 and a width of 0.
     */
    fun fitChip(
        label: CharSequence,
        onClick: () -> Unit,
        kind: Kind = Kind.PLAIN,
    ): Button =
        chip(FitChip(context), label, onClick, kind, selected = false, enabled = true, glyph = null).apply {
            maxLines = 1
            setPadding(dp(FIT_PAD_DP), 0, dp(FIT_PAD_DP), 0)
        }

    private fun chip(
        button: Button,
        label: CharSequence,
        onClick: () -> Unit,
        kind: Kind,
        selected: Boolean,
        enabled: Boolean,
        glyph: Drawable?,
    ): Button =
        button.apply {
            text = label
            isAllCaps = false
            textSize = 15f // sp
            typeface = MEDIUM
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(TARGET_DP)
            minimumHeight = dp(TARGET_DP)
            minWidth = 0
            minimumWidth = 0
            stateListAnimator = null // flat, no Material shadow
            setTextColor(TEXT)
            background =
                when (kind) {
                    Kind.PLAIN, Kind.DESTRUCTIVE, Kind.CANCEL -> pressable(HAIRLINE, 12, selected)
                    Kind.STRONG -> pressable(ACCENT, 12, selected)
                    Kind.QUIET -> pressable(null, 12, selected)
                }
            if (kind == Kind.DESTRUCTIVE) setTextColor(RED)
            setPadding(dp(12), 0, dp(12), 0)
            glyph?.let {
                setCompoundDrawablesRelativeWithIntrinsicBounds(it, null, null, null)
                compoundDrawablePadding = dp(8)
            }
            isSelected = selected // TalkBack says so; nothing draws differently
            if (enabled) {
                setOnClickListener(click(onClick))
            } else {
                alpha = DISABLED
                isEnabled = false // TalkBack says it is off, not a button to press
            }
        }

    /** [onClick] on a tap of [view], guarded as every ODMain control's tap is: e.g. a drawn view that hit-tests its own taps. */
    fun onTap(
        view: View,
        onClick: () -> Unit,
    ) = view.setOnClickListener(click(onClick))

    /** Cancel, the same on every sheet and map card: a plain button, white words. */
    fun cancel(onClick: () -> Unit): Button = chip(context.getString(R.string.cancel), onClick, Kind.CANCEL)

    /**
     * A setting in a popup, like an iOS cell: a small grey [caption], as written, over its [value], in up to [lines]
     * lines. [selected] outlines it, when the value is set. [slim], it is as tall as a segmented control, to take one's
     * place.
     */
    fun cell(
        caption: String,
        value: String,
        onClick: () -> Unit,
        selected: Boolean = false,
        tint: Int = TEXT,
        dot: Boolean = false, // an unread dot after the caption, the same as on rows
        lines: Int = 1,
        slim: Boolean = false,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(if (slim) KNOB_DP + 2 * TRACK_PAD_DP else 64)
            background = pressable(SURFACE, 14, outlined = selected)
            val pad = dp(if (slim) 2 else 8)
            setPadding(dp(10), pad, dp(10), pad)
            setOnClickListener(click(onClick))
            addView(
                TextView(context).apply {
                    text = if (dot) dotted(caption) else caption
                    textSize = 13f // sp
                    setTextColor(MUTED)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    includeFontPadding = !slim // both lines fit a slim cell, at a larger font scale too
                },
            )
            addView(
                // On more lines than one, a word too wide for the cell gets smaller rather than break, e.g. "Ambulance".
                (if (lines > 1) WordFitText(context) else TextView(context)).apply {
                    text = value
                    textSize = 16f // sp
                    typeface = MEDIUM
                    setTextColor(tint)
                    gravity = Gravity.CENTER
                    maxLines = lines
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = !slim
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

    /**
     * A [cell] laid out as a row, for where height is short, e.g. on a phone on its side: the unread [dot] first, as on
     * rows, then the small grey [caption], cut short if it must be, and its [value] at the end, never cut.
     */
    fun lineCell(
        caption: String,
        value: String,
        onClick: () -> Unit,
        tint: Int = TEXT,
        dot: Boolean = false,
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(TARGET_DP)
            background = pressable(SURFACE, 14)
            setPadding(dp(8), dp(6), dp(12), dp(6))
            setOnClickListener(click(onClick))
            addView(
                View(context).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL }.apply { setColor(ACCENT) }
                    visibility = if (dot) View.VISIBLE else View.INVISIBLE
                },
                LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) },
            )
            addView(
                TextView(context).apply {
                    text = caption
                    textSize = 13f // sp
                    setTextColor(MUTED)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                TextView(context).apply {
                    text = value
                    textSize = 16f // sp
                    typeface = MEDIUM
                    setTextColor(tint)
                    maxLines = 1
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                },
            )
        }

    /** [text] with an unread dot after it, the same as on rows. */
    fun dotted(text: String): CharSequence =
        SpannableString("$text $DOT").apply {
            setSpan(ForegroundColorSpan(ACCENT), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
     * A symbol to tap, on a card: its icon, [iconDp] large, with [label] under it if there is one; an empty [sidc] and
     * no [icon] leave the icon's place blank. [hero] is the one symbol a popup is about: a larger card and a white
     * label. [outline] draws its edge in that colour, e.g. a close enemy's red.
     */
    fun tile(
        sidc: String,
        label: String,
        iconDp: Int,
        hero: Boolean = false,
        selected: Boolean = false,
        icon: Drawable? = null,
        outline: Int? = null,
        onClick: () -> Unit,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = pressable(SURFACE, if (hero) 20 else 14, outlined = selected, stroke = outline)
            // Narrow sides on a small tile: room for a long Finnish word, e.g. "Panssarintorjunta".
            if (hero) setPadding(dp(8), dp(12), dp(8), dp(12)) else setPadding(dp(3), dp(8), dp(3), dp(8))
            setOnClickListener(click(onClick))
            // One box height for every symbol, size mark or not, so tiles in a row line up.
            val image =
                ImageView(context).apply {
                    setImageDrawable(icon ?: sidc.takeIf { it.isNotEmpty() }?.let { engine.icon(it, dp(iconDp)) })
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }
            addView(image, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(iconDp * ICON_BOX_PERCENT / 100)))
            if (label.isNotEmpty()) {
                // A label gets smaller rather than break a word, e.g. "Avustusjärjestö".
                val text =
                    WordFitText(context).apply {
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

    /** A new [label] under a [tile]'s icon, in place, e.g. an age that changed. */
    fun relabel(
        tile: View,
        label: String,
    ) {
        ((tile as? ViewGroup)?.getChildAt(1) as? TextView)?.text = label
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
     * accent, as the one row a sheet is for. With no [onClick], it only says, with no tap and no ripple.
     */
    fun glyphRow(
        glyph: String,
        title: String,
        detail: String?,
        onClick: (() -> Unit)?,
        muted: Boolean = false,
        strong: Boolean = false,
        subtitle: String? = null,
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (strong) STRONG_ROW_DP else 56)
            val fill = if (strong) ACCENT else SURFACE
            background = if (onClick == null) rounded(fill, 12) else pressable(fill, 12)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            onClick?.let { setOnClickListener(click(it)) }
            if (muted) alpha = DISABLED
            val mark =
                TextView(context).apply {
                    text = glyph
                    textSize = 20f // sp
                    gravity = Gravity.CENTER
                    setTextColor(TEXT)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // a sign; the title says it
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

    /**
     * The parts of an [itemRow] that change in place: its words, arrow and read dot, never its place in the list; [by],
     * who added it, shows only once given words.
     */
    class ItemRow(
        val view: View,
        val title: TextView,
        val caption: TextView,
        val arrow: TextView,
        val distance: TextView,
        val dot: View,
        val by: TextView,
    )

    /**
     * A row for one item in a list, the whole row its target: a read dot, its [icon], a one-line title over a muted
     * caption, and where given who added it, small and muted on a line of its own, then an arrow and a distance; where
     * [besideTitle], the arrow and the distance end the title's line, so the caption and who added it have the row's
     * width. [outline] draws its edge in that colour, e.g. a close enemy's red. A row in a [tone] has the tone's tint and a
     * stripe on its left edge ([setTone]). No chevron, no swipe and no long press.
     */
    fun itemRow(
        icon: Drawable?,
        outline: Int?,
        besideTitle: Boolean = false,
        tone: Tone = Tone.NONE,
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
        val by = line(12f, MUTED, null).apply { visibility = View.GONE }
        val arrow = line(17f, TEXT, MEDIUM).apply { gravity = Gravity.CENTER }
        val distance = line(15f, TEXT, MEDIUM)
        val arrowParams = LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT)
        val text =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                if (besideTitle) {
                    val line =
                        LinearLayout(context).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                            addView(arrow, arrowParams)
                            addView(distance)
                        }
                    addView(line)
                } else {
                    addView(title)
                }
                addView(caption)
                addView(by)
            }
        val view =
            ToneRow(context).apply {
                this.outline = outline
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(ITEM_ROW_DP)
                background = pressable(SURFACE, ToneRow.RADIUS_DP, stroke = outline)
                setPadding(dp(8), dp(6), dp(12), dp(6))
                setOnClickListener(click(onClick))
                addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) })
                addView(image, LinearLayout.LayoutParams(dp(ROW_ICON_DP), dp(ROW_ICON_DP)))
                addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                if (!besideTitle) {
                    addView(arrow, arrowParams)
                    addView(distance)
                }
            }
        return ItemRow(view, title, caption, arrow, distance, dot, by).also { setTone(it, tone) }
    }

    /**
     * Puts [row] in [tone], from `:core`'s palette: the tone's tint as the row's fill, the stripe on its left edge, the muted
     * lines in the muted colour that holds on a tint ([ToneColours.MUTED_ON_TINT]), and the unread dot white, not the accent.
     * [Tone.NONE] puts it back to Surface, no stripe, the plain muted colour and the accent dot. The pressed ripple stays. It
     * does nothing while the row already has [tone], so a refresh never resets a press, and nothing to a row that [itemRow]
     * did not make.
     */
    fun setTone(
        row: ItemRow,
        tone: Tone,
    ) {
        val view = row.view as? ToneRow ?: return
        if (view.tone == tone) return
        view.tone = tone
        view.background = pressable(ToneColours.tint(tone, SURFACE) ?: SURFACE, ToneRow.RADIUS_DP, stroke = view.outline)
        val muted = if (tone == Tone.NONE) MUTED else ToneColours.MUTED_ON_TINT
        row.caption.setTextColor(muted)
        row.by.setTextColor(muted)
        // White, not the accent: blue on the amber tint holds 2.89 to 1, and beside a blue stripe it is lost.
        val dot = if (tone == Tone.NONE) ACCENT else TEXT
        row.dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL }.apply { setColor(dot) }
    }

    /** [text] at [sp], in [rows] lines at most, cut with an ellipsis. */
    fun line(
        sp: Float,
        colour: Int,
        face: Typeface? = null,
        text: String = "",
        rows: Int = 1,
    ) = TextView(context).apply {
        this.text = text
        textSize = sp
        setTextColor(colour)
        face?.let { typeface = it }
        maxLines = rows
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
     * The background of the thumb bar's bottom row, in the map's bottom-left corner: square but for its top-right corner,
     * and its hairline only on its top and right, the sides that face the map.
     */
    fun bar(): Drawable {
        val radius = dp(BAR_RADIUS_DP).toFloat()
        val sheet =
            GradientDrawable().apply {
                setColor(SHEET)
                cornerRadii = floatArrayOf(0f, 0f, radius, radius, 0f, 0f, 0f, 0f)
                setStroke(dp(1), HAIRLINE)
            }
        return InsetDrawable(sheet, -dp(1), 0, 0, -dp(1))
    }

    /**
     * The background of the Inbox's tile above the thumb bar: the bar's surface, see-through and with no edge, so the map
     * shows through it. Square on the map's left edge, round on its right.
     */
    fun barTile(): Drawable =
        GradientDrawable().apply {
            setColor(SEE_THROUGH)
            val radius = dp(BAR_RADIUS_DP).toFloat()
            cornerRadii = floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
        }

    /**
     * The sizes of a thumb bar button, in dp and sp: its [icon] and its [name] under it, the padding [above] and [below]
     * it, and its badge in scale with the icon: the red pill, [badge] tall with its count at [count] sp, reaching [reach]
     * past the icon's right edge and standing [rise] above it, and the [picture] under its other corner.
     */
    class BarSize(
        val icon: Int,
        val name: Float,
        val above: Int,
        val below: Int,
        val badge: Int,
        val count: Float,
        val reach: Int,
        val rise: Int,
        val picture: Int,
    )

    /** The parts of a [barButton] that change in place: its size, whether it shows as open, and its badge. */
    class BarButton(
        val view: View,
        private val icon: ImageView,
        private val name: TextView,
        private val count: TextView,
        private val picture: ImageView,
        private val resize: (BarSize) -> Unit,
    ) {
        private var lit: Boolean? = null

        /** The size it is drawn at. */
        var sized: BarSize? = null
            private set

        /** In the accent colour while what the button opens is up, else white. */
        fun accent(on: Boolean) {
            if (on == lit) return
            lit = on
            icon.imageTintList = ColorStateList.valueOf(if (on) ACCENT else TEXT)
            name.setTextColor(if (on) ACCENT else TEXT)
        }

        /** [text] in the red pill on the icon's top-right corner, none for null; [image] on its bottom-right corner. */
        fun badge(
            text: String?,
            image: Drawable?,
        ) {
            count.text = text.orEmpty()
            count.visibility = if (text == null) View.GONE else View.VISIBLE
            view.contentDescription = listOfNotNull(name.text, text).joinToString(", ") // TalkBack reads the count too
            picture.setImageDrawable(image)
            picture.visibility = if (image == null) View.GONE else View.VISIBLE
        }

        /** Draws the button at [size]: its icon, name and badge, and the room round them. */
        fun size(size: BarSize) {
            if (size === sized) return
            sized = size
            resize(size)
        }
    }

    /**
     * A thumb bar button at [size], as a modern app's bottom bar has them: [icon], tinted white, over its [name], which
     * gets smaller rather than be cut; it is at least 44 dp each way. A tap runs [onClick] as ATAK runs a toolbar
     * button's, with no count of its own.
     */
    fun barButton(
        name: String,
        icon: Drawable?,
        size: BarSize,
        onClick: () -> Unit,
    ): BarButton {
        val image =
            ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
        val count =
            TextView(context).apply {
                typeface = MEDIUM
                setTextColor(TEXT)
                gravity = Gravity.CENTER
                includeFontPadding = false
                visibility = View.GONE
            }
        val picture = ImageView(context).apply { visibility = View.GONE }
        // The icon, with room above it for the pill to stand over its top-right corner, and below it for the picture to
        // reach under its bottom-right corner, clear of the pill.
        val corner =
            FrameLayout(context).apply {
                addView(image)
                addView(count)
                addView(picture)
            }
        val label =
            WordFitText(context).apply {
                whole = true
                text = name
                setTextColor(TEXT)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                barShadow()
            }
        // Its name a set height above its bottom edge, at any font size, so the names on a row share their line.
        val target = ceil(TARGET_DP * density).toInt() // 44 dp at least, where dp() rounds down
        val pad = dp(BAR_PAD_DP)
        val view =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                contentDescription = name
                background = pressable(null, BAR_BUTTON_RADIUS_DP)
                minimumHeight = target
                setOnClickListener(
                    object : View.OnClickListener {
                        override fun onClick(v: View) = onClick()
                    },
                )
                addView(corner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(
                    label,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(pad, dp(BAR_LABEL_GAP_DP - PICTURE_DROP_DP), pad, 0)
                    },
                )
            }

        fun sized(size: BarSize) {
            val icons = dp(size.icon)
            image.layoutParams =
                FrameLayout.LayoutParams(icons, icons, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    setMargins(dp(size.reach), dp(size.rise), dp(size.reach), dp(PICTURE_DROP_DP))
                }
            count.textSize = size.count // sp
            count.minWidth = dp(size.badge)
            count.minimumWidth = dp(size.badge)
            count.setPadding(dp(BADGE_PAD_DP), 0, dp(BADGE_PAD_DP), 0)
            count.background = rounded(RED, size.badge / 2)
            count.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(size.badge), Gravity.TOP or Gravity.END)
            picture.layoutParams =
                FrameLayout.LayoutParams(dp(size.picture), dp(size.picture), Gravity.BOTTOM or Gravity.END).apply {
                    marginEnd = dp(size.reach - PICTURE_REACH_DP)
                }
            label.resize(size.name)
            view.setPadding(0, dp(size.above), 0, dp(size.below))
            // As wide as its name needs at full size, or its icon with the badge's room: the bar never makes it narrower,
            // so its name keeps its size.
            view.minimumWidth = maxOf(target, ceil(label.paint.measureText(name)).toInt() + 2 * pad)
        }
        return BarButton(view, image, label, count, picture, ::sized).also { it.size(size) }
    }

    // The thumb bar's text over the map, or over its see-through tile: a soft shadow close under its strokes keeps it
    // readable on a light map and on imagery.
    private fun TextView.barShadow() = setShadowLayer(SHADOW_DP * density, 0f, SHADOW_DROP_DP * density, SHADOW)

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
        mark: LineEnd = LineEnd.NONE,
        onClick: () -> Unit,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = pressable(SURFACE, if (hero) 20 else 14, outlined = selected)
            // Narrow sides on a small tile: room for a long Finnish word, e.g. "Panssarintorjunta".
            if (hero) setPadding(dp(8), dp(12), dp(8), dp(12)) else setPadding(dp(3), dp(8), dp(3), dp(8))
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

    /** Headed groups of cells in one scrolling sheet body: a [heading], then its cells in rows of [columns]. */
    fun sections(
        groups: List<Pair<String, List<View>>>,
        columns: Int,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            groups.filter { it.second.isNotEmpty() }.forEach { (title, cells) ->
                addView(heading(title), rowParams())
                addView(grid(cells, columns))
            }
        }

    /**
     * A segmented control, like iOS: the selected option is the knob, filled with its colour, or, in the family's neutral
     * [LIGHT], a dark knob ringed in the accent colour with white words. [enabled] greys the rest.
     * With [frames], drawables, each option's is above its word, in the option's colour, or in black on the knob, and
     * the knobs are 44 dp tall rather than 38; each word, one line, keeps clear of its knob's edges.
     */
    fun segmented(
        options: List<Pair<String, Int>>,
        selected: Int,
        enabled: (Int) -> Boolean = { true },
        toggles: Boolean = false, // a tap on the selected option clears it: an optional choice
        frames: List<Int> = emptyList(),
        onSelect: (Int) -> Unit,
    ): View {
        val track =
            LinearLayout(context).apply {
                background = rounded(SURFACE, 12)
                setPadding(dp(TRACK_PAD_DP), dp(TRACK_PAD_DP), dp(TRACK_PAD_DP), dp(TRACK_PAD_DP))
                // By their boxes, not their text: a smaller word never moves its knob.
                isBaselineAligned = false
                gravity = Gravity.CENTER_VERTICAL
            }
        options.forEachIndexed { index, (label, colour) ->
            val on = index == selected
            val frame = frames.getOrNull(index)?.let { context.getDrawable(it)?.mutate() }
            val ringed = on && colour == LIGHT
            val onText = if (ringed) TEXT else Color.BLACK
            frame?.setTint(if (on) onText else colour)
            // A word too wide for its segment gets smaller rather than break, e.g. "Tuntematon" among four.
            val knob =
                WordFitText(context).apply {
                    text = label
                    textSize = 15f // sp
                    typeface = MEDIUM
                    gravity = Gravity.CENTER
                    minHeight = dp(if (frame == null) KNOB_DP else FRAMED_DP)
                    keepsHeight = false // as tall as set here, whatever size its word fits at
                    frame?.let {
                        // Above the word, the two in the middle of the knob: a top drawable is drawn at the padding. The
                        // word stays on one line, so the knob never grows, and may get smaller than elsewhere.
                        whole = true
                        maxLines = 1
                        smallest = FRAMED_SMALLEST
                        includeFontPadding = false
                        compoundDrawablePadding = dp(FRAME_GAP_DP)
                        setCompoundDrawablesRelativeWithIntrinsicBounds(null, it, null, null)
                        val pad = ((dp(FRAMED_DP) - it.intrinsicHeight - compoundDrawablePadding - lineHeight) / 2).coerceAtLeast(0)
                        setPadding(dp(FRAMED_INSET_DP), pad, dp(FRAMED_INSET_DP), pad)
                    }
                    setTextColor(if (on) onText else MUTED)
                    if (ringed) {
                        background = rounded(HAIRLINE, 10).apply { setStroke(dp(2), ACCENT) }
                    } else if (on) {
                        background = rounded(colour, 10)
                    }
                    isSelected = on // TalkBack says which is picked
                    if (enabled(index)) {
                        setOnClickListener(click { if (!on || toggles) onSelect(index) })
                    } else {
                        alpha = DISABLED
                        isEnabled = false
                    }
                }
            track.addView(knob, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return track
    }

    /**
     * Asks for one line of text, or digits on a number pad if [digits], or a decimal number, `2.5` or `2,5`, if [decimal],
     * on its own sheet, starting from [initial]; OK hands it to [accept], which keeps the sheet open by returning false.
     */
    fun ask(
        hint: String,
        initial: String,
        digits: Boolean = false,
        decimal: Boolean = false,
        accept: (String) -> Boolean,
    ) {
        val input =
            field(hint).apply {
                setText(initial)
                inputType =
                    if (digits) EditorInfo.TYPE_CLASS_NUMBER else EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS
                if (decimal) {
                    // Either separator, as Finnish writes 2,5: the decimal pad's own listener drops the comma it shows.
                    keyListener = DigitsKeyListener.getInstance("0123456789.,")
                    setRawInputType(EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_FLAG_DECIMAL)
                }
            }
        lateinit var sheet: Dialog
        val buttons =
            listOf(
                cancel { sheet.dismiss() },
                chip(context.getString(R.string.ok), { if (accept(input.text.toString().trim())) sheet.dismiss() }, Kind.STRONG),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(fieldRow(input))
                addView(grid(buttons, 2))
            }
        sheet = sheet(body, ASK_WIDTH_DP, hint) // the hint stays above the field once there is text
    }

    /** Asks [question], the sheet's title: [keep] closes it, [drop] closes it and runs [onDrop]. */
    fun confirm(
        question: String,
        keep: String,
        drop: String,
        onDrop: () -> Unit,
    ) {
        lateinit var sheet: Dialog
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
        sheet = sheet(grid(buttons, 2), ASK_WIDTH_DP, question)
    }

    /**
     * A full-width one-line row that never changes height, so nothing below it moves: [text] muted while [set] is
     * false, white and outlined in accent once it is.
     */
    fun lineRow(
        text: CharSequence,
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
            minHeight = dp(TARGET_DP) // a fixed height would undo maxLines, and a long line would wrap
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

    /** A rounded field row; [outlined] in accent where it must show it can be typed in, e.g. a mark's name. */
    fun fieldRow(
        field: EditText,
        outlined: Boolean = false,
    ): LinearLayout =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(SURFACE, 12).apply { if (outlined) setStroke(dp(2), ACCENT) }
            addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }

    /**
     * A heading: a sheet's or a pane's title, or a section's on one, white and as written, in the buttons' face and
     * size. Never upper-cased: its words are written in sentence case.
     */
    fun heading(text: String): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 15f // sp, a button's
            typeface = MEDIUM
            setTextColor(TEXT)
            setPadding(dp(12), 0, 0, 0)
        }

    /** Small grey text: a line that explains, never a [heading]; [mono] for codes such as an MGRS. */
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

    /**
     * [cells] in rows of [columns], all as wide; a short last row keeps the same cell width, or, with [spanLast], when it
     * holds one cell, that cell takes the whole row.
     */
    fun grid(
        cells: List<View>,
        columns: Int,
        spanLast: Boolean = false,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            cells.chunked(columns).forEach { chunk ->
                val line =
                    LinearLayout(context).apply { isBaselineAligned = false }
                if (spanLast && chunk.size == 1 && columns > 1) {
                    line.addView(chunk.single(), cellParams(columns.toFloat()))
                } else {
                    chunk.forEach { line.addView(it, cellParams(1f)) }
                    repeat(columns - chunk.size) { line.addView(Space(context), cellParams(1f)) } // margins and all
                }
                addView(line, rowParams())
            }
        }

    /**
     * Whether a sheet [widthDp] wide upright, [wideDp] on a phone on its side, takes its wide form on the [screen] as it
     * is now: two columns, each at least as wide as the sheet upright. Never for a sheet as wide on its side.
     */
    fun wide(
        widthDp: Int,
        wideDp: Int,
        screen: Configuration = MapView.getMapView().resources.configuration,
    ): Boolean {
        val upright = minOf(widthDp, screen.smallestScreenWidthDp - EDGES_DP) - 2 * PAD_DP
        val turned = minOf(wideDp, screen.screenWidthDp - EDGES_DP) - 2 * PAD_DP
        return (turned - COLUMN_GAP_DP) / 2 >= upright
    }

    /**
     * Lays out the two views in [columns]: one above the other, or, [beside], side by side, the first on the left, each
     * under the header as it is upright. The same views either way, so what they hold stays as the phone turns.
     */
    fun columns(
        columns: LinearLayout,
        beside: Boolean,
    ) {
        columns.orientation = if (beside) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        columns.isBaselineAligned = false // they line up at the top, not by their text
        for (i in 0 until columns.childCount) {
            val width = if (beside) 0 else ViewGroup.LayoutParams.MATCH_PARENT
            columns.getChildAt(i).layoutParams =
                LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, if (beside) 1f else 0f).apply {
                    if (beside && i > 0) marginStart = dp(COLUMN_GAP_DP)
                }
        }
    }

    /**
     * [body] above [foot], e.g. a sheet's buttons: where they do not both fit, [body] scrolls, its scrollbar showing
     * that more lies below, and [foot] stays on screen.
     */
    fun pinned(
        body: View,
        foot: View,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // As tall as the body, less what the screen lacks.
            val fit = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            val scroll =
                ScrollView(context).apply {
                    isScrollbarFadingEnabled = false // no thumb while it all fits
                    addView(body)
                }
            addView(scroll, fit)
            addView(foot)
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

    /**
     * [then] on a tap; on a sheet or a [guard]ed view, not within [TAP_GUARD_MS] of the last tap there or of a sheet
     * opening. Every ODMain control's tap passes here, and the field timings count those that act.
     */
    private fun click(then: () -> Unit) =
        object : View.OnClickListener {
            override fun onClick(v: View) {
                if (sheets.any { it.window?.peekDecorView() === v.rootView } || guarded.any { inside(v, it) }) {
                    val now = SystemClock.uptimeMillis()
                    if (now - tappedAt < TAP_GUARD_MS) return
                    tappedAt = now
                }
                engine.timings.tap()
                then()
            }
        }

    // Whether [view] is [root] or lies in it.
    private fun inside(
        view: View,
        root: View,
    ): Boolean = generateSequence<Any>(view) { (it as? View)?.parent }.any { it === root }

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

    /**
     * A sheet's window, the whole screen, with the [sheet] in the middle. A finger pulling the sheet down moves it, from the
     * [header] always, from below it where nothing under the finger scrolls up or takes text; let go far or fast enough,
     * it closes through [onPulled], sliding off first when [slides], and anything else springs back. Children get a cancel
     * once the pull starts, so no button fires, and nothing on a sheet sliding off takes a touch. A second finger ends a
     * pull, which springs back. A touch beside the sheet tells [onBeside], with when it went down. The sheet is [widthDp]
     * wide, or in its [wide] form [wideDp] wide and without a margin above and below, at most the window less a margin;
     * it lies in the middle of the screen, or at the bottom when [low], upright, as clear of a cutout on one side as of
     * the other, whether the window begins beside the cutout or over it, unless told to keep its top ([keepTop]). Turning
     * the phone fits it again, and tells [onTurn] when that changes its form.
     */
    private inner class SwipeFrame(
        private val sheet: View,
        private val header: View,
        private val widthDp: Int,
        private val wideDp: Int,
        private val onTurn: (() -> Unit)?,
        private val slides: Boolean,
        private val low: Boolean,
        private val onBeside: (Long) -> Unit,
        private val onPulled: () -> Unit,
    ) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var from = 0f // where the sheet was when the pull started, e.g. still springing back
        private var pullable = false
        private var beside = false
        private var pulling = false
        private var leaving = false // sliding off: its buttons are no longer there to tap
        private var speed: VelocityTracker? = null
        private var wide = wide(widthDp, wideDp)
        private var outside = 0 to 0 // what [sides] gave as it last measured
        private var kept: Int? = null // where the sheet's top stays, from the frame's
        private val at = IntArray(2)

        override fun onMeasure(
            widthSpec: Int,
            heightSpec: Int,
        ) {
            val frame = MeasureSpec.getSize(widthSpec)
            outside = sides(frame)
            val (left, right) = outside
            val cut = cutout()
            val side = maxOf(left, right, cut.first, cut.second) // the same room on both sides of the screen
            // A low sheet rests on the bottom edge, upright; on its side it has the whole height anyway.
            (sheet.layoutParams as FrameLayout.LayoutParams).gravity =
                if (low && !wide) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
            (sheet.layoutParams as MarginLayoutParams).apply {
                width = minOf(dp(if (wide) wideDp else widthDp), frame + left + right - 2 * side - dp(EDGES_DP))
                leftMargin = maxOf(0, right - left) / 2 // centred on the screen, not in the window
                rightMargin = maxOf(0, left - right) / 2
                topMargin = if (wide) 0 else dp(SCREEN_MARGIN_DP) // on its side, every bit of the height
                bottomMargin = topMargin
            }
            super.onMeasure(widthSpec, heightSpec)
        }

        override fun onLayout(
            changed: Boolean,
            l: Int,
            t: Int,
            r: Int,
            b: Int,
        ) {
            super.onLayout(changed, l, t, r, b)
            kept?.let {
                val margins = sheet.layoutParams as MarginLayoutParams
                val top = minOf(it, height - margins.bottomMargin - sheet.height).coerceAtLeast(margins.topMargin)
                sheet.offsetTopAndBottom(top - sheet.top)
            }
            if (sides(r - l) != outside) requestLayout() // the window moved since it measured, e.g. as the phone turned
        }

        /** The sheet's card on the screen as it is laid out now; null before it is. */
        fun area(): MapArea? {
            if (sheet.width <= 0 || sheet.height <= 0) return null
            getLocationOnScreen(at)
            val left = (at[0] + sheet.left).toFloat()
            val top = (at[1] + sheet.top).toFloat()
            return MapArea(left, top, left + sheet.width, top + sheet.height)
        }

        /** Keeps the sheet's top where it first was while [keep], through every layout until told otherwise. */
        fun keepTop(keep: Boolean) {
            val was = kept
            kept = if (keep) was ?: sheet.top.takeIf { sheet.height > 0 } else null
            if (kept != was) requestLayout()
        }

        // How far the screen reaches past the frame, [frame] pixels wide, on its left and on its right: e.g. a window that
        // begins beside the cutout of a phone on its side, as ATAK's and so the sheet's own can.
        private fun sides(frame: Int): Pair<Int, Int> {
            val screen = screenWidth()
            if (screen <= 0) return 0 to 0
            getLocationOnScreen(at)
            return maxOf(0, at[0]) to maxOf(0, screen - at[0] - frame)
        }

        // The whole width of the screen as the phone stands, its cutout and bars and all; 0 where it cannot be told.
        private fun screenWidth(): Int {
            val map = MapView.getMapView() ?: return 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val windows = map.context.getSystemService(WindowManager::class.java) ?: return 0
                return windows.maximumWindowMetrics.bounds.width()
            }
            val size = Point()
            @Suppress("DEPRECATION") // the window metrics it was replaced by start at API 30
            map.display?.getRealSize(size)
            return size.x
        }

        // How far a cutout reaches in from the frame's left and right edges: a window that lies over it.
        private fun cutout(): Pair<Int, Int> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return 0 to 0
            val cut = rootWindowInsets?.displayCutout ?: return 0 to 0
            return cut.safeInsetLeft to cut.safeInsetRight
        }

        override fun onConfigurationChanged(changed: Configuration?) {
            super.onConfigurationChanged(changed)
            val now = wide(widthDp, wideDp, changed ?: return)
            if (now == wide) return
            wide = now
            onTurn?.invoke()
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (leaving) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> down(event)
                MotionEvent.ACTION_POINTER_DOWN -> pullable = false
            }
            speed?.addMovement(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (!pulling) startPull(event)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!pulling) end() // a child took the touch
            }
            return pulling
        }

        // Here come a pull once it started, and every touch no child took: the card's own background, or beside it.
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (leaving) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    return true // seen in onInterceptTouchEvent, and kept, so the rest of the touch comes here
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Two fingers are not a pull, nor a tap beside: the sheet goes back, and stays, until the next touch.
                    if (pulling) settle()
                    end()
                    pullable = false
                    beside = false
                }

                MotionEvent.ACTION_MOVE -> {
                    speed?.addMovement(event)
                    if (!pulling) startPull(event)
                    if (pulling) sheet.translationY = (from + event.y - downY - slop).coerceAtLeast(0f)
                }

                MotionEvent.ACTION_UP -> {
                    speed?.addMovement(event)
                    if (pulling) {
                        letGo()
                    } else if (beside && !on(event)) {
                        performClick() // a tap beside, like a click
                        onBeside(event.downTime)
                    }
                    end()
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (pulling) settle()
                    end()
                }
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        private fun down(event: MotionEvent) {
            downX = event.x
            downY = event.y
            pulling = false
            beside = !on(event)
            pullable = !beside && !blocks(sheet, event.x - sheet.left, event.y - sheet.top - sheet.translationY)
            speed?.recycle()
            speed = VelocityTracker.obtain()
        }

        private fun startPull(event: MotionEvent) {
            val dy = event.y - downY
            if (!pullable || dy <= slop || dy <= abs(event.x - downX) * STEEP) return
            pulling = true
            sheet.animate().cancel()
            from = sheet.translationY
        }

        // Closes when the rule in core says so; with a sheet that may ask first, it springs back if it is still open.
        private fun letGo() {
            val tracker = speed ?: return settle()
            tracker.computeCurrentVelocity(MS_PER_S)
            if (!swipeDismisses(sheet.translationY / density, sheet.height / density, tracker.yVelocity / density)) return settle()
            if (!slides) {
                onPulled()
                if (isAttachedToWindow) settle() // it asked first
                return
            }
            val gone =
                object : Runnable {
                    override fun run() = onPulled()
                }
            leaving = true
            sheet
                .animate()
                .translationY(height.toFloat())
                .setDuration(SLIDE_MS)
                .withEndAction(gone)
        }

        private fun settle() {
            sheet.animate().translationY(0f).setDuration(SETTLE_MS)
        }

        private fun end() {
            pulling = false
            speed?.recycle()
            speed = null
        }

        private fun on(event: MotionEvent): Boolean {
            val x = event.x - sheet.left
            val y = event.y - sheet.top - sheet.translationY
            return x >= 0 && y >= 0 && x < sheet.width && y < sheet.height
        }

        // Whether what lies under ([x], [y]) in [view] keeps the pull from starting: a list scrolled down, or a text field.
        private fun blocks(
            view: View,
            x: Float,
            y: Float,
        ): Boolean {
            if (view === header) return false
            if (view is EditText || view.canScrollVertically(-1)) return true
            val group = view as? ViewGroup ?: return false
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                val cx = x + view.scrollX - child.left
                val cy = y + view.scrollY - child.top
                val under = child.visibility == View.VISIBLE && cx >= 0 && cy >= 0 && cx < child.width && cy < child.height
                if (under && blocks(child, cx, cy)) return true
            }
            return false
        }
    }

    companion object {
        // iOS dark mode: background, secondary and tertiary fills, labels and system blue.
        val SHEET = Color.rgb(0x1C, 0x1C, 0x1E)
        val SURFACE = Color.rgb(0x2C, 0x2C, 0x2E)
        val HAIRLINE = Color.rgb(0x3A, 0x3A, 0x3C)
        private val RAISED = Color.rgb(0x3A, 0x3A, 0x3C)
        val RIPPLE = Color.argb(0x40, 0xFF, 0xFF, 0xFF)
        private val TEXT = Color.WHITE
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private const val DIM = 0.45f
        private const val DISABLED = 0.35f
        private const val KNOB_DP = 38 // a segmented control's knob
        private const val TRACK_PAD_DP = 3 // around its knobs
        private const val FRAMED_DP = 44 // with a frame above its word, as tall as ✕
        private const val FRAME_GAP_DP = 2 // between the frame and its word
        private const val FRAMED_INSET_DP = 4 // between a word and its knob's edges
        private const val FRAMED_SMALLEST = 0.6f // "Tuntematon" among four, at a large font
        private const val ICON_BOX_PERCENT = 135 // room for the size mark above the frame
        private const val ROW_ICON_DP = 32
        private const val ITEM_ROW_DP = 72
        private const val STRONG_ROW_DP = 64
        private const val DOT = "●"
        const val TAP_GUARD_MS = 600L // a gloved double tap, with room to spare
        private const val DASH_DP = 6
        private const val CROSS = "✕"
        private const val TARGET_DP = 44 // gloves
        private const val FIT_PAD_DP = 6 // beside a fit chip's words
        private const val GRABBER_WIDTH_DP = 36
        private const val GRABBER_HEIGHT_DP = 5
        private const val GRABBER_TOP_DP = 8
        private const val SCREEN_MARGIN_DP = 8
        private const val STEEP = 1.5f // a pull goes down, not across
        private const val PAD_DP = 16 // a sheet's own margin
        private const val EDGES_DP = 24 // beside a sheet, both sides together
        private const val COLUMN_GAP_DP = 16 // as a sheet's own margin
        private const val TRAILING_GAP_DP = 4
        private const val MS_PER_S = 1000
        private const val SLIDE_MS = 180L
        private const val SETTLE_MS = 150L
        private const val BAR_RADIUS_DP = 16
        private const val BAR_BUTTON_RADIUS_DP = 12
        private const val BAR_LABEL_GAP_DP = 2

        /** A button on the thumb bar's bottom row: a 26 dp icon over a 12 sp name, the row about 53 dp tall. */
        val BAR_ROW = BarSize(icon = 26, name = 12f, above = 2, below = 3, badge = 17, count = 10.5f, reach = 11, rise = 2, picture = 11)

        /** The Inbox in its tile above the bar: a 24 dp icon over an 11 sp name, a little lighter than the bottom row. */
        val BAR_TILE = BarSize(icon = 24, name = 11f, above = 0, below = 1, badge = 16, count = 10f, reach = 10, rise = 1, picture = 10)
        private val SEE_THROUGH = Color.argb(0x99, 0x1C, 0x1C, 0x1E) // the sheet at 60 %
        private val SHADOW = Color.argb(0xCC, 0, 0, 0)
        private const val SHADOW_DP = 1f
        private const val SHADOW_DROP_DP = 0.5f
        private const val BAR_PAD_DP = 6 // beside a bar button's name
        private const val BADGE_PAD_DP = 4 // beside the pill's count
        private const val PICTURE_REACH_DP = 4 // how far the picture reaches past the icon's right edge
        private const val PICTURE_DROP_DP = 1 // and below it: it starts where the pill ends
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

/**
 * Text that never breaks inside a word: once laid out, when its widest word is wider than it is, it gets smaller, down to
 * [smallest] of the size set, until that word fits; a word wider still breaks as in any text. [whole] fits the whole text
 * instead, for one line. Its width must not follow its text, e.g. match its parent's; the word keeps within its padding.
 */
private class WordFitText(
    context: Context,
) : TextView(context) {
    /** Fits the whole text, on one line, rather than its widest word. */
    var whole = false

    /** Stays as tall as at the size set once smaller, so tiles in a row keep one height; else as tall as its text. */
    var keepsHeight = true

    /** The least of the size set it gets. */
    var smallest = SMALLEST

    private var size = textSize // the size set, in pixels; textSize is what fits
    private val probe = Paint() // measures at a size of its own, whatever size the text has now

    // After the layout pass that gave the width: a new size asks for another.
    private val refit =
        object : Runnable {
            override fun run() = fit()
        }

    // TextView sets its text while it is built, before this class's fields are: no refit is posted then.
    private var built = false

    init {
        built = true
    }

    // A new text, as an age a tile relabels, fits again from the size set: a word may now fit, or need less room.
    override fun onTextChanged(
        text: CharSequence?,
        start: Int,
        lengthBefore: Int,
        lengthAfter: Int,
    ) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (built) post(refit)
    }

    override fun setTextSize(
        unit: Int,
        size: Float,
    ) {
        super.setTextSize(unit, size)
        this.size = textSize
    }

    /** Sets the text's size to [sp], and fits it again to the width it has. */
    fun resize(sp: Float) {
        textSize = sp
        if (keepsHeight) minHeight = 0 // as tall as the new size needs, until a fit
        post(refit)
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) post(refit)
    }

    private fun fit() {
        if (width == 0) return
        probe.set(paint) // the face, spacing and flags the text is drawn with
        val units = if (whole) listOf(text.toString()) else text.split(' ')
        // Text narrows not quite in proportion to its size, so the size found is measured again, e.g. "Anticipated".
        var fit = size
        repeat(TRIES) {
            probe.textSize = fit
            fit = wordFitSize(fit, size * smallest, units.maxOf { probe.measureText(it) }, width - paddingLeft - paddingRight - SLACK_PX)
        }
        if (fit == textSize) return
        if (keepsHeight) minHeight = height
        super.setTextSize(TypedValue.COMPLEX_UNIT_PX, fit)
    }

    private companion object {
        const val SMALLEST = 0.75f // 9 sp of a tile's 12 sp, 12 sp of a cell's 16 sp
        const val SLACK_PX = 2f // what measuring a word and breaking a line may differ by
        const val TRIES = 3
    }
}

/**
 * A button whose words stay on one line and shrink from 15 sp down to [SMALLEST] of that to fit the width it is laid out
 * at, and are cut with an ellipsis only when they still do not fit.
 */
private class FitChip(
    context: Context,
) : Button(context) {
    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    private fun fit() {
        val room = width - compoundPaddingLeft - compoundPaddingRight - SLACK_PX
        if (room <= 0f) return
        val full = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, FULL_SP, resources.displayMetrics)
        val probe = Paint(paint)
        val words = text.toString()
        // Text narrows not quite in proportion to its size, so the size found is measured again.
        var size = full
        repeat(TRIES) {
            probe.textSize = size
            size = wordFitSize(size, full * SMALLEST, probe.measureText(words), room)
        }
        if (size != textSize) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    }

    private companion object {
        const val FULL_SP = 15f
        const val SMALLEST = 0.75f
        const val SLACK_PX = 2f // what measuring a word and fitting a line may differ by
        const val TRIES = 3
    }
}

/** A sample of a stroke: a gentle line, or the outline of an area, solid, dashed or dotted. */
private class StrokeSample(
    context: Context,
) : View(context) {
    var area = false
    var mark = Look.LineEnd.NONE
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
        } else if (mark == Look.LineEnd.TEETH) { // teeth ahead, and a stroke at each end along its limits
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
        } else if (mark == Look.LineEnd.ARROW) {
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
        if (mark == Look.LineEnd.ENDS) { // a route's start and end points
            canvas.drawCircle(w * 0.1f, h * 0.65f, ink.strokeWidth * 1.6f, ink)
            canvas.drawCircle(w * 0.9f, h * 0.4f, ink.strokeWidth * 1.6f, ink)
        }
    }

    private companion object {
        const val TEETH = 4
    }
}
