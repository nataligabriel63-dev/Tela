package com.example.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View

class DrawingOverlayView(context: Context) : View(context) {

    private data class Stroke(
        val path: Path,
        val color: Int,
        val widthPx: Float,
    )

    private val strokes = mutableListOf<Stroke>()
    private var activePath: Path? = null
    private var lastX = 0f
    private var lastY = 0f

    var brushColor: Int = Color.parseColor("#FF3B4E")
    var brushWidthDp: Float = 5f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        setBackgroundColor(Color.TRANSPARENT)
    }

    fun undo() {
        if (strokes.isNotEmpty()) {
            strokes.removeAt(strokes.lastIndex)
            invalidate()
        }
    }

    fun clearAll() {
        strokes.clear()
        activePath = null
        invalidate()
    }

    fun hasStrokes(): Boolean = strokes.isNotEmpty()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (stroke in strokes) {
            paint.color = stroke.color
            paint.strokeWidth = stroke.widthPx
            canvas.drawPath(stroke.path, paint)
        }
        activePath?.let { path ->
            paint.color = brushColor
            paint.strokeWidth = brushWidthDp * resources.displayMetrics.density
            canvas.drawPath(path, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val path = Path().apply { moveTo(x, y) }
                activePath = path
                lastX = x
                lastY = y
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                activePath?.let { path ->
                    val midX = (x + lastX) / 2f
                    val midY = (y + lastY) / 2f
                    path.quadTo(lastX, lastY, midX, midY)
                    lastX = x
                    lastY = y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePath?.let { path ->
                    path.lineTo(x, y)
                    strokes.add(
                        Stroke(
                            path = path,
                            color = brushColor,
                            widthPx = brushWidthDp * resources.displayMetrics.density,
                        ),
                    )
                }
                activePath = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
