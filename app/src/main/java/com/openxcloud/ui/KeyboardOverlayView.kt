package com.openxcloud.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.openxcloud.input.GamepadFrame
import kotlin.math.hypot
import kotlin.math.min

/** What a keyboard key does on the Xbox pad. */
enum class PadAction {
    STICK_UP, STICK_DOWN, STICK_LEFT, STICK_RIGHT,
    RSTICK_UP, RSTICK_DOWN, RSTICK_LEFT, RSTICK_RIGHT,
    A, B, X, Y,
    LB, RB, LT, RT,
    L3, R3,
    VIEW, MENU,
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
}

data class OverlayKey(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val widthUnits: Float,
    val action: PadAction?,
)

/** THE place to edit the layout and the key to pad mapping. */
object KeyboardLayout {
    const val LOOK_X = 0.88f
    const val LOOK_Y = 0.72f
    const val LOOK_RADIUS = 0.15f

    val keys: List<OverlayKey> = listOf(
        OverlayKey("W", "W", 0.150f, 0.58f, 1f, PadAction.STICK_UP),
        OverlayKey("A", "A", 0.105f, 0.69f, 1f, PadAction.STICK_LEFT),
        OverlayKey("S", "S", 0.150f, 0.69f, 1f, PadAction.STICK_DOWN),
        OverlayKey("D", "D", 0.195f, 0.69f, 1f, PadAction.STICK_RIGHT),
        OverlayKey("SHIFT", "Shift", 0.105f, 0.80f, 1f, PadAction.L3),
        OverlayKey("CTRL", "Ctrl", 0.150f, 0.80f, 1f, PadAction.B),
        OverlayKey("SPACE", "Space", 0.235f, 0.80f, 1.9f, PadAction.A),

        OverlayKey("Q", "Q", 0.615f, 0.58f, 1f, PadAction.Y),
        OverlayKey("E", "E", 0.660f, 0.58f, 1f, PadAction.X),
        OverlayKey("F", "F", 0.705f, 0.58f, 1f, PadAction.B),
        OverlayKey("R", "R", 0.660f, 0.69f, 1f, PadAction.RB),
        OverlayKey("C", "C", 0.615f, 0.69f, 1f, PadAction.LB),
        OverlayKey("G", "G", 0.705f, 0.69f, 1f, PadAction.R3),
        OverlayKey("RMB", "RMB", 0.615f, 0.80f, 1.6f, PadAction.LT),
        OverlayKey("LMB", "LMB", 0.725f, 0.80f, 1.6f, PadAction.RT),

        OverlayKey("TAB", "Tab", 0.060f, 0.08f, 1.2f, PadAction.VIEW),
        OverlayKey("ESC", "Esc", 0.115f, 0.08f, 1.2f, PadAction.MENU),

        OverlayKey("N1", "1", 0.440f, 0.19f, 1f, PadAction.DPAD_UP),
        OverlayKey("N2", "2", 0.485f, 0.19f, 1f, PadAction.DPAD_RIGHT),
        OverlayKey("N3", "3", 0.530f, 0.19f, 1f, PadAction.DPAD_DOWN),
        OverlayKey("N4", "4", 0.575f, 0.19f, 1f, PadAction.DPAD_LEFT),

        OverlayKey("HIDE", "⌨", 0.500f, 0.065f, 1f, null),
    )
}

@SuppressLint("ViewConstructor")
class KeyboardOverlayView(
    context: Context,
    scalePercent: Int,
    opacityPercent: Int,
    private val tint: Int = 0xFF7BE33A.toInt(),
    private val keys: List<OverlayKey> = KeyboardLayout.keys,
    private val onFrame: (GamepadFrame) -> Unit,
    private val onHide: () -> Unit,
) : View(context) {

    private val scale = scalePercent.coerceIn(40, 160) / 100f
    private val opacity = opacityPercent.coerceIn(10, 100) / 100f

    private val held = LinkedHashSet<String>()
    private var lookPointer = -1
    private var lookX = 0f
    private var lookY = 0f
    private var lastFrame = GamepadFrame()

    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(110, 16, 26, 38)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
        color = tint
    }
    private val pressedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(150, Color.red(tint), Color.green(tint), Color.blue(tint))
    }
    private val knobFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(190, Color.red(tint), Color.green(tint), Color.blue(tint))
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(255, 233, 239, 247)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun keySize(): Float = min(width, height).toFloat() * 0.085f * scale

    private fun keyRect(k: OverlayKey): RectF {
        val size = keySize()
        val w = size * k.widthUnits
        val cx = width * k.x
        val cy = height * k.y
        return RectF(cx - w / 2f, cy - size / 2f, cx + w / 2f, cy + size / 2f)
    }

    private fun lookCx() = width * KeyboardLayout.LOOK_X
    private fun lookCy() = height * KeyboardLayout.LOOK_Y
    private fun lookRadius() = min(width, height) * KeyboardLayout.LOOK_RADIUS * scale

    private fun inLook(x: Float, y: Float) = hypot(x - lookCx(), y - lookCy()) <= lookRadius()

    private fun keyAt(x: Float, y: Float): OverlayKey? {
        val slop = keySize() * 0.06f
        return keys.firstOrNull { k ->
            val r = keyRect(k)
            x >= r.left - slop && x <= r.right + slop && y >= r.top - slop && y <= r.bottom + slop
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        alpha = opacity
    }

    override fun onDetachedFromWindow() {
        if (lastFrame != GamepadFrame()) {
            lastFrame = GamepadFrame()
            onFrame(lastFrame)
        }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val size = keySize()
        val radius = size * 0.22f
        text.textSize = size * 0.34f
        for (k in keys) {
            val r = keyRect(k)
            canvas.drawRoundRect(r, radius, radius, plate)
            if (held.contains(k.id)) canvas.drawRoundRect(r, radius, radius, pressedFill)
            canvas.drawRoundRect(r, radius, radius, edge)
            canvas.drawText(k.label, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2f, text)
        }

        val lr = lookRadius()
        val cx = lookCx()
        val cy = lookCy()
        canvas.drawCircle(cx, cy, lr, plate)
        canvas.drawCircle(cx, cy, lr, edge)
        val knobR = lr * 0.38f
        val travel = lr - knobR
        canvas.drawCircle(cx + lookX * travel, cy + lookY * travel, knobR, knobFill)
        text.textSize = size * 0.26f
        canvas.drawText("LOOK", cx, cy - lr - dp(6f), text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val hit = keyAt(event.x, event.y)
            if (hit == null && !inLook(event.x, event.y)) return false
            if (hit != null && hit.action == null) {
                onHide()
                return true
            }
        }

        val lifted = when (action) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> event.actionIndex
            else -> -1
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            releaseAll()
            return true
        }

        val before = HashSet(held)
        held.clear()
        var lookStillDown = false
        for (i in 0 until event.pointerCount) {
            if (i == lifted) continue
            val id = event.getPointerId(i)
            val x = event.getX(i)
            val y = event.getY(i)
            if (id == lookPointer || (lookPointer == -1 && inLook(x, y))) {
                lookPointer = id
                lookStillDown = true
                val lr = lookRadius()
                var dx = (x - lookCx()) / lr
                var dy = (y - lookCy()) / lr
                val len = hypot(dx, dy)
                if (len > 1f) {
                    dx /= len
                    dy /= len
                }
                lookX = dx
                lookY = dy
            } else {
                keyAt(x, y)?.takeIf { it.action != null }?.let { held.add(it.id) }
            }
        }
        if (!lookStillDown) {
            lookPointer = -1
            lookX = 0f
            lookY = 0f
        }

        if (held.any { it !in before }) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        emit()
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun releaseAll() {
        held.clear()
        lookPointer = -1
        lookX = 0f
        lookY = 0f
        emit()
        invalidate()
    }

    private fun emit() {
        val frame = buildFrame()
        if (frame != lastFrame) {
            lastFrame = frame
            onFrame(frame)
        }
    }

    private fun buildFrame(): GamepadFrame {
        val actions = HashSet<PadAction>()
        for (id in held) keys.firstOrNull { it.id == id }?.action?.let { actions.add(it) }
        fun on(a: PadAction) = actions.contains(a)

        var lx = (if (on(PadAction.STICK_RIGHT)) 1f else 0f) - (if (on(PadAction.STICK_LEFT)) 1f else 0f)
        var ly = (if (on(PadAction.STICK_DOWN)) 1f else 0f) - (if (on(PadAction.STICK_UP)) 1f else 0f)
        if (lx != 0f && ly != 0f) {
            lx *= 0.7071f
            ly *= 0.7071f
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
            leftThumbX = lx,
            leftThumbY = ly,
            rightThumbX = if (lookX != 0f) lookX else kx,
            rightThumbY = if (lookY != 0f) lookY else ky,
            leftTrigger = if (on(PadAction.LT)) 1f else 0f,
            rightTrigger = if (on(PadAction.RT)) 1f else 0f,
        )
    }
}
