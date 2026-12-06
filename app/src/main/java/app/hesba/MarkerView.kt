package app.hesba

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

class Marker(val card: Rect, val text: String, val color: Int)

/** Full-screen, touch-through layer that draws a small colored pill on each request card. */
class MarkerView(ctx: Context) : View(ctx) {
    var items: List<Marker> = emptyList()
        set(v) { field = v; invalidate() }
    var scale = 1f

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); typeface = Typeface.DEFAULT_BOLD
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        fg.textSize = 13f * d * scale
        val padX = 10f * d * scale
        val padY = 5f * d * scale
        for (m in items) {
            val w = fg.measureText(m.text) + padX * 2
            val h = fg.textSize + padY * 2
            val right = m.card.right - 8f * d - loc[0]
            val top = m.card.top + 8f * d - loc[1]
            bg.color = m.color
            val r = RectF(right - w, top, right, top + h)
            canvas.drawRoundRect(r, h / 2, h / 2, bg)
            canvas.drawText(m.text, r.left + padX, r.bottom - padY - fg.descent(), fg)
        }
    }
}
