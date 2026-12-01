package io.github.hipotures.subdicta

import io.github.hipotures.subdicta.ffi.CaptureFields
import io.github.hipotures.subdicta.ffi.ExifFields
import io.github.hipotures.subdicta.ffi.MetaException
import io.github.hipotures.subdicta.ffi.embedCapture
import io.github.hipotures.subdicta.ffi.readCapture
import io.github.hipotures.subdicta.ffi.isScreenshot
import io.github.hipotures.subdicta.ffi.readDescription
import io.github.hipotures.subdicta.ffi.readPatch
import io.github.hipotures.subdicta.ffi.writeDescription
import io.github.hipotures.subdicta.ffi.writePatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

/**
 * Calls the real Rust code (host build of libsubdicta_uniffi.so) through the
 * generated bindings, on real PNG/JPEG files that ImageIO must still decode.
 */
class NativeBindingsTest {
    private val text = "Zażółć gęślą jaźń: faktura <PDF> & \"przelew\""

    private fun image(format: String): File {
        val file = Files.createTempFile("Screenshot_", ".$format").toFile()
        val img = BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 32) for (y in 0 until 16) img.setRGB(x, y, x * 8 shl 16 or y * 16)
        assertTrue(ImageIO.write(img, format, file))
        file.deleteOnExit()
        return file
    }

    private fun roundTrip(format: String) {
        val file = image(format)
        assertNull(readDescription(file.path))
        writeDescription(file.path, text)
        assertEquals(text, readDescription(file.path))
        writeDescription(file.path, "drugi opis")
        assertEquals("drugi opis", readDescription(file.path))
        val decoded = ImageIO.read(file)
        assertNotNull("still a valid $format", decoded)
        assertEquals(32, decoded.width)
    }

    @Test fun png() = roundTrip("png")

    @Test fun jpeg() = roundTrip("jpg")

    @Test(expected = MetaException::class)
    fun notAnImage() {
        val file = Files.createTempFile("x", ".png").toFile().apply { writeText("nope"); deleteOnExit() }
        writeDescription(file.path, text)
    }

    @Test fun screenshotFilter() {
        assertTrue(isScreenshot("/storage/emulated/0/Pictures/Screenshots/Screenshot_1.png"))
        assertFalse(isScreenshot("/storage/emulated/0/DCIM/Camera/IMG_1.jpg"))
    }

    @Test
    fun patchNextToImage() {
        val img = image("jpg")
        val before = img.readBytes()
        val patch = writePatch(img.path, "test", "Zażółć gęślą jaźń")
        assertEquals(img.path + ".xmp", patch)
        assertTrue(before.contentEquals(img.readBytes()))
        assertEquals("Zażółć gęślą jaźń", readPatch(img.path))
        File(patch).delete()
        assertNull(readPatch(img.path))
    }

    /** A capture as the app writes it: PNG/JPEG still decode, the summary reads back. */
    private fun capture(format: String) {
        val src = image(format)
        val fields = CaptureFields(
            dictation = text, dictationLanguage = "pl-PL", sourceApp = "com.example", sourceAppLabel = "Example",
            ocrText = null, ocrEngine = null, capturedAt = "2026-12-01T12:00:00+01:00",
            originalWidth = 32u, originalHeight = 20u, crop = "system-bars", cropRect = listOf(0u, 2u, 32u, 18u),
            format = format, quality = null, version = "0.1.0+test",
        )
        val exif = ExifFields(
            make = "samsung", model = "SM-S918B", software = "Subdicta 0.1.0+test",
            dateTime = "2026:12:01 12:00:00", offset = "+01:00", width = 32u, height = 16u,
            latitude = 52.2297, longitude = 21.0122, altitude = 100.0,
        )
        val out = Files.createTempFile("Screenshot_", ".$format").toFile().apply { deleteOnExit() }
        out.writeBytes(embedCapture(src.readBytes(), fields, exif))
        val summary = readCapture(out.path)
        assertNotNull(summary)
        assertEquals(text, summary!!.dictation)
        assertEquals("Example", summary.sourceAppLabel)
        assertEquals(32, ImageIO.read(out).width)
    }

    @Test fun capturePng() = capture("png")

    @Test fun captureJpeg() = capture("jpg")
}
