package ir.daftarhesab.man

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

class DonutView(context: Context, private val values: List<Long>, private val colors: List<Int>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun onDraw(canvas: Canvas) {
        val total = values.sum().toFloat()
        if (total <= 0f) return
        val size = minOf(width, height).toFloat()
        paint.strokeWidth = size * 0.18f
        val inset = paint.strokeWidth / 2
        val left = (width - size) / 2
        val box = RectF(left + inset, inset, left + size - inset, size - inset)
        var start = -90f
        values.forEachIndexed { i, value ->
            val sweep = value / total * 360f
            paint.color = colors[i % colors.size]
            canvas.drawArc(box, start, sweep, false, paint)
            start += sweep
        }
    }
}
