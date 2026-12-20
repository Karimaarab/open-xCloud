import os, re, sys

UI = "app/src/main/java/com/openxcloud/ui"
INP = "app/src/main/java/com/openxcloud/input"
for p in (UI, INP):
    if not os.path.isdir(p):
        sys.exit("Run this from inside the open-xCloud folder (cd ~/open-xCloud).")
if not os.path.exists(os.path.join(UI, "KeyboardOverlayView.kt")):
    sys.exit("KeyboardOverlayView.kt is missing; run git pull first.")

def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()

def write(path, text):
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)

path = os.path.join(INP, "GamepadInputHandler.kt")
s = read(path)
if "keyboardRef" in s:
    print("--  GamepadInputHandler.kt already patched")
else:
    a = "    private val virtualRef = AtomicReference(GamepadFrame())\n"
    b = "    fun snapshot(): GamepadFrame = merge(stateRef.get(), virtualRef.get())\n"
    c = "    private fun merge(physical: GamepadFrame, virtual: GamepadFrame): GamepadFrame = GamepadFrame("
    for x in (a, b, c):
        if s.count(x) != 1:
            sys.exit("GamepadInputHandler.kt differs from the expected version; send it to Claude.")
    s = s.replace(a, a + "    private val keyboardRef = AtomicReference(GamepadFrame())\n")
    s = s.replace(b, "    fun snapshot(): GamepadFrame = merge(merge(stateRef.get(), virtualRef.get()), keyboardRef.get())\n")
    s = s.replace(c, """    fun setKeyboardState(frame: GamepadFrame) {
        keyboardRef.set(frame)
        onStateChanged?.invoke(snapshot(), true)
    }

    fun clearKeyboardState() {
        keyboardRef.set(GamepadFrame())
        onStateChanged?.invoke(snapshot(), true)
    }

""" + c)
    write(path, s)
    print("ok  GamepadInputHandler.kt patched")

path = os.path.join(UI, "StreamActivity.kt")
s = read(path)
if "showKeyboardOverlay" in s:
    print("--  StreamActivity.kt already patched")
else:
    funcs = """    // ---- On-screen keyboard overlay ------------------------------------------------------
    private var keyboardOverlay: KeyboardOverlayView? = null
    private val keyboardScalePercent = 100
    private val keyboardOpacityPercent = 85

    private fun showKeyboardOverlay(show: Boolean) {
        keyboardOverlay?.let { runCatching { rootView.removeView(it) } }
        keyboardOverlay = null
        inputHandler.clearKeyboardState()
        if (show) {
            val view = KeyboardOverlayView(
                this,
                scalePercent = keyboardScalePercent,
                opacityPercent = keyboardOpacityPercent,
                tint = settings.padTint,
                onFrame = { frame -> inputHandler.setKeyboardState(frame) },
                onHide = {
                    rootView.post {
                        showKeyboardOverlay(false)
                        if (::sessionMenuOverlay.isInitialized &&
                            sessionMenuOverlay.visibility == View.VISIBLE
                        ) {
                            rebuildSessionMenu()
                        }
                    }
                },
            )
            view.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            rootView.addView(view)
            keyboardOverlay = view
            if (::sessionPill.isInitialized) sessionPill.bringToFront()
            if (::sessionMenuOverlay.isInitialized) sessionMenuOverlay.bringToFront()
            menuOverlay.bringToFront()
            confirmOverlay.bringToFront()
        }
        if (::touchControls.isInitialized) {
            if (show) {
                touchControls.visibility = View.GONE
                inputHandler.clearVirtualState()
            } else if (settings.padShow != "OFF") {
                touchControls.visibility = View.VISIBLE
            }
        }
        Diagnostics.event("on-screen keyboard: " + (if (show) "shown" else "hidden"))
    }

"""
    anchor = "    private fun buildTouchPad() {\n"
    if s.count(anchor) != 1:
        sys.exit("Could not find buildTouchPad() in StreamActivity.kt; send the file to Claude.")
    s = s.replace(anchor, funcs + anchor)

    pat = re.compile(r'(settings\.touchPadLayout = ""\s*\n\s*redrawPad\(\)\s*\n\s*rebuildSessionMenu\(\)\s*\n\s*\},\n)')
    if len(pat.findall(s)) != 1:
        sys.exit("Could not find the preset button in StreamActivity.kt; send the file to Claude.")
    button = """                    Triple(R.drawable.ic_pad, "Keyboard", keyboardOverlay != null) to {
                        showKeyboardOverlay(keyboardOverlay == null)
                        rebuildSessionMenu()
                    },
"""
    s = pat.sub(lambda m: m.group(1) + button, s, count=1)

    a = '        inputHandler.clearVirtualState()\n        Diagnostics.event("stream activity destroyed")'
    if s.count(a) != 1:
        sys.exit("Could not find onDestroy cleanup; send the file to Claude.")
    s = s.replace(a, '        inputHandler.clearVirtualState()\n        inputHandler.clearKeyboardState()\n        Diagnostics.event("stream activity destroyed")')
    write(path, s)
    print("ok  StreamActivity.kt patched")

print("Done.")
