package dev.ehssan.classiccamera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Printed-on details: orange date stamp, camcorder display. Rebuilt only when its text changes. */
object Overlay {

    fun key(look: Look, rec: Boolean, sec: Long): String = when (look.overlay) {
        1 -> look.id + SimpleDateFormat("yyMMddHHmm", Locale.US).format(Date())
        2 -> look.id + rec + sec + (System.currentTimeMillis() / 1000 % 2 == 0L && rec) + SimpleDateFormat("HHmm", Locale.US).format(Date())
        else -> look.id
    }

    fun make(look: Look, rec: Boolean, sec: Long): Bitmap {
        val w = 720
        val h = (w / look.aspect).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val now = Date()
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        when (look.overlay) {
            1 -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.typeface = mono
                p.textSize = w * 0.055f
                p.color = Color.rgb(255, 128, 20)
                p.setShadowLayer(w * 0.012f, 0f, 0f, Color.argb(200, 255, 90, 0))
                val t = "'" + SimpleDateFormat("yy MM dd", Locale.US).format(now)
                c.drawText(t, w - p.measureText(t) - w * 0.06f, h - h * 0.045f, p)
            }

            2 -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.typeface = mono
                p.textSize = w * 0.048f
                p.color = Color.WHITE
                p.setShadowLayer(w * 0.006f, w * 0.003f, w * 0.003f, Color.BLACK)
                val m = w * 0.06f
                val blink = System.currentTimeMillis() / 1000 % 2 == 0L
                if (rec) {
                    if (blink) {
                        val r = Paint(Paint.ANTI_ALIAS_FLAG)
                        r.color = Color.rgb(230, 30, 30)
                        c.drawCircle(m + w * 0.016f, m + w * 0.02f, w * 0.016f, r)
                    }
                    c.drawText("REC", m + w * 0.05f, m + w * 0.04f, p)
                    val tc = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                    c.drawText(tc, m, m + w * 0.1f, p)
                } else {
                    c.drawText("▶ PLAY", m, m + w * 0.04f, p)
                }
                // battery
                val b = Paint(Paint.ANTI_ALIAS_FLAG)
                b.color = Color.WHITE
                b.style = Paint.Style.STROKE
                b.strokeWidth = w * 0.006f
                c.drawRect(w - m - w * 0.1f, m, w - m, m + w * 0.045f, b)
                b.style = Paint.Style.FILL
                c.drawRect(w - m - w * 0.09f, m + w * 0.01f, w - m - w * 0.03f, m + w * 0.035f, b)
                c.drawText(SimpleDateFormat("MMM. dd yyyy", Locale.US).format(now).uppercase(Locale.US), m, h - m - w * 0.06f, p)
                c.drawText(SimpleDateFormat("hh:mm a", Locale.US).format(now), m, h - m, p)
            }
        }
        return bmp
    }
}
