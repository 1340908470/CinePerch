package ink.tooru.bicobico.data

import org.json.JSONObject

internal data class VideoRelation(val liked: Boolean, val coins: Int, val favorite: Boolean)
internal data class VideoFolder(val id: Long,val title: String,val chosen: Boolean)

private fun JSONObject.flag(name: String) = optBoolean(name) || optInt(name) == 1

internal fun videoRelation(data: JSONObject): VideoRelation {
    if (!data.has("like") || !data.has("coin") || !data.has("favorite"))
        throw ServiceError("无法确认当前互动状态")
    return VideoRelation(data.flag("like"),data.optInt("coin").coerceAtLeast(0),data.flag("favorite"))
}

internal suspend fun Account.videoRelation(aid: Long) =
    videoRelation(get("/x/web-interface/archive/relation?aid=$aid"))

internal fun videoFolders(data: JSONObject) = data.optJSONArray("list").objects().mapNotNull {
    val id = it.optLong("id")
    if (id <= 0) null else VideoFolder(id,it.str("title").ifBlank { "默认收藏夹" },it.flag("fav_state"))
}.distinctBy { it.id }

internal suspend fun Account.videoFolders(aid: Long): List<VideoFolder> {
    val mid = user?.id ?: throw SignedOut()
    return videoFolders(get("/x/v3/fav/folder/created/list-all?up_mid=$mid&rid=$aid&type=2"))
}

internal fun videoLikeFields(aid: Long,like: Boolean): Map<String,String> {
    require(aid > 0)
    return mapOf("aid" to aid.toString(),"like" to if (like) "1" else "2")
}

internal fun coinFields(aid: Long, amount: Int, remaining: Int): Map<String,String> {
    require(aid > 0 && amount in 1..minOf(remaining,2))
    return mapOf("aid" to aid.toString(),"multiply" to amount.toString(),"select_like" to "0")
}

internal fun folderFields(aid: Long, before: Set<Long>, after: Set<Long>): Map<String,String> {
    require(aid > 0 && before != after && (before + after).all { it > 0 })
    return mapOf("rid" to aid.toString(),"type" to "2",
        "add_media_ids" to (after-before).sorted().joinToString(","),
        "del_media_ids" to (before-after).sorted().joinToString(","))
}
