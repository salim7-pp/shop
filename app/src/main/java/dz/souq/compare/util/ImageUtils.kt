package dz.souq.compare.util

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max

object ImageUtils {
    /** يقرأ صورة ويصغّرها إلى أقصى ضلع maxSide ويضغطها JPEG لإرسالها بسرعة. */
    fun toJpeg(resolver: ContentResolver, uri: Uri, maxSide: Int = 1280): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val first = resolver.openInputStream(uri) ?: throw IOException("cannot open image")
        first.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("invalid image")

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2

        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val second = resolver.openInputStream(uri) ?: throw IOException("cannot open image")
        val bitmap = second.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("cannot decode image")

        val scale = maxSide.toFloat() / max(bitmap.width, bitmap.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else bitmap

        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    }
}
