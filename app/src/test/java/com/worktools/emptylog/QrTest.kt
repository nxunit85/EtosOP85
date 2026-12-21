package com.worktools.emptylog

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrTest {
    /** Renders the matrix to pixels (4 px per module) and reads it back with a QR reader. */
    private fun roundTrip(text: String): String {
        val m = qrMatrix(text)!!
        val s = 4
        val w = m.width * s
        val px = IntArray(w * w) { i ->
            val x = (i % w) / s
            val y = (i / w) / s
            if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val bmp = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, w, px)))
        return QRCodeReader().decode(bmp).text
    }

    @Test
    fun appLinkScans() = assertEquals(APP_DOWNLOAD_URL, roundTrip(APP_DOWNLOAD_URL))

    @Test
    fun sealzoneScans() = assertEquals("SEALZONE", roundTrip(SEALZONE))

    @Test
    fun locationScans() = assertEquals("5-547-P4", roundTrip("5-547-P4"))

    @Test
    fun unicodeScans() = assertEquals("Größe · Ü · €", roundTrip("Größe · Ü · €"))

    @Test
    fun emptyOrTooLong() {
        assertNull(qrMatrix(""))
        assertNull(qrMatrix("x".repeat(1001)))
    }
}
