package com.hiotechnologies.plugins.facedetection

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.min

/** Darkens everything except an oval, and draws the capture progress around it. */
internal class FaceOverlayView(context: Context) : View(context) {

    /** What the camera thread needs to know about the layout. */
    class Geometry(val width: Float, val height: Float, val oval: FaceGuide.Oval)

    @Volatile
    var geometry: Geometry? = null
        private set

    var onOvalChanged: ((RectF) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val oval = RectF()
    private val scrimPath = Path()
    private var progress = 0f

    private val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(178, 15, 23, 42) }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        color = Color.WHITE
    }
    private val progressPaint = Paint(outline).apply {
        strokeWidth = 7 * density
        strokeCap = Paint.Cap.ROUND
        color = Color.rgb(16, 185, 129)
    }

    fun setProgress(value: Float) {
        if (value != progress) {
            progress = value
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return

        val ovalWidth = min(w * 0.74f, h * 0.42f)
        val ovalHeight = ovalWidth * 1.35f
        val centerX = w / 2f
        val centerY = h * 0.43f

        oval.set(
            centerX - ovalWidth / 2, centerY - ovalHeight / 2,
            centerX + ovalWidth / 2, centerY + ovalHeight / 2
        )
        scrimPath.apply {
            reset()
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
            addOval(oval, Path.Direction.CW)
        }
        geometry = Geometry(
            w.toFloat(), h.toFloat(),
            FaceGuide.Oval(centerX, centerY, ovalWidth, ovalHeight)
        )
        onOvalChanged?.invoke(oval)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(scrimPath, scrim)
        canvas.drawOval(oval, outline)
        if (progress > 0f) {
            canvas.drawArc(oval, -90f, 360f * progress, false, progressPaint)
        }
    }
}
