package dev.cyrinux.ha360.gl

import android.annotation.SuppressLint
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.ScaleGestureDetector

/** Drag to look around, pinch to zoom; double tap resets the view. */
class PanoTouch(private val view: GLSurfaceView, private val renderer: PanoRenderer) {

    private var lastX = 0f
    private var lastY = 0f
    private var lastTap = 0L

    private val scale = ScaleGestureDetector(view.context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            update(renderer.state.zoomed(d.scaleFactor))
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    fun attach() {
        view.setOnTouchListener { _, e -> onTouch(e) }
    }

    private fun onTouch(e: MotionEvent): Boolean {
        scale.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                lastY = e.y
                if (e.eventTime - lastTap < DOUBLE_TAP_MS) update(renderer.state.reset())
                lastTap = e.eventTime
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_POINTER_DOWN -> {
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && !scale.isInProgress) {
                update(renderer.state.dragged(e.x - lastX, e.y - lastY, view.height))
                lastX = e.x
                lastY = e.y
            }
        }
        return true
    }

    private fun update(s: ViewState) {
        renderer.state = s
        view.requestRender()
    }

    private companion object {
        const val DOUBLE_TAP_MS = 300L
    }
}
