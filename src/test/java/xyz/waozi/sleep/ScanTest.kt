package xyz.waozi.sleep

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.*
import org.junit.Test

class ScanTest {
    @Test fun qrFrameMustMatchPairedContent() {
        val text = "bathroom mirror"
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 320, 320)
        val frame = ByteArray(320 * 320) { if (matrix[it % 320, it / 320]) 0 else -1 }
        val key = readQr(frame, 320, 320)
        assertNull(readBarcode(frame, 320, 320))
        assertEquals(scanKey(text.toByteArray()), key)
        assertNotEquals(scanKey("another room".toByteArray()), key)
        assertNull(readQr(ByteArray(frame.size), 320, 320))
    }

    private fun barcode(format: BarcodeFormat, text: String): String? {
        val matrix = MultiFormatWriter().encode(text, format, 640, 160)
        val frame = ByteArray(640 * 160) { if (matrix[it % 640, it / 640]) 0 else -1 }
        val rotated = ByteArray(frame.size) { frame[(159 - it % 160) * 640 + it / 160] }
        val key = readBarcode(frame, 640, 160)
        assertEquals(format.name, key, readBarcode(rotated, 160, 640))
        assertNull(readQr(frame, 640, 160))
        return key
    }

    @Test fun supportedFormatsMatchInBothOrientations() {
        for ((format, text) in listOf(
            BarcodeFormat.EAN_13 to "4006381333931", BarcodeFormat.EAN_8 to "96385074",
            BarcodeFormat.UPC_A to "036000291452", BarcodeFormat.UPC_E to "04252614",
            BarcodeFormat.CODE_128 to "Wake-42", BarcodeFormat.CODE_39 to "WAKE42"
        )) {
            assertEquals(format.name, scanKey("${format.name}:$text".toByteArray()), barcode(format, text))
        }
        assertNull(barcode(BarcodeFormat.ITF, "12345678"))
        assertNull(readBarcode(ByteArray(640 * 160), 640, 160))
    }

    @Test fun practiceAndDismissalRequireBothFormatAndContent() {
        val key = requireNotNull(barcode(BarcodeFormat.CODE_128, "WAKE42"))
        val puzzle = "Barcode:$key"
        val sequence = challengeSequence(puzzle)
        assertTrue(challengeSolved(puzzle, 1 to 2, sequence, key))
        for (wrong in listOf(barcode(BarcodeFormat.CODE_39, "WAKE42"),
            barcode(BarcodeFormat.CODE_128, "WAKE43"), scanKey("WAKE42".toByteArray()))) {
            assertFalse(challengeSolved(puzzle, 1 to 2, sequence, requireNotNull(wrong)))
        }
    }
}
