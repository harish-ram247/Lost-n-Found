package com.lostnfound.api.photo

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO

/** Builds image files for tests. */
object TestImages {

    fun jpeg(width: Int = 400, height: Int = 300): ByteArray = encode(solid(width, height), "jpeg")

    fun png(width: Int = 400, height: Int = 300): ByteArray = encode(solid(width, height), "png")

    /**
     * A JPEG with an EXIF block, like a phone photo. The block carries a fake GPS marker
     * string, so tests can check it is gone after processing.
     */
    fun jpegWithExif(marker: String): ByteArray {
        val plain = jpeg()
        val exif = "Exif\u0000\u0000".toByteArray() + "MM\u0000*GPSLatitude=$marker".toByteArray()
        val segment = ByteBuffer.allocate(4 + exif.size)
            .put(0xFF.toByte()).put(0xE1.toByte()) // APP1, where EXIF lives
            .putShort((exif.size + 2).toShort())
            .put(exif)
            .array()
        // Insert right after the 2-byte start-of-image marker
        return plain.copyOfRange(0, 2) + segment + plain.copyOfRange(2, plain.size)
    }

    /** A tiny PNG whose header claims a huge size: decoding it would need gigabytes. */
    fun pngClaimingSize(width: Int, height: Int): ByteArray {
        val ihdr = ByteBuffer.allocate(13).putInt(width).putInt(height)
            .put(8).put(2).put(0).put(0).put(0) // 8-bit RGB, default compression/filter/interlace
            .array()
        return byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10) + chunk("IHDR", ihdr) + chunk("IEND", ByteArray(0))
    }

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val crc = CRC32().apply { update(type.toByteArray()); update(data) }.value.toInt()
        return ByteBuffer.allocate(12 + data.size).putInt(data.size).put(type.toByteArray()).put(data).putInt(crc).array()
    }

    private fun solid(width: Int, height: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().run { color = Color(30, 90, 200); fillRect(0, 0, width, height); dispose() }
    }

    private fun encode(image: BufferedImage, format: String): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
}
