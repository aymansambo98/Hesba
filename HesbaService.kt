package app.hesba

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reads the visible text of the ride apps listed in accessibility_config.xml and shows a
 * draggable bubble with the verdict. It only reads. It never clicks, accepts or rejects.
 */
class HesbaService : AccessibilityService() {
    private var wm: WindowManager? = null
    private var box: LinearLayout? = null
    private var l1: TextView? = null
    private var l2: TextView? = null
    private var l3: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var attached = false
    private var last = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val hider = Runnable { hide() }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val now = SystemClock.uptimeMillis()
        if (now - last < 350) return
        last = now

        val root = rootInActiveWindow ?: return
        val texts = ArrayList<String>()
        collect(root, texts, 0)

        val rules = Rules.load(this)
        if (rules.debug) {
            getSharedPreferences("hesba", MODE_PRIVATE).edit()
                .putString("dump", texts.joinToString("\n")).apply()
        }

        val ride = RideParser.parse(texts)
        if (ride == null) {
            hide()
            return
        }
        show(Calculator.evaluate(ride, rules))
        handler.removeCallbacks(hider)
        handler.postDelayed(hider, 3000) // the app only sends events while it is in front
    }

    override fun onInterrupt() = hide()

    override fun onDestroy() {
        hide()
        super.onDestroy()
    }

    private fun collect(n: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (n == null || depth > 40) return
        val t = n.text?.toString() ?: n.contentDescription?.toString()
        if (!t.isNullOrBlank()) out.add(t)
        for (i in 0 until n.childCount) collect(n.getChild(i), out, depth + 1)
    }

    private fun dp(x: Int) = (x * resources.displayMetrics.density).roundToInt()

    private fun ensureBox() {
        if (box != null) return
        val prefs = getSharedPreferences("hesba", MODE_PRIVATE)
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        fun tv(size: Float, bold: Boolean) = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        l1 = tv(20f, true); l2 = tv(13f, false); l3 = tv(12f, false).apply { visibility = View.GONE }
        b.addView(l1); b.addView(l2); b.addView(l3)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("bx", dp(12))
            y = prefs.getInt("by", dp(140))
        }
        lp = params

        b.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                val p = lp ?: return false
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = p.x; oy = p.y; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        p.x = ox + dx; p.y = oy + dy
                        wm?.updateViewLayout(v, p)
                    }
                    MotionEvent.ACTION_UP -> {
                        if (moved) {
                            prefs.edit().putInt("bx", p.x).putInt("by", p.y).apply()
                        } else {
                            l3?.visibility = if (l3?.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        }
                    }
                }
                return true
            }
        })
        box = b
    }

    private fun show(v: Verdict) {
        ensureBox()
        val color = when (v.state) {
            State.GOOD -> Color.parseColor("#1F9D63")
            State.WARN -> Color.parseColor("#C98A0B")
            State.BAD -> Color.parseColor("#C8453B")
        }
        box?.background = GradientDrawable().apply {
            setColor(color); cornerRadius = dp(14).toFloat()
        }
        l1?.text = "${"%.1f".format(v.ppk)} ج/كم"
        val hourText = if (v.perHour > 0) "${v.perHour.roundToInt()} ج/س · " else ""
        l2?.text = "${hourText}صافي ${v.net.roundToInt()}"
        l3?.text = buildString {
            append("أقل سعر مناسب ${v.minOffer.roundToInt()} ج")
            if (v.failed.isNotEmpty()) append("\n").append(v.failed.joinToString("، "))
        }
        if (!attached) {
            wm?.addView(box, lp)
            attached = true
        }
    }

    private fun hide() {
        handler.removeCallbacks(hider)
        if (attached) {
            try { wm?.removeView(box) } catch (_: Exception) {}
            attached = false
        }
    }
}
