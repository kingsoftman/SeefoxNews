package com.hongtian.seefox

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

/**
 * 支持双指缩放 / 双击放大 的图片控件。
 * 关键点：基矩阵按图片原始宽高比做 fitCenter 适配（不裁切、不拉伸），
 * 缩放与拖动都在基矩阵之上叠加，避免横图被当成竖屏全屏铺满。
 */
class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    private val baseMatrix = Matrix()
    private val drawMatrix = Matrix()

    private var baseScale = 1f
    private var scale = 1f
    private var translateX = 0f
    private var translateY = 0f

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val newScale = (scale * detector.scaleFactor).coerceIn(1f, 5f)
            scale = newScale
            if (scale <= 1.01f) {
                scale = 1f
                translateX = 0f
                translateY = 0f
            }
            clampTranslate()
            applyMatrix()
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1f) {
                scale = 1f
                translateX = 0f
                translateY = 0f
            } else {
                scale = 2f
                val cx = width / 2f
                val cy = height / 2f
                translateX = (cx - e.x) * scale
                translateY = (cy - e.y) * scale
            }
            clampTranslate()
            applyMatrix()
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (scale > 1f) {
                translateX -= distanceX
                translateY -= distanceY
                clampTranslate()
                applyMatrix()
            }
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        rebuildBase()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildBase()
    }

    /** 按 fitCenter 计算基矩阵：完整显示整张图，居中，不裁切 */
    private fun rebuildBase() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || width == 0 || height == 0) return

        baseScale = minOf(width / dw, height / dh)
        val dx = (width - dw * baseScale) / 2f
        val dy = (height - dh * baseScale) / 2f
        baseMatrix.setScale(baseScale, baseScale)
        baseMatrix.postTranslate(dx, dy)

        scale = 1f
        translateX = 0f
        translateY = 0f
        applyMatrix()
    }

    private fun clampTranslate() {
        val d = drawable ?: return
        val shownW = d.intrinsicWidth * baseScale * scale
        val shownH = d.intrinsicHeight * baseScale * scale
        val maxX = maxOf(0f, (shownW - width) / 2f)
        val maxY = maxOf(0f, (shownH - height) / 2f)
        translateX = translateX.coerceIn(-maxX, maxX)
        translateY = translateY.coerceIn(-maxY, maxY)
    }

    private fun applyMatrix() {
        drawMatrix.set(baseMatrix)
        drawMatrix.postScale(scale, scale, width / 2f, height / 2f)
        drawMatrix.postTranslate(translateX, translateY)
        imageMatrix = drawMatrix
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }
}
