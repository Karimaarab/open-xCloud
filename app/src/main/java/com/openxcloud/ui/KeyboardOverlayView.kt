package com.openxcloud.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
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
)

private class Touch(val kind: Int, val ctlId: String?) {
    var lastX = 0f
    var lastY = 0f
    var downX = 0f
    var downY = 0f
    var offX = 0f
    var offY = 0f
    var moved = false
    var toolbarItem = -1
}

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

    private fun defaultLayout(): MutableList<Ctl> {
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
                ),
            )
        }
        return l
    }

    private fun loadLayout(): MutableList<Ctl> {
        val s = prefs.getString("layout", null) ?: return defaultLayout()
        return try {
            fromJson(s)
        } catch (e: Exception) {
            defaultLayout()
        }
    }

    private fun saveLayout() {
        prefs.edit().putString("layout", toJson(controls)).apply()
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
        }
    }

    private fun drawCtl(canvas: Canvas, c: Ctl, u: Float) {
        val r = rectOf(c)
        val rad = min(r.width(), r.height()) * 0.24f
        canvas.drawRoundRect(r, rad, rad, plate)
        if (held.contains(c.id)) canvas.drawRoundRect(r, rad, rad, pressedFill)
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
                canvas.drawCircle(cx + ox, rowY + oy, ir * 0.18f,
