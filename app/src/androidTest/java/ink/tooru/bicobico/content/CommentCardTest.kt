package ink.tooru.bicobico.content

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Comment
import ink.tooru.bicobico.data.Picture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CommentCardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val clip = Clip("沿着海岸线，坐一趟开往夏天的列车","远方放映室","",bvid = "BV1xx411c7mD",duration = 504)

    private fun assertTransparentCorners(card: Bitmap) {
        assertTrue(card.hasAlpha())
        for (x in listOf(0,card.width - 1)) for (y in listOf(0,card.height - 1)) {
            val dx = if (x == 0) 1 else -1
            val dy = if (y == 0) 1 else -1
            fun alpha(offset: Int) = Color.alpha(card.getPixel(x + dx * offset,y + dy * offset))
            assertEquals("Corner at $x,$y",0,alpha(0))
            // A 42 px radius crosses the diagonal at about 12.3 px.
            assertEquals(0,alpha(11))
            assertEquals(255,alpha(13))
        }
    }

    private fun scan(card: Bitmap): String {
        val pixels = IntArray(card.width * card.height)
        card.getPixels(pixels,0,card.width,0,0,card.width,card.height)
        val source = RGBLuminanceSource(card.width,card.height,pixels)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }

    @Test fun videoShareIncludesCoverAndScannableLink() = runBlocking {
        val image = "android.resource://${context.packageName}/${R.mipmap.ic_spatial_launcher}"
        val video = clip.copy(cover = image,face = image,views = 236000,danmaku = 1131)
        val card = context.videoCard(video)
        assertEquals(1080,card.width)
        assertEquals(video.page,scan(card))
        val uri = context.shareCardIntent(card).clipData!!.getItemAt(0).uri
        val decoded = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it)!! }
        assertTransparentCorners(decoded)
        val saved = context.saveCard(card)
        try {
            context.contentResolver.openInputStream(saved)!!.use {
                assertTransparentCorners(BitmapFactory.decodeStream(it)!!)
            }
        } finally {
            context.contentResolver.delete(saved,null,null)
        }
        assertEquals(video.page,scan(decoded))
        val long = context.videoCard(clip.copy(title = clip.title.repeat(20),author = "",episode = 12345))
        assertTrue(long.height > card.height)
        assertEquals("https://www.bilibili.com/bangumi/play/ep12345",scan(long))
    }

    @Test fun shareRendersLinkTitle() = runBlocking {
        val url = "https://b23.tv/abc"
        val title = "海边列车的夏日旅行"
        val comment = Comment("橘子汽水不加冰","终于找到这段风景的出处了！\n推荐 $url，\n傍晚那段真的很美。",
            likes = 2316, count = 86, level = 5, timestamp = 1786876920, linkTitles = mapOf(url to title))
        val card = context.commentCard(clip,comment)
        val expected = context.commentCard(clip,comment.copy(message = comment.message.replace(url,title)))
        assertFalse(card.sameAs(expected))
        assertTrue((265 until 550).any { y ->
            (75 until 1005).any { x -> card.getPixel(x,y) == 0xff405984.toInt() }
        })
        java.io.File(context.cacheDir,"comment-link.png").outputStream().use {
            assertTrue(card.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    }

    @Test fun shareAndSaveSameCard() = runBlocking {
        val comment = Comment("橘子汽水不加冰","小时候坐火车，\n总觉得月亮在跟着我跑。\n长大了才发现，\n它也陪我回了好多次家。",
            likes = 2316, count = 86, level = 5, timestamp = 1786876920)
        val card = context.commentCard(clip,comment)
        val share = context.shareCardIntent(card)
        assertEquals(Intent.ACTION_SEND,share.action)
        assertEquals("image/png",share.type)
        assertTrue(share.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri = share.clipData!!.getItemAt(0).uri
        assertEquals("content",uri.scheme)
        assertEquals(uri,share.getParcelableExtra(Intent.EXTRA_STREAM,android.net.Uri::class.java))
        val resolver = context.contentResolver
        val saved = context.saveCard(card)
        try {
            val bytes = resolver.openInputStream(uri)!!.use { it.readBytes() }
            val decoded = BitmapFactory.decodeByteArray(bytes,0,bytes.size)
            assertTransparentCorners(decoded)
            assertEquals(1080,decoded.width)
            assertEquals("https://www.bilibili.com/video/BV1xx411c7mD",scan(decoded))
            assertArrayEquals(bytes,resolver.openInputStream(saved)!!.use { it.readBytes() })
        } finally {
            resolver.delete(saved,null,null)
        }
    }

    @Test fun longCommentsHaveBoundedHeight() = runBlocking {
        val card = context.commentCard(clip,Comment("长昵称".repeat(50),"测试🌙\n".repeat(500)))
        assertTrue(card.height in 3000..4096)
    }

    @Test fun rendersAvatarCoverAndPictureWithoutText() = runBlocking {
        val image = "android.resource://${context.packageName}/${R.mipmap.ic_spatial_launcher}"
        val card = context.commentCard(clip.copy(cover = image),
            Comment("用户","",avatar = image,pictures = listOf(Picture(image,1f))))
        // The launcher image has a saturated pink band above its centre.
        for ((x,y) in listOf(139 to 90,295 to 320,540 to card.height-664)) {
            val pixel = card.getPixel(x,y)
            assertTrue("Missing image at $x,$y",Color.red(pixel) - Color.green(pixel) > 130)
        }
    }

    @Test fun episodeCodeUsesEpisodeShareLink() = runBlocking {
        val episode = clip.copy(episode = 12345)
        val card = context.commentCard(episode,Comment("用户","番剧评论"))
        assertEquals("https://www.bilibili.com/bangumi/play/ep12345",scan(card))
    }

    @Test fun longAuthorLeavesRoomForVideoIdAndDuration() = runBlocking {
        val video = clip.copy(author = "很长的作者名字".repeat(10), duration = 36001)
        val comment = Comment("用户","测试")
        val card = context.commentCard(video,comment)
        val other = context.commentCard(video.copy(bvid = "BV1111111111"),comment)
        val bottom = card.height - 248
        assertTrue((bottom-75 until bottom-35).any { y ->
            (450..780).any { x -> card.getPixel(x,y) != other.getPixel(x,y) }
        })
        assertEquals(video.page,scan(card))
    }
}
