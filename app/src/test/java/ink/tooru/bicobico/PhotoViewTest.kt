package ink.tooru.bicobico.content

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoViewTest {
    @Test fun zoomAnchorsOnTapAndResets() {
        val v = PhotoView()
        v.frame = Size(800f,600f)
        v.change(2.5f,Offset(100f,-50f))
        assertEquals(Offset(-150f,75f),v.pan)
        v.change(0f)
        assertEquals(Offset.Zero,v.pan)
        assertEquals(1f,v.zoom,0f)
    }

    @Test fun portraitCannotPanIntoEmptyMargins() {
        val v = PhotoView()
        v.frame = Size(800f,600f)
        v.aspect = .25f
        v.change(2f,delta=Offset(1000f,1000f))
        assertEquals(0f,v.pan.x,0f)
        assertEquals(300f,v.pan.y,0f)
        v.change(10f,delta=Offset(-5000f,-5000f))
        assertEquals(8f,v.zoom,0f)
        assertEquals(Offset(-200f,-2100f),v.pan)
    }

    @Test fun readRotateAndPixelSize() {
        val v=PhotoView()
        v.frame=Size(800f,600f)
        v.aspect=.1f
        v.pixels=Size(1200f,12000f)
        v.read()
        assertEquals(800f,v.scaled.width,.001f)
        assertEquals(3700f,v.pan.y,.01f)
        v.rotate()
        assertEquals(1f,v.zoom,0f)
        v.actualSize()
        assertEquals(12000f,v.scaled.width,.01f)
        assertEquals(1200f,v.scaled.height,.01f)
        v.slide(0f)
        assertEquals(1f,v.zoom,0f)
    }

    @Test fun decodeNormalAndInvertedQr() {
        val data="https://example.org/test"
        val qr=com.google.zxing.qrcode.QRCodeWriter().encode(data,com.google.zxing.BarcodeFormat.QR_CODE,240,240)
        val pixels=IntArray(240*240) { if (qr[it%240,it/240]) 0 else -1 }
        assertEquals(data,decodeQr(pixels,240,240))
        assertEquals(data,decodeQr(IntArray(pixels.size) { pixels[it].inv() },240,240))
        assertEquals(null,decodeQr(IntArray(240*240),240,240))
    }
}