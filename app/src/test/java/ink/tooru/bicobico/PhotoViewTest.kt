package ink.tooru.bicobico.content

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoViewTest {
    @Test fun detailUsesFullWidthAndInterpolatesHeightDuringSwipe() {
        val wide = 16f/9
        val tall = .25f
        assertEquals(360f,postPictureHeight(640f,wide,tall,0f),.01f)
        assertEquals(2560f,postPictureHeight(640f,tall,wide,0f),.01f)
        assertEquals(1460f,postPictureHeight(640f,wide,tall,.5f),.01f)
        assertEquals(1460f,postPictureHeight(640f,tall,wide,-.5f),.01f)
    }

    @Test fun smallPreviewStartsAboveMinimumAndCanShrinkBeforeOriginalDownload() {
        val v=PhotoView()
        v.frame=Size(800f,600f)
        val small=Size(200f,150f)
        v.previewLoaded(small,sampled=false)
        assertEquals(v.frame,v.scaled)
        assertEquals(.25f,v.minimum,.0001f)
        assertEquals(.4f,v.level,.0001f)
        val thumbY=112f-v.level*92f
        v.slide(zoomTrackLevel(thumbY+18.4f,thumbY,v.level,132f,40f))
        assertEquals(.5f,v.zoom,.0001f)
        v.originalSize(small,pixel=false)
        assertEquals(.2f,v.level,.0001f)
        v.slide(0f)
        assertEquals(small,v.scaled)
        v.fit()
        assertEquals(.4f,v.level,.0001f)
        v.rotate()
        v.slide(0f)
        assertEquals(Size(150f,200f),v.scaled)
    }

    @Test fun sampledPreviewNeverReplacesOriginalPixelDimensions() {
        val v=PhotoView()
        v.frame=Size(800f,600f)
        v.previewLoaded(Size(4096f,3072f),sampled=true)
        assertEquals(Size.Zero,v.pixels)
        v.originalSize(Size(12000f,9000f),pixel=true)
        v.previewLoaded(Size(4096f,3072f),sampled=true)
        assertEquals(15f,v.nativeZoom,.001f)
        assertEquals(1f,v.level,.001f)
    }

    @Test fun verticalDragPreservesGripAndUpdatesZoomContinuously() {
        val v=PhotoView()
        v.frame=Size(800f,600f)
        fun drag(y: Float) = v.slide(zoomTrackLevel(y,72f,.5f,132f,40f))
        drag(72f)
        assertEquals(.5f,v.level,.001f)
        drag(49f)
        assertEquals(.75f,v.level,.001f)
        drag(-5f)
        assertEquals(v.limit,v.zoom,.001f)
        drag(170f)
        assertEquals(v.minimum,v.zoom,.001f)
        assertEquals(.75f,zoomTrackLevel(43f,43f,0f,132f,40f),.001f)
    }

    @Test fun pagingYieldsToZoomAndVerticalReading() {
        val v=PhotoView()
        v.frame=Size(800f,600f)
        val horizontal=Offset(-80f,8f)
        assertEquals(true,v.canPage)
        assertEquals(false,v.shouldPan(horizontal,10f))
        v.scaling=true
        assertEquals(false,v.canPage)
        v.scaling=false
        v.aspect=.2f
        v.fitWidth()
        assertEquals(true,v.canPage)
        assertEquals(false,v.shouldPan(horizontal,10f))
        assertEquals(true,v.shouldPan(Offset(5f,40f),10f))
        v.change(1.5f)
        assertEquals(false,v.canPage)
        assertEquals(true,v.shouldPan(horizontal,10f))
        assertEquals(false,v.shouldPan(Offset(2f,2f),10f))
        v.fit()
        assertEquals(true,v.canPage)
    }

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
        v.fitWidth()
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

    @Test fun minimapClampsAndRetainsReadingPosition() {
        val v=PhotoView()
        v.frame=Size(800f,600f)
        v.aspect=.6f
        assertEquals(false,v.longImage)
        v.aspect=.1f
        assertEquals(true,v.longImage)
        v.fitWidth()
        val map=Size(18f,180f)
        assertEquals(0f,v.viewport(map).top,.001f)
        v.moveViewport(map,Offset(90f,90f))
        assertEquals(Offset.Zero,v.pan)
        v.originalSize(Size(1000f,10000f),false)
        assertEquals(90f,v.viewport(map).center.y,.001f)
        v.moveViewport(map,Offset(-20f,300f))
        assertEquals(180f,v.viewport(map).bottom,.001f)
        v.rotate()
        v.change(2f)
        v.moveViewport(Size(180f,18f),Offset(180f,0f))
        assertEquals(180f,v.viewport(Size(180f,18f)).right,.001f)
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
