package pub.tushflix.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import pub.tushflix.R

private const val PLATE_CORNER_DP = 16f
private const val FINDER_CORNER_MODULES = 2f
private const val FINDER_CENTER_CORNER_MODULES = 1f

/** Height of the brand mark in pad sides: its diagonal then stays inside the round pad. */
private const val MARK_HEIGHT = 0.78f

/**
 * The branded QR of [text] (spec 12 P3) on a cream plate of [side] pixels, whole pixels per module;
 * null when one pixel per module does not fit.
 */
internal fun qrBitmap(context: Context, text: String, side: Int): Bitmap? {
    val qr = qrGeometry(text)
    val scale = side / (qr.size + 2 * QR_QUIET_ZONE_MODULES)
    if (scale < 1) return null
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun color(id: Int) {
        paint.color = ContextCompat.getColor(context, id)
    }
    color(R.color.tushflix_brand_cream)
    val corner = PLATE_CORNER_DP * context.resources.displayMetrics.density
    canvas.drawRoundRect(RectF(0f, 0f, side.toFloat(), side.toFloat()), corner, corner, paint)

    val origin = (side - qr.size * scale) / 2
    canvas.translate(origin.toFloat(), origin.toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    // From here one unit is one module.
    color(R.color.tushflix_accent)
    for (y in 0 until qr.size) {
        for (x in 0 until qr.size) {
            if (qr.isDot(x, y)) canvas.drawCircle(x + 0.5f, y + 0.5f, QR_DOT_DIAMETER / 2, paint)
        }
    }
    qr.finders.forEach { finder ->
        val left = finder.left.toFloat()
        val top = finder.top.toFloat()
        // The frame is one module wide: its stroke runs through the middle of the outer modules.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        color(R.color.tushflix_accent_pressed)
        val frame = RectF(left + 0.5f, top + 0.5f, left + finder.side - 0.5f, top + finder.side - 0.5f)
        canvas.drawRoundRect(frame, FINDER_CORNER_MODULES, FINDER_CORNER_MODULES, paint)
        paint.style = Paint.Style.FILL
        color(R.color.tushflix_accent)
        val center = RectF(left + 2, top + 2, left + finder.side - 2, top + finder.side - 2)
        canvas.drawRoundRect(center, FINDER_CENTER_CORNER_MODULES, FINDER_CENTER_CORNER_MODULES, paint)
    }
    val middle = qr.size / 2f
    // Dark pad with a cream rim: the steam and the lid of the mark are cream.
    color(R.color.tushflix_background)
    canvas.drawCircle(middle, middle, qr.pad.side / 2f - 0.5f, paint)

    // The mark is drawn in pixels: a vector drawable takes integer bounds.
    canvas.setMatrix(null)
    ContextCompat.getDrawable(context, R.drawable.brand_mark)?.let { mark ->
        val height = (qr.pad.side * scale * MARK_HEIGHT).toInt()
        val width = height * mark.intrinsicWidth / mark.intrinsicHeight
        val center = origin + qr.size * scale / 2
        mark.setBounds(center - width / 2, center - height / 2, center + width / 2, center + height / 2)
        mark.draw(canvas)
    }
    return bitmap
}
