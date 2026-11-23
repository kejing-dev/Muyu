package io.embodit.muyufish.ui.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.embodit.muyufish.ui.theme.MuColors

/**
 * Run-time text bitmaps (design `assets`: floating text and the tag's carving, Canvas → texture; bianzhong BellArt
 * approach). Drawn the right way up: the quad's UVs put bitmap row 0 at the top (Billboard: v = 1 on top, row = 1 − v),
 * checked with the "F↑" test (debug `float test`). Warm white with a dark 2 px outline; big ones gold.
 */
internal object FloatArt {
    const val W = 512
    const val H = 160

    fun text(s: String, big: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 96f
        }
        // fit the width (long English presets) without clipping
        while (paint.measureText(s) > W - 40 && paint.textSize > 40f) paint.textSize -= 4f
        val y = H / 2f - (paint.descent() + paint.ascent()) / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 10f
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = MuColors.FloatOutline.toArgb()
        c.drawText(s, W / 2f, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = (if (big) MuColors.Gold else MuColors.FloatInk).toArgb()
        c.drawText(s, W / 2f, y, paint)
        return bmp
    }

    /** The tag's carving (256 × 128): light text on the dark wood face. [lit] = the window is closed, tap me. */
    fun tag(s: String, lit: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(256, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor((if (lit) MuColors.Gold else MuColors.LampBase).toArgb())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 64f
            color = (if (lit) MuColors.OnFill else MuColors.LampPaper).toArgb()
        }
        while (paint.measureText(s) > 230 && paint.textSize > 28f) paint.textSize -= 4f
        c.drawText(s, 128f, 64f - (paint.descent() + paint.ascent()) / 2f, paint)
        return bmp
    }

    @Suppress("unused")
    private val keep = Color.White
}
