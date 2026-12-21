package pub.tushflix.ui.components

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import pub.tushflix.R

/**
 * FrameLayout whose height follows its width by `app:ratio="W:H"` (for example "2:3" or "16:9").
 * Its children are clipped to the outline of the background, so the corners of the background are the corners of the tile.
 */
class RatioFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val heightPerWidth: Float

    init {
        val array = context.obtainStyledAttributes(attrs, R.styleable.RatioFrameLayout)
        heightPerWidth = parseHeightPerWidth(array.getString(R.styleable.RatioFrameLayout_ratio))
        array.recycle()
        // In code: the android:clipToOutline XML attribute is read only from API 31.
        clipToOutline = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec((width * heightPerWidth).toInt(), MeasureSpec.EXACTLY),
        )
    }

    internal companion object {
        /** Height divided by width for a "W:H" text; 1 for a missing or malformed text. */
        fun parseHeightPerWidth(text: String?): Float {
            val parts = text?.split(':') ?: return 1f
            val width = parts.getOrNull(0)?.trim()?.toFloatOrNull()
            val height = parts.getOrNull(1)?.trim()?.toFloatOrNull()
            return if (parts.size == 2 && width != null && height != null && width > 0f && height > 0f) height / width else 1f
        }
    }
}
