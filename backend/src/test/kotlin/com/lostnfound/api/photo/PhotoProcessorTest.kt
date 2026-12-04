package com.lostnfound.api.photo

import com.lostnfound.api.error.BadRequestException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoProcessorTest {

    private val processor = PhotoProcessor()

    private fun ByteArray.contains(text: String) = String(this, Charsets.ISO_8859_1).contains(text)
    private fun ByteArray.image() = ImageIO.read(ByteArrayInputStream(this))

    @Test
    fun `strips EXIF and location data`() {
        val upload = TestImages.jpegWithExif(marker = "SECRET-LOCATION")
        assertTrue(upload.contains("SECRET-LOCATION"), "test input should carry the marker")

        val out = processor.process(upload)

        for (file in listOf(out.large, out.thumb)) {
            assertFalse(file.contains("SECRET-LOCATION"))
            assertFalse(file.contains("Exif"))
        }
    }

    @Test
    fun `shrinks large photos and makes a thumbnail, keeping the shape`() {
        val out = processor.process(TestImages.jpeg(width = 4000, height = 3000))

        assertEquals(1600 to 1200, out.width to out.height)
        val large = out.large.image()
        assertEquals(1600 to 1200, large.width to large.height)
        val thumb = out.thumb.image()
        assertEquals(320 to 240, thumb.width to thumb.height)
    }

    @Test
    fun `never enlarges small photos`() {
        val out = processor.process(TestImages.jpeg(width = 200, height = 100))
        assertEquals(200 to 100, out.width to out.height)
    }

    @Test
    fun `accepts PNG and always outputs JPEG`() {
        val out = processor.process(TestImages.png())
        val format = ImageIO.getImageReaders(ImageIO.createImageInputStream(ByteArrayInputStream(out.large))).next().formatName
        assertEquals("jpeg", format.lowercase())
    }

    @Test
    fun `rejects files that are not images`() {
        assertThrows<BadRequestException> { processor.process("hello, not a photo".toByteArray()) }
        assertThrows<BadRequestException> { processor.process(ByteArray(0)) }
    }

    @Test
    fun `rejects an image cut off inside its header`() {
        assertThrows<BadRequestException> { processor.process(TestImages.jpeg().copyOf(20)) }
    }

    @Test
    fun `a JPEG cut off part-way still decodes, with the missing part filled in`() {
        // Java's decoder is lenient here. That's safe: the output is still only re-encoded pixels.
        val jpeg = TestImages.jpeg()
        val out = processor.process(jpeg.copyOf(jpeg.size / 2))
        assertEquals(400 to 300, out.width to out.height)
    }

    @Test
    fun `rejects a huge image before decoding it`() {
        // 30,000 x 30,000 = 900 megapixels; decoding would need about 3.6 GB
        val bomb = TestImages.pngClaimingSize(30_000, 30_000)
        assertTrue(bomb.size < 100, "the file itself is tiny")
        val e = assertThrows<BadRequestException> { processor.process(bomb) }
        assertTrue(e.message!!.contains("too large"))
    }
}
