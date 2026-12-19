package ink.tooru.bicobico.content

import android.content.Context
import android.graphics.*
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.withSave
import coil.imageLoader
import coil.request.ImageRequest
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Comment
import ink.tooru.bicobico.data.Post
import ink.tooru.bicobico.data.countLabel
import ink.tooru.bicobico.data.timeLabel
import kotlinx.coroutines.*
import kotlin.math.max

private const val INK = 0xff212139.toInt()
private const val MUTED = 0xff757487.toInt()

private suspend fun Context.loadCardImage(url: String, size: Int): Bitmap? {
    if (url.isBlank()) return null
    return withTimeoutOrNull(6000) {
        val request = ImageRequest.Builder(this@loadCardImage).data(url).size(size)
            .allowHardware(false).build()
        imageLoader.execute(request).drawable?.toBitmap()
    }
}

private suspend fun Context.cardAvatar(url: String): Bitmap =
    loadCardImage(url,160) ?: BitmapFactory.decodeResource(resources,R.drawable.bili_default_avatar)

internal suspend fun Context.commentCard(clip: Clip, comment: Comment, post: Post? = null): Bitmap = withContext(Dispatchers.Default) {
    val avatar = async { cardAvatar(comment.avatar) }
    val cover = async { loadCardImage(clip.cover, 1080) }
    val pictures = comment.pictures.take(9).map { async { loadCardImage(it.url, 640) } }
    val ranges = mutableListOf<IntRange>()
    val message = SpannableString(commentCardText(comment.message.trim(), comment.linkTitles, onLink = { ranges.add(it) }))
    for (range in ranges) {
        message.setSpan(CardLinkSpan(this@commentCard, message.substring(range)), range.first, range.last + 1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    drawCard(clip, comment, avatar.await(), cover.await(), pictures.awaitAll(), post?.link ?: clip.cardLink, message)
}

// Keep the icon and its single-line label together, scaled from the 16sp comment row.
private class CardLinkSpan(context: Context, label: String) : ReplacementSpan() {
    private val ink = text(56, 0xff405984.toInt()).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }
    private val icon = context.getDrawable(R.drawable.ic_link)!!.mutate().apply {
        setTint(ink.color)
        setBounds(0, 0, 56, 56)
    }
    private val title = TextUtils.ellipsize(label, ink, 212 * 3.5f - 67, TextUtils.TruncateAt.END).toString()

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?) =
        67 + kotlin.math.ceil(ink.measureText(title)).toInt()

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float,
                      top: Int, y: Int, bottom: Int, paint: Paint) {
        canvas.withSave {
            translate(x, y + (ink.ascent() + ink.descent()) / 2 - 28)
            icon.draw(this)
        }
        canvas.drawText(title, x + 67, y.toFloat(), ink)
    }
}

internal suspend fun Context.postCard(post: Post): Bitmap = withContext(Dispatchers.Default) {
    val avatar = async { cardAvatar(post.avatar) }
    val source = post.original ?: post
    val images = post.pictures.ifEmpty { source.pictures }
    val pictures = images.take(9).map { async { loadCardImage(it.url,640) } }
    val media = post.video ?: source.video
    val cover = media?.let { loadCardImage(it.cover,1080) }
    val body = Comment(post.author,post.cardText,likes = post.likes ?: 0,
        count = post.comments?.toInt() ?: 0,timestamp = post.timestamp)
    drawCard(media,body,avatar.await(),cover,pictures.awaitAll(),post.link)
}

private fun text(size: Int, color: Int = INK, bold: Boolean = false) =
    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size.toFloat()
        this.color = color
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

private fun Canvas.crop(image: Bitmap, box: RectF, radius: Float) = withSave {
    clipPath(Path().apply { addRoundRect(box, radius, radius, Path.Direction.CW) })
    val scale = max(box.width() / image.width, box.height() / image.height)
    translate(box.centerX() - image.width * scale / 2, box.centerY() - image.height * scale / 2)
    scale(scale, scale)
    drawBitmap(image, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
}

private fun Canvas.label(value: String, x: Int, y: Int, style: TextPaint, width: Int = 1080 - x): Float {
    val line = TextUtils.ellipsize(value.replace('\n',' '), style, width.toFloat(), TextUtils.TruncateAt.END).toString()
    drawText(line, x.toFloat(), y.toFloat(), style)
    return x + style.measureText(line)
}

private val Clip.cardLink get() = page.takeIf { cardId.isNotBlank() }

private fun Context.cardFrame(link: String?, bottom: Int): Bitmap {
    val footerHeight = if (link == null) 204 else 248
    val bitmap = Bitmap.createBitmap(1080, bottom + footerHeight, Bitmap.Config.ARGB_8888)
    with(Canvas(bitmap)) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(970f, 0f, 1020f, 0xffffe4ed.toInt(), Color.WHITE, Shader.TileMode.CLAMP)
        drawRoundRect(0f, 0f, 1080f, bitmap.height.toFloat(), 42f, 42f, paint)
        val center = bottom + footerHeight / 2
        crop(getDrawable(R.mipmap.ic_spatial_launcher)!!.toBitmap(104,104),
            RectF(70f,center-52f,174f,center+52f),52f)
        label(getString(R.string.app_name),202,center-8,text(43,bold = true))
        label("分享自 PICO Space Pro",202,center+42,text(31,MUTED))
        if (link != null) drawBitmap(qrBitmap(link,222),825f,center-111f,null)
    }
    return bitmap
}

internal suspend fun Context.videoCard(clip: Clip): Bitmap = withContext(Dispatchers.Default) {
    val face = async { cardAvatar(clip.face) }
    val cover = loadCardImage(clip.cover,1080)
    val title = clip.title.trim()
    val layout = StaticLayout.Builder.obtain(title,0,title.length,text(56,bold = true),958)
        .setIncludePad(false).setLineSpacing(12f,1f).setMaxLines(4)
        .setEllipsize(TextUtils.TruncateAt.END).build()
    val row = 650 + layout.height + 86
    val bottom = row + 98
    val bitmap = cardFrame(clip.cardLink,bottom)
    val avatar = face.await()
    with(Canvas(bitmap)) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val box = RectF(49f,49f,1031f,601f)
        paint.color = 0xff756592.toInt()
        drawRoundRect(box,40f,40f,paint)
        if (cover != null) crop(cover,box,40f)
        paint.shader = LinearGradient(0f,435f,0f,601f,Color.TRANSPARENT,0xe6090e22.toInt(),Shader.TileMode.CLAMP)
        drawRoundRect(box,40f,40f,paint)
        val stats = text(34,Color.WHITE)
        var x = 90
        fun stat(icon: Int, value: Long) {
            getDrawable(icon)!!.mutate().apply {
                setTint(Color.WHITE)
                setBounds(x,529,x+44,573)
                draw(this@with)
            }
            x = label(countLabel(value),x+54,563,stats).toInt()+40
        }
        if (clip.live) {
            label(listOf("直播间",clip.tag).filter(String::isNotBlank).joinToString(" · "),90,563,stats,550)
            val audience = clip.audience.takeIf { it.isNotBlank() }?.let { "$it 人看过" }
                ?: if (clip.views > 0) "${countLabel(clip.views)} 人气" else ""
            drawText(audience,990f,563f,stats.apply { textAlign = Paint.Align.RIGHT })
        } else {
            if (clip.views > 0) stat(R.drawable.ic_player_play,clip.views)
            clip.danmaku?.let { stat(R.drawable.ic_danmaku_on,it) }
            if (clip.duration > 0) drawText(timeLabel(clip.duration),990f,563f,
                stats.apply { textAlign = Paint.Align.RIGHT })
        }

        paint.shader = null
        withSave {
            translate(61f,650f)
            val last = layout.lineCount - 1
            val baseline = layout.getLineBaseline(last).toFloat()
            val end = layout.getLineRight(last)
            paint.color = 0xffffdae8.toInt()
            drawRect(max(layout.getLineLeft(last),end-280f),baseline-7,end,baseline+11,paint)
            layout.draw(this)
        }
        val id = clip.cardId
        val idPaint = text(29,0xff8a899a.toInt()).apply { textAlign = Paint.Align.RIGHT }
        drawText(id,1010f,row+10f,idPaint)
        if (clip.author.isNotBlank()) {
            crop(avatar,RectF(70f,row-46f,162f,row+46f),46f)
            paint.color = 0xfff5528a.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            drawRoundRect(185f,row-17f,241f,row+17f,8f,8f,paint)
            label(if (clip.live) "主播" else "UP",193,row+10,text(if (clip.live) 20 else 26,paint.color,true))
            label(clip.author,260,row+14,text(38,bold = true),(720-idPaint.measureText(id).toInt()).coerceAtLeast(0))
        }
        paint.color = 0xffecebf2.toInt()
        paint.strokeWidth = 2f
        drawLine(70f,bottom.toFloat(),1010f,bottom.toFloat(),paint)
    }
    bitmap
}

private fun Context.drawCard(clip: Clip?, c: Comment, avatar: Bitmap, cover: Bitmap?, pictures: List<Bitmap?>,
                             link: String?, message: CharSequence = c.message.trim()): Bitmap {
    val body = StaticLayout.Builder.obtain(message, 0, message.length, text(56, bold = true), 930)
        .setIncludePad(false).setLineSpacing(18f, 1f).setMaxLines(32)
        .setEllipsize(TextUtils.TruncateAt.END).build()
    val pictureTop = 265 + if (message.isEmpty()) 0 else body.height + 30
    val columns = pictures.size.coerceIn(1, 3)
    val tile = if (columns == 1) 440 else 942 / columns - 12
    val stats = pictureTop + ((pictures.size + columns - 1) / columns) * (tile + 12) + 50
    val top = stats + 62
    val bottom = if (clip == null) top else top + 454
    val bitmap = cardFrame(link,bottom)
    with(Canvas(bitmap)) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        crop(avatar, RectF(74f,74f,204f,204f),65f)
        val date = publishedAt(c.timestamp).replaceFirst("-", "年").replaceFirst("-", "月").replaceFirst(" ", "日 ")
        val y = if (date.isEmpty()) 155 else 130
        val end = label(c.author, 235, y, text(44, bold = true), 495)
        c.level?.let {
            paint.color = 0xfffc8762.toInt()
            drawRoundRect(end+14,y-34f,end+104,y+6f,8f,8f,paint)
            label("LV$it",end.toInt()+25,y-4,text(29,Color.WHITE,true))
        }
        label(date, 235, 182, text(32, MUTED))
        paint.color = 0xffff70a0.toInt()
        for (x in listOf(900f, 958f)) {
            drawCircle(x, 151f, 21f, paint)
            drawPath(Path().apply {
                moveTo(x-21,151f)
                quadTo(x-22,112f,x+23,93f)
                lineTo(x+28,103f)
                quadTo(x-2,119f,x-3,151f)
                close()
            },paint)
        }
        if (message.isNotEmpty()) withSave {
            translate(75f,265f)
            val last = body.lineCount - 1
            val baseline = body.getLineBaseline(last).toFloat()
            paint.color = 0xffffdae8.toInt()
            drawRect(body.getLineLeft(last), baseline-9, body.getLineRight(last), baseline+10, paint)
            body.draw(this)
        }
        pictures.forEachIndexed { i, image ->
            val x = 75f + i % columns * (tile + 12)
            val py = pictureTop.toFloat() + i / columns * (tile + 12)
            if (image == null) label("[图片]",x.toInt(),py.toInt()+tile/2,text(36,MUTED))
            else crop(image,RectF(x,py,x+tile,py+tile),24f)
        }
        fun stat(icon: Int, x: Int, value: Long) {
            getDrawable(icon)!!.mutate().apply {
                setTint(MUTED)
                setBounds(x,stats-36,x+44,stats+8)
                draw(this@with)
            }
            label(countLabel(value), x+58, stats, text(36,MUTED))
        }
        stat(R.drawable.ic_thumb_up,75,c.likes)
        stat(R.drawable.ic_message,310,c.count.toLong())
        if (clip == null) return bitmap
        val rect = RectF(54f,top.toFloat(),1026f,bottom.toFloat())
        paint.color = 0xff756592.toInt()
        drawRoundRect(rect,42f,42f,paint)
        if (cover != null) crop(cover,rect,42f)
        paint.shader = LinearGradient(0f,top+145f,0f,bottom.toFloat(),
            intArrayOf(Color.TRANSPARENT,0xd9101634.toInt(),0xfa101634.toInt()),floatArrayOf(0f,.6f,1f),Shader.TileMode.CLAMP)
        drawRoundRect(rect,42f,42f,paint)
        label(clip.title,98,bottom-104,text(42,Color.WHITE,true),880)
        val duration = if (clip.duration > 0) "▶  "+timeLabel(clip.duration) else ""
        val meta = text(32,Color.WHITE)
        val right = if (duration.isEmpty()) 978 else 948 - meta.measureText(duration).toInt()
        val id = clip.cardId
        val idLabel = if (clip.author.isBlank() || id.isEmpty()) id else "  ·  $id"
        val idStyle = text(27,0xb8ffffff.toInt())
        var idX = 98
        if (clip.author.isNotBlank()) {
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = Color.WHITE
            drawRoundRect(98f,bottom-74f,154f,bottom-41f,6f,6f,paint)
            label("UP",106,bottom-48,text(26,Color.WHITE,true))
            val width = right - 170 - kotlin.math.ceil(idStyle.measureText(idLabel)).toInt()
            idX = label(clip.author,170,bottom-45,meta,width.coerceAtLeast(0)).toInt()
        }
        label(idLabel,idX,bottom-45,idStyle,right-idX)
        drawText(duration,978f,bottom-45f,meta.apply { textAlign = Paint.Align.RIGHT })
    }
    return bitmap
}
