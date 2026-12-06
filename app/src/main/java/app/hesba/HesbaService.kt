package app.hesba

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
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
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reads the visible text of the ride apps listed in accessibility_config.xml and draws
 *  - a verdict bar over an opened request, and
 *  - a small colored label on every request card in a list.
 * It only reads. It never clicks, accepts, rejects or negotiates.
 */
class HesbaService : AccessibilityService() {
    private lateinit var wm: WindowManager
    private val h = Handler(Looper.getMainLooper())

    // verdict bar
    private var bar: LinearLayout? = null
    private var barLp: WindowManager.LayoutParams? = null
    private var barOn = false
    private var tvLabel: TextView? = null
    private var tvReason: TextView? = null
    private var cellVals = arrayOfNulls<TextView>(4)

    // list markers
    private var markers: MarkerView? = null
    private var markersOn = false

    private var lastEvent = 0L
    private var lastSeen = 0L
    private var lastDumpWrite = 0L
    private var lastAlertKey = ""
    private var lastAlertAt = 0L
    private var latestDump = ""

    private val hideLater = Runnable { hideAll() }
    private val autoStop = object : Runnable {
        override fun run() {
            val c = Cfg.load(this@HesbaService)
            val hours = c.d("ui.autoStopHours", 3.0)
            if (hours > 0 && c.b("readerOn", true) &&
                SystemClock.elapsedRealtime() - lastSeen > hours * 3_600_000
            ) {
                Cfg.setReader(this@HesbaService, false)
                hideAll()
            }
            h.postDelayed(this, 60_000)
        }
    }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        lastSeen = SystemClock.elapsedRealtime()
        h.postDelayed(autoStop, 60_000)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val now = SystemClock.uptimeMillis()
        if (now - lastEvent < 350) return
        lastEvent = now
        lastSeen = SystemClock.elapsedRealtime()

        val cfg = Cfg.load(this)
        if (!cfg.b("readerOn", true)) { hideAll(); return }

        val root = rootInActiveWindow ?: return
        val app = when (root.packageName?.toString()) {
            "sinet.startup.inDriver" -> "indrive"
            "com.ubercab.driver" -> "uber"
            "com.didiglobal.driver" -> "didi"
            else -> "other"
        }

        val cards = findCards(root)
        if (cards.isEmpty()) { hideAll(); return }

        val screenH = resources.displayMetrics.heightPixels
        val detail = cards.size == 1 && cards[0].second.height() > screenH * 0.35

        // keep the latest screen text so a "wrong?" tap can save it
        latestDump = cards.joinToString("\n=====\n") { it.first.joinToString("\n") }

        if (detail) {
            val ride = RideParser.parse(cards[0].first, true)
            if (ride == null) { hideAll(); return }
            val v = Calculator.evaluate(ride, cfg, app)
            hideMarkers()
            showBar(v, ride, cfg)
            if (v.state == State.GOOD) maybeAlert(ride, v, cfg)
        } else {
            val items = ArrayList<Marker>()
            for ((texts, rect) in cards) {
                val ride = RideParser.parse(texts, false) ?: continue
                val v = Calculator.evaluate(ride, cfg, app)
                val text = if (v.state == State.SKIP && v.reason.isNotEmpty()) v.reason else v.label
                items.add(Marker(rect, text, colorOf(v.state)))
            }
            if (items.isEmpty()) { hideAll(); return }
            hideBar()
            showMarkers(items, cfg)
        }
        h.removeCallbacks(hideLater)
        h.postDelayed(hideLater, 3000) // events keep coming while the ride app is in front
    }

    override fun onInterrupt() = hideAll()

    override fun onDestroy() {
        h.removeCallbacks(autoStop)
        hideAll()
        super.onDestroy()
    }

    /* ---------------- reading ---------------- */

    private fun textOf(n: AccessibilityNodeInfo): String? =
        (n.text ?: n.contentDescription)?.toString()?.takeIf { it.isNotBlank() }

    private fun subtree(n: AccessibilityNodeInfo, out: MutableList<String>, depth: Int = 0) {
        if (depth > 30) return
        textOf(n)?.let { out.add(it) }
        for (i in 0 until n.childCount) n.getChild(i)?.let { subtree(it, out, depth + 1) }
    }

    private fun priceNodes(n: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, depth: Int = 0) {
        if (depth > 30) return
        val t = textOf(n)
        if (t != null && RideParser.hasPrice(t)) out.add(n)
        for (i in 0 until n.childCount) n.getChild(i)?.let { priceNodes(it, out, depth + 1) }
    }

    /** One entry per request: its texts and its on-screen rectangle. */
    private fun findCards(root: AccessibilityNodeInfo): List<Pair<List<String>, Rect>> {
        val prices = ArrayList<AccessibilityNodeInfo>()
        priceNodes(root, prices)
        val res = ArrayList<Pair<List<String>, Rect>>()
        val seen = HashSet<String>()
        for (p in prices) {
            var cur = p
            var best: AccessibilityNodeInfo? = null
            for (i in 0 until 10) {
                val par = cur.parent ?: break
                val t = ArrayList<String>()
                subtree(par, t)
                if (t.count { RideParser.hasPrice(it) } > 1) break
                best = par
                cur = par
            }
            val card = best ?: p
            val texts = ArrayList<String>()
            subtree(card, texts)
            val r = Rect()
            card.getBoundsInScreen(r)
            if (texts.any { RideParser.hasDistance(it) } && seen.add("${r.left},${r.top},${r.right},${r.bottom}")) {
                res.add(texts to r)
            }
        }
        return res
    }

    /* ---------------- drawing ---------------- */

    private fun dp(x: Int) = (x * resources.displayMetrics.density).roundToInt()

    private fun colorOf(s: State) = when (s) {
        State.GOOD -> Color.parseColor("#1F9D63")
        State.THINK -> Color.parseColor("#C98A0B")
        State.SKIP -> Color.parseColor("#C8453B")
        State.OPEN -> Color.parseColor("#2E8B6E")
        State.WAIT -> Color.parseColor("#6B7787")
    }

    private fun ensureBar() {
        if (bar != null) return
        val prefs = getSharedPreferences("hesba", MODE_PRIVATE)
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val label = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val reason = TextView(this).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 12f; setPadding(dp(8), 0, dp(8), 0) }
        tvLabel = label
        tvReason = reason
        val wrong = TextView(this).apply {
            text = "غلط؟"; setTextColor(Color.WHITE); textSize = 12f
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(10).toFloat() }
            setOnClickListener { saveReport() }
        }
        head.addView(label)
        head.addView(reason, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(wrong)
        b.addView(head)

        val captions = arrayOf("عارض", "الإجمالي", "أقل سعر", "الطريق")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        for (i in 0 until 4) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(8), dp(4), dp(8), dp(4))
                background = GradientDrawable().apply { setColor(0x26FFFFFF); cornerRadius = dp(8).toFloat() }
            }
            val v = TextView(this).apply {
                setTextColor(Color.WHITE); textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER
            }
            val c = TextView(this).apply { text = captions[i]; setTextColor(0xB3FFFFFF.toInt()); textSize = 10f; gravity = Gravity.CENTER }
            cell.addView(v); cell.addView(c)
            cellVals[i] = v
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = dp(6)
            row.addView(cell, lp)
        }
        b.addView(row)

        val p = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("bx", (resources.displayMetrics.widthPixels * 0.04f).toInt())
            y = prefs.getInt("by", dp(90))
        }
        barLp = p

        b.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                val lp = barLp ?: return false
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt()
                        wm.updateViewLayout(v, lp)
                    }
                    MotionEvent.ACTION_UP -> if (abs(e.rawX - sx) > 8 || abs(e.rawY - sy) > 8) {
                        prefs.edit().putInt("bx", lp.x).putInt("by", lp.y).apply()
                    }
                }
                return true
            }
        })
        bar = b
    }

    private fun showBar(v: Verdict, r: Ride, cfg: Cfg) {
        ensureBar()
        val alpha = (cfg.d("ui.opacity", 100.0).coerceIn(30.0, 100.0) / 100.0 * 255).roundToInt()
        bar?.background = GradientDrawable().apply {
            setColor(Color.argb(alpha, Color.red(colorOf(v.state)), Color.green(colorOf(v.state)), Color.blue(colorOf(v.state))))
            cornerRadius = dp(14).toFloat()
        }
        tvLabel?.text = v.label
        tvReason?.text = v.reason
        cellVals[0]?.text = "${r.fare.roundToInt()} ج"
        cellVals[1]?.text = "${"%.1f".format(v.total)} كم"
        cellVals[2]?.text = if (v.minOffer > 0) "${v.minOffer.roundToInt()} ج" else "—"
        cellVals[3]?.text = v.road
        if (!barOn) { bar?.let { wm.addView(it, barLp) }; barOn = true }
    }

    private fun showMarkers(items: List<Marker>, cfg: Cfg) {
        if (markers == null) markers = MarkerView(this)
        markers?.scale = when (cfg.s("ui.marker", "normal")) { "small" -> 0.8f; "large" -> 1.25f; else -> 1f }
        markers?.items = items
        if (!markersOn) {
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            markers?.let { wm.addView(it, p) }
            markersOn = true
        }
    }

    private fun hideBar() {
        if (barOn) { try { bar?.let { wm.removeView(it) } } catch (_: Exception) {}; barOn = false }
    }

    private fun hideMarkers() {
        if (markersOn) { try { markers?.let { wm.removeView(it) } } catch (_: Exception) {}; markersOn = false }
    }

    private fun hideAll() {
        h.removeCallbacks(hideLater)
        hideBar(); hideMarkers()
    }

    /* ---------------- alerts and reports ---------------- */

    private fun maybeAlert(r: Ride, v: Verdict, cfg: Cfg) {
        val key = "${r.fare}|${r.pickupKm}|${r.tripKm}"
        val now = SystemClock.elapsedRealtime()
        if (key == lastAlertKey && now - lastAlertAt < 15_000) return
        lastAlertKey = key
        lastAlertAt = now
        Alerts.fire(
            this, cfg,
            "طلب مناسب، ${r.fare.roundToInt()} جنيه، الاستلام ${"%.1f".format(r.pickupKm)} كيلو"
        )
    }

    private fun saveReport() {
        val p = getSharedPreferences("hesba", MODE_PRIVATE)
        val old = p.getString("reports", "") ?: ""
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
        val merged = ("$old\n##### $stamp\n$latestDump").takeLast(40_000)
        p.edit().putString("reports", merged).putInt("reportsN", p.getInt("reportsN", 0) + 1).apply()
        Toast.makeText(this, "اتسجل البلاغ على جهازك", Toast.LENGTH_SHORT).show()
    }
}
