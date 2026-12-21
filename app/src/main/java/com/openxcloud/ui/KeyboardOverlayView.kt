package com.openxcloud.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import com.openxcloud.input.GamepadFrame
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** What a key does on the Xbox pad. */
enum class PadAction {
    STICK_UP, STICK_DOWN, STICK_LEFT, STICK_RIGHT,
    RSTICK_UP, RSTICK_DOWN, RSTICK_LEFT, RSTICK_RIGHT,
    A, B, X, Y,
    LB, RB, LT, RT,
    L3, R3,
    VIEW, MENU,
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
}

private const val T_KEY = "KEY"
private const val T_STICK = "STICK"
private const val T_LOOK = "LOOK"
private const val T_GEAR = "GEAR"
private const val T_HIDE = "HIDE"

private const val TK_NONE = 0
private const val TK_KEY = 1
private const val TK_STICK = 2
private const val TK_LOOK = 3
private const val TK_DRAG = 4
private const val TK_TOOLBAR = 5

/** One control on screen. x and y are its centre (fraction of the screen), w and h are sizes in key units. */
private class Ctl(
    val id: String,
    val type: String,
    var label: String,
    var action: PadAction?,
    var x: Float,
    var y: Float,
    var w: Float,
    var h: Float,
    var key: String = "",
    var aim: Boolean = false,
    var sens: Int = 100,
)

private class Touch(val kind: Int, val ctlId: String?) {
    var aim = false
    var lastX = 0f
    var lastY = 0f
    var downX = 0f
    var downY = 0f
    var offX = 0f
    var offY = 0f
    var moved = false
    var toolbarItem = -1
}

private class KeyDef(
    val id: String,
    val label: String,
    val abbr: String,
    val group: String,
    val emu: PadAction?,
)

private fun buildKeyDefs(): List<KeyDef> {
    val l = ArrayList<KeyDef>()
    fun add(id: String, label: String, abbr: String, group: String, emu: PadAction?) {
        l.add(KeyDef(id, label, abbr, group, emu))
    }
    add("MOUSE1", "Mouse 1 (left click)", "M1", "Mouse", PadAction.RT)
    add("MOUSE2", "Mouse 2 (right click)", "M2", "Mouse", PadAction.LT)
    add("MOUSE3", "Mouse 3 (middle click)", "M3", "Mouse", PadAction.R3)
    add("MOUSE4", "Mouse 4 (side back)", "M4", "Mouse", PadAction.LB)
    add("MOUSE5", "Mouse 5 (side forward)", "M5", "Mouse", PadAction.RB)
    add("WHEELUP", "Mouse wheel up", "Wh+", "Mouse", PadAction.DPAD_UP)
    add("WHEELDOWN", "Mouse wheel down", "Wh-", "Mouse", PadAction.DPAD_DOWN)
    val letterEmu = mapOf(
        "W" to PadAction.STICK_UP, "A" to PadAction.STICK_LEFT,
        "S" to PadAction.STICK_DOWN, "D" to PadAction.STICK_RIGHT,
        "E" to PadAction.X, "Q" to PadAction.Y, "R" to PadAction.X,
        "F" to PadAction.B, "C" to PadAction.B, "V" to PadAction.R3,
        "G" to PadAction.LB, "X" to PadAction.RB, "Z" to PadAction.LB,
        "T" to PadAction.Y, "B" to PadAction.RB, "I" to PadAction.VIEW,
        "M" to PadAction.VIEW,
    )
    for (ch in 'A'..'Z') {
        val n = ch.toString()
        add(n, "Key " + n, n, "Letters", letterEmu[n])
    }
    for (ch in "1234567890") {
        val n = ch.toString()
        val e = when (n) {
            "1" -> PadAction.DPAD_UP
            "2" -> PadAction.DPAD_RIGHT
            "3" -> PadAction.DPAD_DOWN
            "4" -> PadAction.DPAD_LEFT
            else -> null
        }
        add("D" + n, "Key " + n, n, "Numbers", e)
    }
    for (i in 1..12) add("F" + i, "F" + i, "F" + i, "Function", null)
    add("ESC", "Esc", "Esc", "Special", PadAction.MENU)
    add("TAB", "Tab", "Tab", "Special", PadAction.VIEW)
    add("CAPS", "Caps Lock", "Caps", "Special", null)
    add("SHIFT_L", "Left Shift", "Shift", "Special", PadAction.L3)
    add("SHIFT_R", "Right Shift", "RShift", "Special", PadAction.L3)
    add("CTRL_L", "Left Ctrl", "Ctrl", "Special", PadAction.B)
    add("CTRL_R", "Right Ctrl", "RCtrl", "Special", PadAction.B)
    add("ALT_L", "Left Alt", "Alt", "Special", null)
    add("ALT_R", "Right Alt", "RAlt", "Special", null)
    add("SPACE", "Space", "Space", "Special", PadAction.A)
    add("ENTER", "Enter", "Enter", "Special", PadAction.A)
    add("BACKSPACE", "Backspace", "Back", "Special", PadAction.B)
    add("DELETE", "Delete", "Del", "Special", null)
    add("INSERT", "Insert", "Ins", "Special", null)
    add("HOME", "Home", "Home", "Special", null)
    add("END", "End", "End", "Special", null)
    add("PAGEUP", "Page Up", "PgUp", "Special", null)
    add("PAGEDOWN", "Page Down", "PgDn", "Special", null)
    add("UP", "Arrow up", "Up", "Arrows", PadAction.DPAD_UP)
    add("DOWN", "Arrow down", "Down", "Arrows", PadAction.DPAD_DOWN)
    add("LEFT", "Arrow left", "Left", "Arrows", PadAction.DPAD_LEFT)
    add("RIGHT", "Arrow right", "Right", "Arrows", PadAction.DPAD_RIGHT)
    add("GRAVE", "` (backquote)", "`", "Symbols", null)
    add("MINUS", "- (minus)", "-", "Symbols", null)
    add("EQUALS", "= (equals)", "=", "Symbols", null)
    add("LBRACKET", "[ (left bracket)", "[", "Symbols", null)
    add("RBRACKET", "] (right bracket)", "]", "Symbols", null)
    add("BACKSLASH", "\\ (backslash)", "\\", "Symbols", null)
    add("SEMICOLON", "; (semicolon)", ";", "Symbols", null)
    add("APOSTROPHE", "' (apostrophe)", "'", "Symbols", null)
    add("COMMA", ", (comma)", ",", "Symbols", null)
    add("PERIOD", ". (period)", ".", "Symbols", null)
    add("SLASH", "/ (slash)", "/", "Symbols", null)
    for (i in 0..9) add("NUM" + i, "Numpad " + i, "N" + i, "Numpad", null)
    add("NUMADD", "Numpad +", "N+", "Numpad", null)
    add("NUMSUB", "Numpad -", "N-", "Numpad", null)
    add("NUMMUL", "Numpad *", "N*", "Numpad", null)
    add("NUMDIV", "Numpad /", "N/", "Numpad", null)
    add("NUMDOT", "Numpad .", "N.", "Numpad", null)
    add("NUMENTER", "Numpad Enter", "NEnt", "Numpad", null)
    return l
}

private val KEYDEFS: List<KeyDef> = buildKeyDefs()

private fun keyLabel(id: String): String = KEYDEFS.firstOrNull { it.id == id }?.label ?: id

private fun actionName(a: PadAction): String = when (a) {
    PadAction.STICK_UP -> "Left stick up (W)"
    PadAction.STICK_DOWN -> "Left stick down (S)"
    PadAction.STICK_LEFT -> "Left stick left (A)"
    PadAction.STICK_RIGHT -> "Left stick right (D)"
    PadAction.RSTICK_UP -> "Right stick up"
    PadAction.RSTICK_DOWN -> "Right stick down"
    PadAction.RSTICK_LEFT -> "Right stick left"
    PadAction.RSTICK_RIGHT -> "Right stick right"
    PadAction.A -> "A"
    PadAction.B -> "B"
    PadAction.X -> "X"
    PadAction.Y -> "Y"
    PadAction.LB -> "LB (left bumper)"
    PadAction.RB -> "RB (right bumper)"
    PadAction.LT -> "LT (left trigger)"
    PadAction.RT -> "RT (right trigger)"
    PadAction.L3 -> "L3 (left stick click)"
    PadAction.R3 -> "R3 (right stick click)"
    PadAction.VIEW -> "View"
    PadAction.MENU -> "Menu"
    PadAction.DPAD_UP -> "D-pad up"
    PadAction.DPAD_DOWN -> "D-pad down"
    PadAction.DPAD_LEFT -> "D-pad left"
    PadAction.DPAD_RIGHT -> "D-pad right"
}

/**
 * On-screen keyboard. Touch keys become [GamepadFrame]s (xCloud only understands a pad).
 * Drag on any empty part of the screen (or on a look pad) to look around. The WASD pad is
 * a joystick. The gear button opens the editor: drag buttons, tap one to change it, add more.
 */
@SuppressLint("ViewConstructor")
class KeyboardOverlayView(
    context: Context,
    scalePercent: Int,
    opacityPercent: Int,
    private val tint: Int = 0xFF7BE33A.toInt(),
    private val onFrame: (GamepadFrame) -> Unit,
    private val onHide: () -> Unit,
) : View(context) {

    private val prefs = context.getSharedPreferences("kb_overlay_v2", Context.MODE_PRIVATE)
    private var sizePct = prefs.getInt("size", scalePercent).coerceIn(40, 200)
    private var opacityPct = prefs.getInt("opacity", opacityPercent).coerceIn(20, 100)
    private var lookPct = prefs.getInt("look", 100).coerceIn(30, 300)

    private var controls: MutableList<Ctl> = loadLayout()
    private val gear = Ctl("sys_gear", T_GEAR, "⚙️", null, 0.46f, 0.27f, 0.7f, 0.7f)
    private val hideBtn = Ctl("sys_hide", T_HIDE, "⌨️", null, 0.54f, 0.27f, 0.7f, 0.7f)

    private var editMode = false
    private var editBackup = ""
    private val undo = ArrayList<String>()
    private var tbDx = 0f
    private var tbDy = 0f

    private val held = LinkedHashSet<String>()
    private val touches = HashMap<Int, Touch>()
    private var stickCtlId: String? = null
    private var stickX = 0f
    private var stickY = 0f
    private var lookActive = false
    private var lookX = 0f
    private var lookY = 0f
    private var lastFrame = GamepadFrame()

    /** Hook for real keyboard/mouse output: called with the key id (for example W or MOUSE1) and pressed true/false. */
    var kbmSink: ((String, Boolean) -> Unit)? = null
    private var lastTapId = ""
    private var lastTapTime = 0L

    private val iconX = floatArrayOf(0.054f, 0.177f, 0.334f, 0.490f, 0.647f)

    private val lookDecay = Runnable {
        lookX = 0f
        lookY = 0f
        emit()
        invalidate()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(120, 18, 18, 24)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.4f)
        color = Color.argb(200, Color.red(tint), Color.green(tint), Color.blue(tint))
    }
    private val editEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.8f)
        color = 0xFFB69CF0.toInt()
    }
    private val pressedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(150, Color.red(tint), Color.green(tint), Color.blue(tint))
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = Color.argb(110, 200, 200, 210)
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(190, 90, 90, 100)
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2f)
        color = 0xFFD8D8E0.toInt()
    }
    private val glyphFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFD8D8E0.toInt()
    }
    private val dimGlyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2f)
        color = Color.argb(140, 200, 200, 210)
    }
    private val dimFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(140, 200, 200, 210)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(255, 225, 225, 232)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE6E1EC.toInt()
        textAlign = Paint.Align.LEFT
    }
    private val tbFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF2A2A30.toInt()
    }
    private val saveFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFC9A9FF.toInt()
    }
    private val addFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF4B3790.toInt()
    }
    private val darkText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1B1030.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val darkStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2.4f)
        color = 0xFF1B1030.toInt()
    }

    // ------------------------------------------------------------------ layout storage

    /** The screen starts empty: the gear button is the only control, everything else is added by you. */
    private fun defaultLayout(): MutableList<Ctl> = ArrayList()

    private fun sampleLayout(): MutableList<Ctl> {
        val l = ArrayList<Ctl>()
        fun key(id: String, label: String, a: PadAction, x: Float, y: Float, s: Float = 1f) {
            l.add(Ctl(id, T_KEY, label, a, x, y, s, s))
        }
        // Top row
        key("tab", "TAB", PadAction.VIEW, 0.140f, 0.107f)
        key("z", "Z", PadAction.LB, 0.220f, 0.107f)
        key("b", "B", PadAction.DPAD_LEFT, 0.293f, 0.107f)
        key("v", "V", PadAction.RB, 0.356f, 0.107f)
        key("cam", "📷", PadAction.DPAD_RIGHT, 0.424f, 0.107f)
        key("menu", "☰", PadAction.MENU, 0.494f, 0.107f)
        key("shield", "🛡️", PadAction.DPAD_DOWN, 0.563f, 0.107f)
        key("f1", "F1", PadAction.DPAD_UP, 0.641f, 0.107f)
        key("fire1", "🔥", PadAction.RT, 0.726f, 0.108f, 1.05f)
        // Right side
        key("climb", "🧗", PadAction.LT, 0.842f, 0.122f, 1.17f)
        key("jump", "🤸", PadAction.A, 0.931f, 0.139f, 1.43f)
        key("f", "F", PadAction.X, 0.865f, 0.357f, 1.04f)
        key("fire2", "🔥", PadAction.RT, 0.942f, 0.357f, 1.1f)
        key("tap", "👆", PadAction.Y, 0.862f, 0.574f, 1.04f)
        key("kick", "🦵", PadAction.R3, 0.934f, 0.590f, 1.23f)
        key("run", "🏃", PadAction.L3, 0.827f, 0.849f, 1.55f)
        key("crouch", "🧎", PadAction.B, 0.932f, 0.857f, 1.41f)
        // Left side
        key("h", "H", PadAction.RB, 0.078f, 0.386f, 0.98f)
        key("heart", "❤️", PadAction.LB, 0.078f, 0.558f, 0.98f)
        key("x", "X", PadAction.X, 0.078f, 0.706f, 0.98f)
        key("i", "I", PadAction.VIEW, 0.078f, 0.872f, 0.98f)
        // Bottom row
        key("y", "Y", PadAction.Y, 0.304f, 0.885f, 1.04f)
        key("n5", "5", PadAction.LB, 0.375f, 0.889f, 1.0f)
        key("n4", "4", PadAction.DPAD_LEFT, 0.448f, 0.889f, 1.0f)
        key("n3", "3", PadAction.DPAD_DOWN, 0.524f, 0.889f, 1.0f)
        key("n2", "2", PadAction.DPAD_RIGHT, 0.607f, 0.889f, 1.0f)
        key("n1", "1", PadAction.DPAD_UP, 0.695f, 0.889f, 1.0f)
        // Pads
        l.add(Ctl("look1", T_LOOK, "look1", null, 0.187f, 0.347f, 2.05f, 2.05f))
        l.add(Ctl("look2", T_LOOK, "look2", null, 0.764f, 0.325f, 2.0f, 2.0f))
        l.add(Ctl("wasd", T_STICK, "WASD", null, 0.185f, 0.736f, 2.2f, 2.2f))
        return l
    }

    private fun toJson(list: List<Ctl>): String {
        val arr = JSONArray()
        for (c in list) {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("type", c.type)
            o.put("label", c.label)
            o.put("action", c.action?.name ?: "")
            o.put("x", c.x.toDouble())
            o.put("y", c.y.toDouble())
            o.put("w", c.w.toDouble())
            o.put("h", c.h.toDouble())
            o.put("key", c.key)
            o.put("aim", c.aim)
            o.put("sens", c.sens)
            arr.put(o)
        }
        return arr.toString()
    }

    private fun fromJson(s: String): MutableList<Ctl> {
        val arr = JSONArray(s)
        val l = ArrayList<Ctl>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val an = o.optString("action", "")
            val act = if (an.isEmpty()) null else runCatching { PadAction.valueOf(an) }.getOrNull()
            l.add(
                Ctl(
                    o.getString("id"),
                    o.getString("type"),
                    o.optString("label", ""),
                    act,
                    o.getDouble("x").toFloat(),
                    o.getDouble("y").toFloat(),
                    o.getDouble("w").toFloat(),
                    o.getDouble("h").toFloat(),
                    o.optString("key", ""),
                    o.optBoolean("aim", false),
                    o.optInt("sens", 100),
                ),
            )
        }
        return l
    }

    private fun loadLayout(): MutableList<Ctl> {
        val s = prefs.getString("layout3", null) ?: return defaultLayout()
        return try {
            fromJson(s)
        } catch (e: Exception) {
            defaultLayout()
        }
    }

    private fun saveLayout() {
        prefs.edit().putString("layout3", toJson(controls)).apply()
    }

    private fun saveSettings() {
        prefs.edit()
            .putInt("size", sizePct)
            .putInt("opacity", opacityPct)
            .putInt("look", lookPct)
            .apply()
    }

    private fun pushUndo() {
        undo.add(toJson(controls))
        if (undo.size > 30) undo.removeAt(0)
    }

    // ------------------------------------------------------------------ geometry

    private fun unit(): Float = min(width, height).toFloat() * 0.15f * (sizePct / 100f)

    private fun rectOf(c: Ctl): RectF {
        val u = unit()
        val hw = c.w * u / 2f
        val hh = c.h * u / 2f
        val cx = width * c.x
        val cy = height * c.y
        return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    private fun contains(c: Ctl, x: Float, y: Float): Boolean {
        val r = rectOf(c)
        val slop = unit() * 0.04f
        return x >= r.left - slop && x <= r.right + slop && y >= r.top - slop && y <= r.bottom + slop
    }

    private fun hit(x: Float, y: Float): Ctl? {
        if (!editMode) {
            if (contains(gear, x, y)) return gear
            if (contains(hideBtn, x, y)) return hideBtn
        }
        for (i in controls.indices.reversed()) {
            val c = controls[i]
            if (contains(c, x, y)) return c
        }
        return null
    }

    private fun toolbarRect(): RectF {
        val l = width * 0.273f + tbDx
        val t = height * 0.433f + tbDy
        return RectF(l, t, l + width * 0.501f, t + height * 0.321f)
    }

    private fun addRect(): RectF {
        val cx = width * 0.5f
        val cy = height * 0.865f
        val w = width * 0.165f
        val h = height * 0.126f
        return RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    private fun toolbarItemAt(x: Float, y: Float): Int {
        val tb = toolbarRect()
        val rowY = tb.top + tb.height() * 0.27f
        if (abs(y - rowY) <= tb.height() * 0.2f) {
            for (i in 0 until 5) {
                val cx = tb.left + tb.width() * iconX[i]
                if (abs(x - cx) <= tb.width() * 0.065f) return i
            }
            val saveCx = tb.left + tb.width() * 0.857f
            if (abs(x - saveCx) <= tb.width() * 0.125f) return 5
        }
        if (addRect().contains(x, y)) return 6
        return -1
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        alpha = if (editMode) 1f else opacityPct / 100f
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(lookDecay)
        if (lastFrame != GamepadFrame()) {
            lastFrame = GamepadFrame()
            onFrame(lastFrame)
        }
        super.onDetachedFromWindow()
    }

    private fun releaseAll() {
        touches.clear()
        held.clear()
        stickX = 0f
        stickY = 0f
        stickCtlId = null
        lookX = 0f
        lookY = 0f
        lookActive = false
        removeCallbacks(lookDecay)
        emit()
    }

    private fun enterEdit() {
        releaseAll()
        editBackup = toJson(controls)
        undo.clear()
        editMode = true
        alpha = 1f
        invalidate()
    }

    private fun exitEdit() {
        releaseAll()
        editMode = false
        alpha = opacityPct / 100f
        invalidate()
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        val u = unit()
        for (c in controls) drawCtl(canvas, c, u)
        if (editMode) {
            drawToolbar(canvas)
            drawAddButton(canvas)
        } else {
            drawCtl(canvas, gear, u)
            drawCtl(canvas, hideBtn, u)
            if (controls.isEmpty()) {
                text.textSize = u * 0.28f
                canvas.drawText("Tap the gear to add buttons", width * 0.5f, height * 0.27f + u * 0.75f, text)
            }
        }
    }

    private fun drawCtl(canvas: Canvas, c: Ctl, u: Float) {
        val r = rectOf(c)
        val rad = min(r.width(), r.height()) * 0.24f
        canvas.drawRoundRect(r, rad, rad, plate)
        if (held.contains(c.id)) canvas.drawRoundRect(r, rad, rad, pressedFill)
        if (editMode && c.id == lastTapId) canvas.drawRoundRect(r, rad, rad, pressedFill)
        canvas.drawRoundRect(r, rad, rad, if (editMode) editEdge else edge)
        when (c.type) {
            T_STICK -> drawStick(canvas, c, r)
            T_LOOK -> drawLook(canvas, c, r)
            else -> drawLabel(canvas, c.label, r)
        }
    }

    private fun drawLabel(canvas: Canvas, label: String, r: RectF) {
        if (label.isEmpty()) return
        var size = r.height() * 0.38f
        text.textSize = size
        val tw = text.measureText(label)
        val maxW = r.width() * 0.84f
        if (tw > maxW) {
            size *= maxW / tw
            text.textSize = size
        }
        canvas.drawText(label, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2f, text)
    }

    private fun drawStick(canvas: Canvas, c: Ctl, r: RectF) {
        val cx = r.centerX()
        val cy = r.centerY() + r.height() * 0.06f
        val ringR = r.width() * 0.40f
        canvas.drawCircle(cx, cy, ringR, ringPaint)
        val knobR = ringR * 0.42f
        val travel = ringR - knobR
        val active = stickCtlId == c.id
        val kx = if (active) cx + stickX * travel else cx
        val ky = if (active) cy + stickY * travel else cy
        canvas.drawCircle(kx, ky, knobR, knobPaint)
        text.textSize = r.height() * 0.11f
        canvas.drawText(c.label, cx, r.top + r.height() * 0.13f, text)
    }

    private fun drawLook(canvas: Canvas, c: Ctl, r: RectF) {
        val cx = r.centerX()
        val cy = r.centerY()
        val rr = r.width() * 0.2f
        canvas.drawCircle(cx, cy, rr, dimGlyph)
        if (c.label == "look2") {
            canvas.drawLine(cx - rr * 1.5f, cy, cx - rr * 0.6f, cy, dimGlyph)
            canvas.drawLine(cx + rr * 0.6f, cy, cx + rr * 1.5f, cy, dimGlyph)
            canvas.drawLine(cx, cy - rr * 1.5f, cx, cy - rr * 0.6f, dimGlyph)
            canvas.drawLine(cx, cy + rr * 0.6f, cx, cy + rr * 1.5f, dimGlyph)
        } else {
            canvas.drawCircle(cx, cy, rr * 0.35f, dimFill)
        }
    }

    private fun arrowArc(canvas: Canvas, cx: Float, cy: Float, r: Float, start: Float, sweep: Float) {
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), start, sweep, false, glyph)
        val dir = if (sweep >= 0f) 1f else -1f
        val a = Math.toRadians((start + sweep).toDouble())
        val ex = cx + r * cos(a).toFloat()
        val ey = cy + r * sin(a).toFloat()
        val tx = -sin(a).toFloat() * dir
        val ty = cos(a).toFloat() * dir
        val nx = cos(a).toFloat()
        val ny = sin(a).toFloat()
        val hl = r * 0.6f
        val path = Path()
        path.moveTo(ex + tx * hl, ey + ty * hl)
        path.lineTo(ex + nx * hl * 0.7f, ey + ny * hl * 0.7f)
        path.lineTo(ex - nx * hl * 0.7f, ey - ny * hl * 0.7f)
        path.close()
        canvas.drawPath(path, glyphFill)
    }

    private fun drawToolbar(canvas: Canvas) {
        val tb = toolbarRect()
        val rr = tb.height() * 0.14f
        canvas.drawRoundRect(tb, rr, rr, tbFill)
        val rowY = tb.top + tb.height() * 0.27f
        val ir = tb.height() * 0.085f
        glyph.strokeWidth = max(2f, tb.height() * 0.02f)

        // 0: drag handle
        var cx = tb.left + tb.width() * iconX[0]
        for (ox in floatArrayOf(-ir * 0.45f, ir * 0.45f)) {
            for (oy in floatArrayOf(-ir * 0.8f, 0f, ir * 0.8f)) {
                canvas.drawCircle(cx + ox, rowY + oy, ir * 0.18f, glyphFill)
            }
        }
        // 1: cancel
        cx = tb.left + tb.width() * iconX[1]
        canvas.drawLine(cx - ir, rowY - ir, cx + ir, rowY + ir, glyph)
        canvas.drawLine(cx - ir, rowY + ir, cx + ir, rowY - ir, glyph)
        // 2: reset to default
        cx = tb.left + tb.width() * iconX[2]
        arrowArc(canvas, cx, rowY, ir, -60f, 300f)
        // 3: undo
        cx = tb.left + tb.width() * iconX[3]
        arrowArc(canvas, cx, rowY, ir, -20f, -220f)
        // 4: settings sliders
        cx = tb.left + tb.width() * iconX[4]
        for (k in -1..1) {
            val yy = rowY + k * ir * 0.8f
            canvas.drawLine(cx - ir, yy, cx + ir, yy, glyph)
            canvas.drawCircle(cx + k * ir * 0.45f, yy, ir * 0.24f, glyphFill)
        }
        // 5: Save pill
        val sx = tb.left + tb.width() * 0.857f
        val pill = RectF(sx - tb.width() * 0.1215f, rowY - tb.height() * 0.195f, sx + tb.width() * 0.1215f, rowY + tb.height() * 0.195f)
        canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, saveFill)
        val ck = pill.height() * 0.17f
        val ckx = pill.left + pill.width() * 0.26f
        darkStroke.strokeWidth = max(3f, pill.height() * 0.07f)
        canvas.drawLine(ckx - ck, rowY, ckx - ck * 0.3f, rowY + ck * 0.7f, darkStroke)
        canvas.drawLine(ckx - ck * 0.3f, rowY + ck * 0.7f, ckx + ck, rowY - ck * 0.7f, darkStroke)
        darkText.textSize = pill.height() * 0.46f
        canvas.drawText("Save", pill.left + pill.width() * 0.63f, rowY - (darkText.descent() + darkText.ascent()) / 2f, darkText)

        // Hint text
        var hs = tb.height() * 0.125f
        hint.textSize = hs
        val line1 = "Double-tap a button to edit it. Drag to move"
        val maxW = tb.width() * 0.92f
        val w1 = hint.measureText(line1)
        if (w1 > maxW) {
            hs *= maxW / w1
            hint.textSize = hs
        }
        val hx = tb.left + tb.width() * 0.045f
        canvas.drawText(line1, hx, tb.top + tb.height() * 0.68f, hint)
        canvas.drawText("controls.", hx, tb.top + tb.height() * 0.88f, hint)
    }

    private fun drawAddButton(canvas: Canvas) {
        val r = addRect()
        canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, addFill)
        text.textSize = r.height() * 0.36f
        val old = text.color
        text.color = Color.WHITE
        canvas.drawText("Add button", r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2f, text)
        text.color = old
    }

    // ------------------------------------------------------------------ touch

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                down(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    move(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = event.actionIndex
                up(event.getPointerId(i), event.getX(i), event.getY(i), false)
            }
            MotionEvent.ACTION_CANCEL -> {
                val ids = ArrayList(touches.keys)
                for (id in ids) up(id, 0f, 0f, true)
            }
        }
        emit()
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun down(id: Int, x: Float, y: Float) {
        val t = if (editMode) editDown(x, y) else playDown(x, y)
        t.lastX = x
        t.lastY = y
        t.downX = x
        t.downY = y
        touches[id] = t
    }

    private fun playDown(x: Float, y: Float): Touch {
        val c = hit(x, y)
        if (c != null) {
            if (c.type == T_GEAR) {
                enterEdit()
                return Touch(TK_NONE, null)
            }
            if (c.type == T_HIDE) {
                onHide()
                return Touch(TK_NONE, null)
            }
            if (c.type == T_KEY) {
                held.add(c.id)
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (c.key.isNotEmpty()) kbmSink?.invoke(c.key, true)
                val kt = Touch(TK_KEY, c.id)
                kt.aim = c.aim
                return kt
            }
            if (c.type == T_STICK) {
                stickCtlId = c.id
                updateStick(c, x, y)
                return Touch(TK_STICK, c.id)
            }
        }
        // A look pad or empty screen: drag to look around.
        if (lookActive) return Touch(TK_NONE, null)
        lookActive = true
        return Touch(TK_LOOK, if (c != null && c.type == T_LOOK) c.id else null)
    }

    private fun editDown(x: Float, y: Float): Touch {
        val item = toolbarItemAt(x, y)
        if (item >= 0) {
            val t = Touch(TK_TOOLBAR, null)
            t.toolbarItem = item
            return t
        }
        val c = hit(x, y)
        if (c != null) {
            val t = Touch(TK_DRAG, c.id)
            t.offX = width * c.x - x
            t.offY = height * c.y - y
            return t
        }
        return Touch(TK_NONE, null)
    }

    private fun move(id: Int, x: Float, y: Float) {
        val t = touches[id] ?: return
        if (editMode) {
            editMove(t, x, y)
        } else if (t.kind == TK_STICK) {
            val c = controls.firstOrNull { it.id == t.ctlId }
            if (c != null) updateStick(c, x, y)
        } else if (t.kind == TK_LOOK || (t.kind == TK_KEY && t.aim)) {
            applyLook(t, x, y)
        }
        t.lastX = x
        t.lastY = y
    }

    private fun applyLook(t: Touch, x: Float, y: Float) {
        val dx = x - t.lastX
        val dy = y - t.lastY
        if (dx != 0f || dy != 0f) {
            val own = controls.firstOrNull { it.id == t.ctlId }?.sens ?: 100
            val gain = 0.25f * (lookPct / 100f) * (own / 100f) / resources.displayMetrics.density
            lookX = (dx * gain).coerceIn(-1f, 1f)
            lookY = (dy * gain).coerceIn(-1f, 1f)
            removeCallbacks(lookDecay)
            postDelayed(lookDecay, 45)
        }
    }

    private fun editMove(t: Touch, x: Float, y: Float) {
        if (t.kind == TK_DRAG) {
            if (!t.moved && hypot(x - t.downX, y - t.downY) > dp(8f)) {
                t.moved = true
                pushUndo()
            }
            if (t.moved) {
                val c = controls.firstOrNull { it.id == t.ctlId }
                if (c != null) {
                    c.x = ((x + t.offX) / width).coerceIn(0.02f, 0.98f)
                    c.y = ((y + t.offY) / height).coerceIn(0.03f, 0.97f)
                }
            }
        } else if (t.kind == TK_TOOLBAR && t.toolbarItem == 0) {
            tbDx += x - t.lastX
            tbDy += y - t.lastY
            val tb = toolbarRect()
            if (tb.left < 0f) tbDx -= tb.left
            if (tb.right > width) tbDx -= tb.right - width
            if (tb.top < 0f) tbDy -= tb.top
            if (tb.bottom > height) tbDy -= tb.bottom - height
        }
    }

    private fun up(id: Int, x: Float, y: Float, cancelled: Boolean) {
        val t = touches.remove(id) ?: return
        if (editMode) {
            if (cancelled) return
            if (t.kind == TK_DRAG && !t.moved) {
                val c = controls.firstOrNull { it.id == t.ctlId }
                if (c != null) {
                    val now = System.currentTimeMillis()
                    if (lastTapId == c.id && now - lastTapTime < 450) {
                        lastTapId = ""
                        showCustomize(c)
                    } else {
                        lastTapId = c.id
                        lastTapTime = now
                    }
                }
            } else if (t.kind == TK_TOOLBAR && toolbarItemAt(x, y) == t.toolbarItem) {
                toolbarAction(t.toolbarItem)
            }
            return
        }
        when (t.kind) {
            TK_KEY -> {
                val k = t.ctlId
                if (k != null) {
                    held.remove(k)
                    val kc = controls.firstOrNull { it.id == k }
                    if (kc != null && kc.key.isNotEmpty()) kbmSink?.invoke(kc.key, false)
                    if (t.aim) {
                        lookX = 0f
                        lookY = 0f
                        removeCallbacks(lookDecay)
                    }
                }
            }
            TK_STICK -> {
                stickX = 0f
                stickY = 0f
                stickCtlId = null
            }
            TK_LOOK -> {
                lookActive = false
                lookX = 0f
                lookY = 0f
                removeCallbacks(lookDecay)
            }
        }
    }

    private fun updateStick(c: Ctl, x: Float, y: Float) {
        val r = rectOf(c)
        val cx = r.centerX()
        val cy = r.centerY() + r.height() * 0.06f
        val ringR = r.width() * 0.40f
        var dx = (x - cx) / ringR
        var dy = (y - cy) / ringR
        val len = hypot(dx, dy)
        if (len > 1f) {
            dx /= len
            dy /= len
        }
        stickX = dx
        stickY = dy
    }

    // ------------------------------------------------------------------ editor actions

    private fun toolbarAction(item: Int) {
        when (item) {
            1 -> {
                controls = try {
                    fromJson(editBackup)
                } catch (e: Exception) {
                    defaultLayout()
                }
                exitEdit()
            }
            2 -> chooseReset()
            3 -> {
                if (undo.isNotEmpty()) {
                    val s = undo.removeAt(undo.size - 1)
                    controls = try {
                        fromJson(s)
                    } catch (e: Exception) {
                        controls
                    }
                }
            }
            4 -> showSettings()
            5 -> {
                saveLayout()
                exitEdit()
            }
            6 -> chooseAdd()
        }
    }

    private fun chooseReset() {
        val items = arrayOf("Clear all buttons", "Load the sample layout")
        AlertDialog.Builder(context)
            .setTitle("Reset layout")
            .setItems(items) { _, which ->
                pushUndo()
                controls = if (which == 0) defaultLayout() else sampleLayout()
                invalidate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseAdd() {
        val items = arrayOf("Button (key or mouse button)", "Move joystick (WASD)", "Look pad")
        AlertDialog.Builder(context)
            .setTitle("Add")
            .setItems(items) { _, which ->
                pushUndo()
                val id = "k" + System.currentTimeMillis()
                val c = when (which) {
                    1 -> Ctl(id, T_STICK, "WASD", null, 0.2f, 0.7f, 2.2f, 2.2f)
                    2 -> Ctl(id, T_LOOK, "look2", null, 0.8f, 0.4f, 2.0f, 2.0f)
                    else -> Ctl(id, T_KEY, "?", PadAction.A, 0.5f, 0.45f, 1f, 1f)
                }
                controls.add(c)
                invalidate()
                if (which == 0) showCustomize(c)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun scroll(v: View): ScrollView {
        val sv = ScrollView(context)
        sv.addView(v)
        return sv
    }

    private fun confirm(message: String, onYes: () -> Unit) {
        AlertDialog.Builder(context)
            .setMessage(message)
            .setPositiveButton("Yes") { _, _ -> onYes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addSlider(box: LinearLayout, title: String, lo: Int, hi: Int, value: Int, onChange: (Int) -> Unit) {
        val tv = TextView(context)
        tv.text = "$title: $value"
        val sb = SeekBar(context)
        sb.max = hi - lo
        sb.progress = (value - lo).coerceIn(0, hi - lo)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = p + lo
                tv.text = "$title: $v"
                onChange(v)
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}

            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        box.addView(tv)
        box.addView(sb)
    }

    private fun newBox(): LinearLayout {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        val pad = dp(18f).toInt()
        box.setPadding(pad, pad / 2, pad, 0)
        return box
    }

    private fun showSettings() {
        val box = newBox()
        addSlider(box, "Button size %", 40, 200, sizePct) {
            sizePct = it
            invalidate()
        }
        addSlider(box, "Opacity %", 20, 100, opacityPct) { opacityPct = it }
        addSlider(box, "Look sensitivity %", 30, 300, lookPct) { lookPct = it }
        AlertDialog.Builder(context)
            .setTitle("Settings")
            .setView(scroll(box))
            .setPositiveButton("Done", null)
            .setOnDismissListener { saveSettings() }
            .show()
    }

    private fun pickKey(onPick: (KeyDef) -> Unit) {
        val box = newBox()
        val search = EditText(context)
        search.hint = "Search: F, Shift, Mouse 1, Space..."
        search.setSingleLine()
        box.addView(search)
        val list = ListView(context)
        list.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.4f).toInt(),
        )
        box.addView(list)
        val shown = ArrayList<KeyDef>()
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, ArrayList<String>())
        fun refill(q: String) {
            shown.clear()
            val ql = q.trim().lowercase()
            for (k in KEYDEFS) {
                if (ql.isEmpty() || k.label.lowercase().contains(ql) || k.group.lowercase().contains(ql)) shown.add(k)
            }
            adapter.clear()
            for (k in shown) adapter.add(k.group + "  -  " + k.label)
            adapter.notifyDataSetChanged()
        }
        refill("")
        list.adapter = adapter
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                refill(s?.toString() ?: "")
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        val dlg = AlertDialog.Builder(context)
            .setTitle("Choose key or mouse button")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .create()
        list.setOnItemClickListener { _, _, pos, _ ->
            if (pos in shown.indices) onPick(shown[pos])
            dlg.dismiss()
        }
        dlg.show()
    }

    private fun showCustomize(c: Ctl) {
        val box = newBox()
        val isKey = c.type == T_KEY
        var pickedKey = c.key
        var labelEdit: EditText? = null
        var spinner: Spinner? = null
        var aimBox: CheckBox? = null
        val choices: List<PadAction?> = listOf<PadAction?>(null) + PadAction.values().toList()
        if (isKey) {
            val lt = TextView(context)
            lt.text = "Label"
            box.addView(lt)
            val le = EditText(context)
            le.setText(c.label)
            le.inputType = InputType.TYPE_CLASS_TEXT
            le.setSingleLine()
            box.addView(le)
            labelEdit = le

            val kb = Button(context)
            kb.text = if (pickedKey.isEmpty()) "Choose key or mouse button" else "Key: " + keyLabel(pickedKey)
            box.addView(kb)

            val at = TextView(context)
            at.text = "Xbox button sent to the game"
            box.addView(at)
            val sp = Spinner(context)
            val names = choices.map { if (it == null) "None" else actionName(it) }
            sp.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, names)
            sp.setSelection(max(0, choices.indexOf(c.action)))
            box.addView(sp)
            spinner = sp

            kb.setOnClickListener {
                pickKey { def ->
                    pickedKey = def.id
                    kb.text = "Key: " + def.label
                    le.setText(def.abbr)
                    sp.setSelection(max(0, choices.indexOf(def.emu)))
                }
            }

            val cb = CheckBox(context)
            cb.text = "Look/aim while held (drag on this button)"
            cb.isChecked = c.aim
            box.addView(cb)
            aimBox = cb
        }
        var newSize = (c.w * 100f).toInt().coerceIn(30, 300)
        addSlider(box, "Size %", 30, 300, newSize) { newSize = it }
        var newSens = c.sens.coerceIn(20, 400)
        if (c.type == T_KEY || c.type == T_LOOK) {
            addSlider(box, "Look sensitivity %", 20, 400, newSens) { newSens = it }
        }

        val leOut = labelEdit
        val spOut = spinner
        val cbOut = aimBox
        AlertDialog.Builder(context)
            .setTitle("Edit button")
            .setView(scroll(box))
            .setPositiveButton("OK") { _, _ ->
                pushUndo()
                if (leOut != null) {
                    val s = leOut.text.toString().trim()
                    if (s.isNotEmpty()) c.label = s.take(8)
                }
                if (spOut != null) c.action = choices[spOut.selectedItemPosition]
                if (isKey) c.key = pickedKey
                if (cbOut != null) c.aim = cbOut.isChecked
                c.sens = newSens
                val target = newSize / 100f
                if (c.w > 0f) {
                    val factor = target / c.w
                    c.w = target
                    c.h = c.h * factor
                }
                invalidate()
            }
            .setNeutralButton("Delete") { _, _ ->
                pushUndo()
                controls.remove(c)
                invalidate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ output

    private fun emit() {
        val frame = buildFrame()
        if (frame != lastFrame) {
            lastFrame = frame
            onFrame(frame)
        }
    }

    private fun buildFrame(): GamepadFrame {
        val actions = HashSet<PadAction>()
        for (id in held) {
            val a = controls.firstOrNull { it.id == id }?.action
            if (a != null) actions.add(a)
        }
        fun on(a: PadAction) = actions.contains(a)

        var lx = (if (on(PadAction.STICK_RIGHT)) 1f else 0f) - (if (on(PadAction.STICK_LEFT)) 1f else 0f)
        var ly = (if (on(PadAction.STICK_DOWN)) 1f else 0f) - (if (on(PadAction.STICK_UP)) 1f else 0f)
        if (lx != 0f && ly != 0f) {
            lx *= 0.7071f
            ly *= 0.7071f
        }
        if (stickX != 0f || stickY != 0f) {
            lx = stickX
            ly = stickY
        }
        var kx = (if (on(PadAction.RSTICK_RIGHT)) 1f else 0f) - (if (on(PadAction.RSTICK_LEFT)) 1f else 0f)
        var ky = (if (on(PadAction.RSTICK_DOWN)) 1f else 0f) - (if (on(PadAction.RSTICK_UP)) 1f else 0f)
        if (kx != 0f && ky != 0f) {
            kx *= 0.7071f
            ky *= 0.7071f
        }

        return GamepadFrame(
            menu = on(PadAction.MENU),
            view = on(PadAction.VIEW),
            a = on(PadAction.A),
            b = on(PadAction.B),
            x = on(PadAction.X),
            y = on(PadAction.Y),
            dpadUp = on(PadAction.DPAD_UP),
            dpadDown = on(PadAction.DPAD_DOWN),
            dpadLeft = on(PadAction.DPAD_LEFT),
            dpadRight = on(PadAction.DPAD_RIGHT),
            leftShoulder = on(PadAction.LB),
            rightShoulder = on(PadAction.RB),
            leftThumb = on(PadAction.L3),
            rightThumb = on(PadAction.R3),
            // Android convention: down = +1 (the serializer flips it for xCloud).
            leftThumbX = lx,
            leftThumbY = ly,
            rightThumbX = if (lookX != 0f) lookX else kx,
            rightThumbY = if (lookY != 0f) lookY else ky,
            leftTrigger = if (on(PadAction.LT)) 1f else 0f,
            rightTrigger = if (on(PadAction.RT)) 1f else 0f,
        )
    }
}
