package xyz.waozi.sleep

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.*
import org.junit.Test

class ScanTest {
    @Test fun qrFrameMustMatchPairedContent() {
        val text = "bathroom mirror"
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 320, 320)
        val frame = ByteArray(320 * 320) { if (matrix[it % 320, it / 320]) 0 else -1 }
        val key = readQr(frame, 320, 320)
        assertEquals(scanKey(text.toByteArray()), key)
        assertNotEquals(scanKey("another room".toByteArray()), key)
        assertNull(readQr(ByteArray(frame.size), 320, 320))
    }
}
