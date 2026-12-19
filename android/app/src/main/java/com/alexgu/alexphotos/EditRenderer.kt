package com.alexgu.alexphotos

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns an [EditState] into actual pictures: a small one for the screen and the full-size one that is saved. */
object EditRenderer {
    private const val JPEG_QUALITY = 92
    const val SAVE_FOLDER = "Pictures/Alex Photos"

    /** Where each point of the opened picture ends up once it has been rotated and flipped as the state says. */
    fun orientationMatrix(state: EditState): Matrix {
        val matrix = Matrix()
        var width = state.sourceWidth.toFloat()
        var height = state.sourceHeight.toFloat()
        for (step in state.orientation) {
            when (step) {
                OrientationStep.ROTATE_CLOCKWISE -> {
                    matrix.postRotate(90f)
                    matrix.postTranslate(height, 0f)
                    val previousWidth = width
                    width = height
                    height = previousWidth
                }
                OrientationStep.FLIP_HORIZONTALLY -> {
                    matrix.postScale(-1f, 1f)
                    matrix.postTranslate(width, 0f)
                }
            }
        }
        return matrix
    }

    /** The picture rotated and flipped (not cropped, no colour changes), shrunk so its longer side is at most [maxSide]. */
    fun orientedPreview(source: Bitmap, state: EditState, maxSide: Int): Bitmap {
        val scale = min(1f, maxSide.toFloat() / max(state.orientedWidth, state.orientedHeight))
        val matrix = orientationMatrix(state)
        matrix.postScale(scale, scale)
        val result = Bitmap.createBitmap(
            (state.orientedWidth * scale).roundToInt().coerceAtLeast(1),
            (state.orientedHeight * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        Canvas(result).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return result
    }

    /** The full-size picture the edit describes: rotated, colour-adjusted, drawn on, then cropped. */
    fun renderFinal(source: Bitmap, state: EditState): Bitmap {
        val result = Bitmap.createBitmap(state.outputWidth, state.outputHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val width = state.orientedWidth.toFloat()
        val height = state.orientedHeight.toFloat()
        canvas.translate(-state.crop.left * width, -state.crop.top * height)

        val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val recipe = ColorMath.forEdit(state.adjustments, state.filter)
        if (!recipe.contentEquals(ColorMath.IDENTITY)) picturePaint.colorFilter = ColorMatrixColorFilter(ColorMatrix(recipe))
        canvas.drawBitmap(source, orientationMatrix(state), picturePaint)

        for (stroke in state.strokes) drawStroke(canvas, stroke, width, height)
        for (item in state.texts) drawText(canvas, item, width, height)
        return result
    }

    private fun drawStroke(canvas: Canvas, stroke: Stroke, width: Float, height: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.argb.toInt()
            strokeWidth = stroke.widthFraction * min(width, height)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        val points = stroke.points
        if (points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(points[0].x * width, points[0].y * height, paint.strokeWidth / 2f, paint)
            return
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) path.moveTo(point.x * width, point.y * height) else path.lineTo(point.x * width, point.y * height)
        }
        canvas.drawPath(path, paint)
    }

    private fun drawText(canvas: Canvas, item: TextItem, width: Float, height: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = item.argb.toInt()
            textSize = item.sizeFraction * height
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val baseline = item.center.y * height - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(item.text, item.center.x * width, baseline, paint)
    }

    /**
     * Writes when the picture was taken into the file, as a camera does. Android only keeps a "date taken" that it
     * finds inside the file, so without this the copy would be dated when it was saved instead of next to the original.
     * If it cannot be written the copy is still saved, just with the later date.
     */
    private fun writeCaptureDate(resolver: ContentResolver, uri: Uri, takenAtMillis: Long) {
        try {
            resolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                val exif = ExifInterface(descriptor.fileDescriptor)
                val taken = Date(takenAtMillis)
                val text = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(taken)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
                exif.setAttribute(ExifInterface.TAG_DATETIME, text)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, SimpleDateFormat("XXX", Locale.US).format(taken))
                exif.saveAttributes()
            }
        } catch (_: IOException) {
            // Keep the saved picture; only its position among the others is affected.
        }
    }

    /**
     * Saves the picture as a new JPEG in the phone's gallery and returns where it is. It gets the original's
     * "date taken" so it sits next to the original in the library.
     */
    fun saveToGallery(resolver: ContentResolver, picture: Bitmap, displayName: String, takenAtMillis: Long): Uri {
        val details = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, SAVE_FOLDER)
            put(MediaStore.Images.Media.DATE_TAKEN, takenAtMillis)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details)
            ?: throw IOException("Could not create the new picture.")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                if (!picture.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) throw IOException("Could not save the picture.")
            } ?: throw IOException("Could not open the new picture for writing.")
            writeCaptureDate(resolver, uri, takenAtMillis)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (error: IOException) {
            resolver.delete(uri, null, null)
            throw error
        }
        return uri
    }
}
