package ink.tooru.bicobico.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.GzipSource
import okio.buffer
import java.io.IOException

private const val DM_URL = "https://app.bilibili.com/bilibili.community.service.dm.v1.DM/DmSegMobile"
private const val MAX_DM_BYTES = 16L * 1024 * 1024

// Unary DmSegMobileReq: oid (2), type (3), segment_index (4).
internal fun mobileSegmentRequest(cid: Long, segment: Long): ByteArray {
    require(cid > 0 && segment > 0)
    fun Buffer.varint(value: Long) {
        var n = value
        while (n >= 128) {
            writeByte(n.toInt() or 128)
            n = n ushr 7
        }
        writeByte(n.toInt())
    }
    val message = Buffer().apply {
        writeByte(16).varint(cid)
        writeByte(24).writeByte(1)
        writeByte(32).varint(segment)
    }
    return Buffer().apply {
        writeByte(0).writeInt(message.size.toInt())
        writeAll(message)
    }.readByteArray()
}

internal fun decodeMobileSegment(frame: Buffer, encoding: String?): List<Bullet> {
    require(frame.size >= 5)
    val compressed = frame.readByte().toInt()
    require(frame.readInt().toLong() == frame.size && frame.size <= MAX_DM_BYTES)
    val bytes = when (compressed) {
        0 -> frame.readByteArray()
        1 -> {
            require(encoding.equals("gzip",ignoreCase = true))
            GzipSource(frame).buffer().use {
                require(!it.request(MAX_DM_BYTES + 1))
                it.readByteArray()
            }
        }
        else -> error("Invalid gRPC compression flag")
    }
    return decodeSegment(bytes)
}

internal suspend fun mobileBullets(client: OkHttpClient, cid: Long, segment: Long): List<Bullet> =
    suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(DM_URL)
            .header("te","trailers").header("grpc-accept-encoding","gzip")
            .post(mobileSegmentRequest(cid,segment).toRequestBody("application/grpc".toMediaType()))
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWith(Result.failure(e))

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        if (!it.isSuccessful) throw ServiceError("HTTP ${it.code}")
                        val source = checkNotNull(it.body).source()
                        require(!source.request(MAX_DM_BYTES + 6))
                        val frame = Buffer().apply { writeAll(source) }
                        val status = it.trailers()["grpc-status"] ?: it.header("grpc-status")
                        if (status != null && status != "0") throw ServiceError("gRPC ${status.toIntOrNull()}")
                        Result.success(decodeMobileSegment(frame,it.header("grpc-encoding")))
                    }
                } catch (e: Exception) {
                    Result.failure(e)
                }
                continuation.resumeWith(result)
            }
        })
    }
