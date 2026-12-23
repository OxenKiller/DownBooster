// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

/** Shows [content] as it looks at full size, only smaller. It is a picture: nothing in it reacts to touch. */
@SuppressLint("ViewConstructor") // Made in code only.
class Miniature(context: Context, private val content: View, private val largest: Float, private val fullWidth: Boolean) : ViewGroup(context) {
    /** Smaller than asked for where there is less room. */
    var scale = largest
        private set

    init {
        addView(content)
        content.pivotX = 0f
        content.pivotY = 0f
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        isSaveFromParentEnabled = false // It shares its ids with the real page.
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val room = resources.displayMetrics.widthPixels
        content.measure(
            MeasureSpec.makeMeasureSpec(room, if (fullWidth) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val limit = if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) room else MeasureSpec.getSize(widthSpec)
        scale = minOf(largest, limit.toFloat() / content.measuredWidth.coerceAtLeast(1))
        content.scaleX = scale
        content.scaleY = scale
        setMeasuredDimension((content.measuredWidth * scale).toInt(), (content.measuredHeight * scale).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) =
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)

    override fun onInterceptTouchEvent(event: MotionEvent) = true
}
