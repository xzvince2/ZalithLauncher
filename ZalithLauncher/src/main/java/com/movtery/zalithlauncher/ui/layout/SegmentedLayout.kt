package com.movtery.zalithlauncher.ui.layout

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.LinearLayoutCompat
import com.movtery.zalithlauncher.R

/**
 * A grouped list: every row is its own card, with large corners at the two ends of the group.
 * A TextView child is the group's heading and stays bare. Rows that are hidden are skipped.
 */
class SegmentedLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayoutCompat(context, attrs, defStyleAttr) {
    private val gap = resources.getDimensionPixelSize(R.dimen._2sdp)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val rows = (0 until childCount).map { getChildAt(it) }
            .filter { it !is TextView && it.visibility != View.GONE }
        rows.forEachIndexed { index, row ->
            val background = when {
                rows.size == 1 -> R.drawable.background_card
                index == 0 -> R.drawable.background_segment_top
                index == rows.lastIndex -> R.drawable.background_segment_bottom
                else -> R.drawable.background_segment_middle
            }
            if (row.getTag(R.id.segment_background) != background) {
                row.setTag(R.id.segment_background, background)
                row.setBackgroundResource(background)
                (row.layoutParams as MarginLayoutParams).topMargin = if (index == 0) gap * 4 else gap
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
