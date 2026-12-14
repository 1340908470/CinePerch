package ink.tooru.bicobico.data

import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PrivateChatTest {
    private val peer = Message("甲",9,"","",0,conversation = 9, seq = 42, acknowledged = 38, unread = 4)
    private fun request(action: ChatAction, seq: Long = 0, text: String = "") =
        chatRequest(7,9,action,seq,text,"token","device",100)

    @Test fun ackUsesExactSequenceNotTimestampOrMessageId() {
        val request = request(ChatAction.READ,1285290404823041)
        assertEquals("session_svr/v1/session_svr/update_ack",request.path)
        assertEquals("1285290404823041",request.body["ack_seqno"])
        assertEquals("9",request.body["talker_id"])
        assertEquals("1",request.body["session_type"])
        assertEquals("token",request.body["csrf"])
        assertEquals("token",request.body["csrf_token"])
        assertTrue(runCatching { request(ChatAction.READ) }.isFailure)
    }

    @Test fun onlyConfirmedReadsClearBadgesAndNewerMessagesSurvive() = runBlocking {
        val receipts = ChatReceipts(this)
        val calls = mutableListOf<Long>()
        val gate = CompletableDeferred<Unit>()
        var synced = 0
        fun read(seq: Long) = receipts.read(peer,seq,{ calls.add(it); gate.await() },{ synced++ })
        read(38); read(0)
        read(42); yield()
        read(42); read(40)
        assertEquals(4,receipts.project(peer).unread)
        gate.complete(Unit); yield()
        read(42); yield()
        assertEquals(listOf(42L),calls)
        assertEquals(1,synced)
        assertEquals(0,receipts.project(peer).unread)
        assertEquals(4,receipts.project(peer.copy(seq = 43)).unread)
        assertEquals(4,receipts.project(peer.copy(conversation = 10)).unread)
    }

    @Test fun failureCanRetryAndOverlappingReadsAreSerialized() = runBlocking {
        val receipts = ChatReceipts(this)
        receipts.read(peer,42,{ throw IOException() },{ fail() })
        yield()
        assertEquals(4,receipts.project(peer).unread)
        assertTrue(receipts.errors[9L] is IOException)
        val calls = mutableListOf<Long>()
        fun read(seq: Long) = receipts.read(peer,seq,{ calls.add(it); yield() },{})
        read(42); yield(); read(45); read(43)
        yield(); yield()
        assertEquals(listOf(42L,45L),calls)
        assertTrue(receipts.errors.isEmpty())
        assertEquals(45L,receipts.project(peer).acknowledged)
    }

    @Test fun switchingAccountsCancelsPendingReceipts() = runBlocking {
        val receipts = ChatReceipts(this)
        receipts.read(peer,42,{ awaitCancellation() },{ fail() })
        yield()
        receipts.clear()
        yield()
        assertEquals(peer,receipts.project(peer))
        assertTrue(receipts.errors.isEmpty())
    }

    @Test fun historyRefreshPreservesNewMessagesAndWithdrawals() {
        val prior = peer.copy(seq = 41,key = "100",text = "不可显示",bvid = "BV1234567890",
            pictures = listOf(Picture("url",1f)))
        val withdrawn = prior.retracted()
        val result = mergeChat(listOf(peer,withdrawn),listOf(prior,peer.copy(seq = 40)))
        assertEquals(listOf(42L,41L,40L),result.map { it.seq })
        assertEquals("消息已撤回",result[1].text)
        assertTrue(result[1].pictures.isEmpty() && result[1].bvid.isEmpty())
        assertEquals(peer,peer.withPreview(prior,7))
    }

    @Test fun textAndRecallUseDifferentPayloads() {
        val text = "你好\"\n[笑]&=🎵"
        val send = request(ChatAction.SEND,text = text)
        assertEquals(text,JSONObject(send.body.getValue("msg[content]")).getString("content"))
        assertEquals("1",send.body["msg[msg_type]"])
        assertEquals("7",send.body["msg[sender_uid]"])
        assertEquals("9",send.body["msg[receiver_id]"])
        assertFalse(send.query!!.containsValue(text))
        val recall = request(ChatAction.RECALL,text = "7354295169819585966")
        assertEquals("5",recall.body["msg[msg_type]"])
        assertEquals("7354295169819585966",recall.body["msg[content]"])
        assertTrue(runCatching { request(ChatAction.SEND,text = "中".repeat(700)) }.exceptionOrNull() is ServiceError)
    }

    @Test fun conversationActionsTargetTheRightPeer() {
        assertEquals("0",request(ChatAction.PIN).body["op_type"])
        assertEquals("1",request(ChatAction.UNPIN).body["op_type"])
        assertEquals("9",request(ChatAction.MUTE).body["dnd_uid"])
        assertEquals("1",request(ChatAction.MUTE).body["setting"])
        assertEquals("0",request(ChatAction.UNMUTE).body["setting"])
        assertEquals("9",request(ChatAction.REMOVE).body["talker_id"])
    }

    @Test fun imageAndReportKeepMessageKeysAndContentInTheBody() {
        val image = """{"url":"https://i0.hdslb.com/test.png","width":200,"height":100}"""
        val send = request(ChatAction.IMAGE,text = image)
        assertEquals("2",send.body["msg[msg_type]"])
        assertEquals(image,send.body["msg[content]"])
        assertFalse(send.query!!.containsValue(image))
        val report = chatRequest(7,9,ChatAction.REPORT,0,"7354295169819585966","token","device",100,reportReason = 4)
        assertEquals("9",report.body["accused_uid"])
        assertEquals("广告骚扰",report.body["reason_desc"])
        assertEquals("7354295169819585966",JSONObject(report.body.getValue("comment")).getString("msg_key"))
    }

    @Test fun newestSequenceWinsEvenWhenTimestampsAreInverted() {
        val me = Profile(7,"乙","",1,"",0.0)
        val data = JSONObject("""{"messages":[{"msg_seqno":42,"timestamp":2,"msg_type":1,"content":"新"},
            {"msg_seqno":41,"timestamp":5,"msg_type":1,"content":"旧"}]}""")
        val page = chatPage(data,peer,me,null)
        assertEquals(42L,page.items.last().seq)
        assertEquals("新",peer.withPreview(page.items.last(),7).text)
    }
}
