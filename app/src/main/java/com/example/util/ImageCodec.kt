package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * High-clarity image codec for Payment Screenshots and Admin Payment QR codes.
 * Keeps images crystal-sharp (up to 1600px longest side, high-quality JPEG)
 * while staying comfortably inside Firestore's 1 MiB document size ceiling.
 */
object ImageCodec {
    private const val TAG = "ImageCodec"
    private const val MAX_SCREENSHOT_BASE64_CHARS = 680_000 // ~510 KB binary JPEG
    private const val MAX_QR_BASE64_CHARS = 520_000         // ~390 KB binary JPEG

    suspend fun encodeScreenshotUriToBase64(context: Context, uri: Uri): Result<String> =
        encodeUriToBase64(
            context = context,
            uri = uri,
            preferredMaxDim = 1600,
            maxBase64Chars = MAX_SCREENSHOT_BASE64_CHARS
        )

    suspend fun encodeQrUriToBase64(context: Context, uri: Uri): Result<String> =
        encodeUriToBase64(
            context = context,
            uri = uri,
            preferredMaxDim = 1080,
            maxBase64Chars = MAX_QR_BASE64_CHARS
        )

    private suspend fun encodeUriToBase64(
        context: Context,
        uri: Uri,
        preferredMaxDim: Int,
        maxBase64Chars: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val decoded = decodeBitmapFromUri(context, uri, preferredMaxDim)
                ?: return@withContext Result.failure(IllegalArgumentException("Unable to read selected image"))

            val dimCandidates = listOf(preferredMaxDim, 1280, 1024, 800)
                .filter { it <= preferredMaxDim }
                .distinct()
            val qualitySteps = listOf(92, 86, 80, 72, 64)

            var bestBytes: ByteArray? = null
            var workingBitmap = decoded

            for (dim in dimCandidates) {
                val scaled = scaleDownIfNeeded(workingBitmap, dim)
                if (scaled !== workingBitmap && workingBitmap !== decoded) {
                    workingBitmap.recycle()
                }
                workingBitmap = scaled

                for (q in qualitySteps) {
                    val out = ByteArrayOutputStream()
                    workingBitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
                    val bytes = out.toByteArray()
                    // Base64 size is ceil(bytes.size / 3) * 4
                    val estimatedB64Len = ((bytes.size + 2) / 3) * 4
                    if (estimatedB64Len <= maxBase64Chars) {
                        bestBytes = bytes
                        break
                    }
                    bestBytes = bytes
                }

                if (bestBytes != null && ((bestBytes.size + 2) / 3) * 4 <= maxBase64Chars) {
                    break
                }
            }

            if (workingBitmap !== decoded) {
                workingBitmap.recycle()
            }
            decoded.recycle()

            val finalBytes = bestBytes
                ?: return@withContext Result.failure(IllegalStateException("Failed to compress image"))
            val b64 = Base64.encodeToString(finalBytes, Base64.NO_WRAP)
            if (b64.length > maxBase64Chars + 40_000) {
                return@withContext Result.failure(IllegalArgumentException("Selected image is too large. Please crop or choose a smaller screenshot."))
            }
            Result.success(b64)
        } catch (e: Exception) {
            Log.e(TAG, "Image encoding failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    fun decodeBase64ToImageBitmap(base64: String): ImageBitmap? {
        if (base64.isBlank()) return null
        return try {
            val clean = base64.substringAfter("base64,", base64)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode base64 image: ${e.message}")
            null
        }
    }

    private fun decodeBitmapFromUri(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.isMutableRequired = false
                val w = info.size.width
                val h = info.size.height
                val longest = max(w, h)
                if (longest > maxDim && longest > 0) {
                    val scale = maxDim.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        }

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (max(origW / sampleSize, origH / sampleSize) > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        return scaleDownIfNeeded(raw, maxDim)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = max(w, h)
        if (longest <= maxDim || longest <= 0) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val targetW = (w * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
