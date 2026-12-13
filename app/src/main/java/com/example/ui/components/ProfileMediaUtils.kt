package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Extracts a Firebase email verification / OOB action code from either a full pasted email link
 * (e.g., https://.../__/auth/action?mode=verifyEmail&oobCode=XYZ...) or a plain code string.
 */
fun extractEmailOobCode(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val queryIdx = trimmed.indexOf("oobCode=")
    if (queryIdx >= 0) {
        val after = trimmed.substring(queryIdx + "oobCode=".length)
        val endIdx = after.indexOf('&')
        val candidate = if (endIdx >= 0) after.substring(0, endIdx) else after
        return Uri.decode(candidate.trim())
    }
    return trimmed
}

/**
 * Decodes and center-crops a user-selected photo URI (zero-permission Photo Picker) into a
 * compact 160x160 JPEG Base64 string (<= 25 KB) safe for Firestore wallets and RT/Presence relays.
 */
fun encodeProfilePhotoUriToBase64(context: Context, uri: Uri): String? {
    return runCatching {
        val decoded: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val minSide = min(info.size.width, info.size.height)
                if (minSide > 480) {
                    val sample = (minSide / 240).coerceAtLeast(1)
                    decoder.setTargetSampleSize(sample)
                }
            }
        } else {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val minSide = min(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
            val sampleSize = (minSide / 240).coerceAtLeast(1)
            val loadOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, loadOpts)
            } ?: return@runCatching null
        }

        val squareSide = min(decoded.width, decoded.height).coerceAtLeast(1)
        val xOffset = ((decoded.width - squareSide) / 2).coerceAtLeast(0)
        val yOffset = ((decoded.height - squareSide) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(decoded, xOffset, yOffset, squareSide, squareSide)
        val scaled = if (squareSide != 160) {
            Bitmap.createScaledBitmap(cropped, 160, 160, true)
        } else {
            cropped
        }

        var quality = 82
        var bytes: ByteArray
        do {
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            bytes = baos.toByteArray()
            quality -= 10
        } while (bytes.size > 24_500 && quality >= 32)

        if (scaled !== cropped) scaled.recycle()
        if (cropped !== decoded) cropped.recycle()
        decoded.recycle()

        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrNull()
}

fun decodeAvatarImageBitmap(base64: String): ImageBitmap? {
    val clean = base64.trim()
    if (clean.isEmpty()) return null
    return runCatching {
        val bytes = Base64.decode(clean, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}
