package com.lostnfound.api.photo

import com.lostnfound.api.error.ApiException
import com.lostnfound.api.error.BadRequestException
import org.springframework.stereotype.Component
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/** The two JPEGs stored for each upload. */
class ProcessedPhoto(val large: ByteArray, val thumb: ByteArray, val width: Int, val height: Int)

/**
 * Turns an uploaded file into clean JPEGs (decision 0012). Only the pixels survive: the output
 * is written from scratch, so EXIF, GPS and every other kind of metadata are left behind.
 */
@Component
class PhotoProcessor {

    init {
        // Work in memory instead of writing temporary files to disk
        ImageIO.setUseCache(false)
    }

    fun process(upload: ByteArray): ProcessedPhoto {
        val image = decode(upload)
        val large = scaleToFit(image, LARGE_MAX_SIDE)
        val thumb = scaleToFit(large, THUMB_MAX_SIDE)
        return ProcessedPhoto(encodeJpeg(large), encodeJpeg(thumb), large.width, large.height)
    }

    private fun decode(bytes: ByteArray): BufferedImage {
        val stream = ImageIO.createImageInputStream(ByteArrayInputStream(bytes))
            ?: throw BadRequestException(NOT_AN_IMAGE)
        stream.use {
            // The file type comes from the file's own first bytes, not its name or claimed type
            val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull()
                ?: throw BadRequestException(NOT_AN_IMAGE)
            try {
                if (reader.formatName.lowercase() !in ALLOWED_FORMATS) throw BadRequestException(NOT_AN_IMAGE)
                reader.setInput(stream, true, true) // ignore metadata while reading
                // The size is in the file header. Check it before decoding, so a small file
                // claiming to be enormous can't make us allocate gigabytes (a "decompression bomb").
                val pixels = reader.getWidth(0).toLong() * reader.getHeight(0)
                if (pixels > MAX_PIXELS) {
                    throw BadRequestException("Image is too large: at most ${MAX_PIXELS / 1_000_000} megapixels.")
                }
                return reader.read(0)
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                // Corrupt or hostile files make decoders throw all sorts of exceptions
                throw BadRequestException("Couldn't read the image. Send a JPEG or PNG photo.")
            } finally {
                reader.dispose()
            }
        }
    }

    /** Shrinks to fit within maxSide (never enlarges) and always returns a plain RGB image. */
    private fun scaleToFit(src: BufferedImage, maxSide: Int): BufferedImage {
        val scale = minOf(1.0, maxSide.toDouble() / max(src.width, src.height))
        val targetW = max(1, (src.width * scale).roundToInt())
        val targetH = max(1, (src.height * scale).roundToInt())
        // Halve in steps while far above the target: one big jump skips pixels and looks jagged.
        var current = src
        while (current.width / 2 >= targetW && current.height / 2 >= targetH) {
            current = draw(current, current.width / 2, current.height / 2)
        }
        return draw(current, targetW, targetH)
    }

    private fun draw(src: BufferedImage, w: Int, h: Int): BufferedImage {
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            // JPEG has no transparency; see-through PNG areas become white, not black
            g.color = Color.WHITE
            g.fillRect(0, 0, w, h)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(src, 0, 0, w, h, null)
        } finally {
            g.dispose()
        }
        return out
    }

    private fun encodeJpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream()
        try {
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                val params = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = JPEG_QUALITY
                }
                // null metadata: the writer adds only the basic JFIF header
                writer.write(null, IIOImage(image, null, null), params)
            }
        } finally {
            writer.dispose()
        }
        return out.toByteArray()
    }

    companion object {
        const val LARGE_MAX_SIDE = 1600
        const val THUMB_MAX_SIDE = 320
        const val MAX_PIXELS = 24_000_000L
        private const val JPEG_QUALITY = 0.85f
        private val ALLOWED_FORMATS = setOf("jpeg", "jpg", "png")
        private const val NOT_AN_IMAGE = "Not a JPEG or PNG image."
    }
}
