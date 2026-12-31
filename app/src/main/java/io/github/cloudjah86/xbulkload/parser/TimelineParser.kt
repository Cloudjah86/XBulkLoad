package io.github.cloudjah86.xbulkload.parser

import io.github.cloudjah86.xbulkload.data.MediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

data class TimelineMedia(
    val tweetId: String,
    val mediaIndex: Int,
    val kind: MediaKind,
    val sourceUrl: String,
    val extension: String
)

data class ParsedTimelinePage(
    val targetUserId: String?,
    val media: List<TimelineMedia>,
    val tweetIds: Set<String>,
    val bottomCursor: String?,
    val timelinePresent: Boolean,
    val skippedWithoutVariants: Int = 0,
    val skippedRetweets: Int = 0
)

class TimelineParser(private val json: Json = Json { ignoreUnknownKeys = true }) {

    fun parse(body: String): ParsedTimelinePage? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()?.asObjectOrNull() ?: return null
        val data = root["data"].asObjectOrNull() ?: return null
        val user = data["user"].asObjectOrNull() ?: return null
        val result = user["result"].asObjectOrNull() ?: return null
        val targetUserId = result.stringOrNull("rest_id")
        val timeline = result["timeline"].asObjectOrNull() ?: result["timeline_v2"].asObjectOrNull()
            ?: return ParsedTimelinePage(
                targetUserId = targetUserId,
                media = emptyList(),
                tweetIds = emptySet(),
                bottomCursor = null,
                timelinePresent = false
            )

        val instructions = timeline["instructions"].asArrayOrNull() ?: JsonArray(emptyList())
        val tweetIds = linkedSetOf<String>()
        val mediaList = mutableListOf<TimelineMedia>()
        val seenMediaKeys = mutableSetOf<Pair<String, Int>>()
        var bottomCursor: String? = null
        var skippedWithoutVariants = 0
        var skippedRetweets = 0

        for (instruction in instructions) {
            val instructionObj = instruction.asObjectOrNull() ?: continue
            for (entry in entriesOf(instructionObj)) {
                val content = entry["content"].asObjectOrNull() ?: continue
                val entryId = entry.stringOrNull("entryId")
                val cursorType = content.stringOrNull("cursorType")
                if (cursorType != null || content.stringOrNull("entryType") == "TimelineTimelineCursor") {
                    val isBottom = cursorType.equals("Bottom", ignoreCase = true) ||
                        entryId?.startsWith("cursor-bottom") == true
                    if (isBottom) bottomCursor = content.stringOrNull("value")
                    continue
                }
                for (itemContent in itemContentsOf(content)) {
                    val tweet = itemContent["tweet_results"].asObjectOrNull()?.get("result") ?: continue
                    val tweetObj = unwrapTweet(tweet) ?: continue
                    val tweetId = tweetObj.stringOrNull("rest_id")
                        ?: tweetObj["legacy"].asObjectOrNull()?.stringOrNull("id_str")
                        ?: continue
                    tweetIds += tweetId
                    val legacy = tweetObj["legacy"].asObjectOrNull() ?: continue

                    if (isRetweet(legacy)) {
                        skippedRetweets++
                        continue
                    }
                    val authorId = tweetObj["core"].asObjectOrNull()
                        ?.get("user_results").asObjectOrNull()
                        ?.get("result").asObjectOrNull()
                        ?.stringOrNull("rest_id")
                        ?: legacy.stringOrNull("user_id_str")
                    if (targetUserId != null && authorId != null && authorId != targetUserId) {
                        continue
                    }

                    val entities = legacy["extended_entities"].asObjectOrNull()
                        ?: legacy["entities"].asObjectOrNull()
                    val mediaArray = entities?.get("media").asArrayOrNull() ?: continue
                    mediaArray.forEachIndexed { index, element ->
                        val mediaObj = element.asObjectOrNull() ?: return@forEachIndexed
                        val type = mediaObj.stringOrNull("type") ?: return@forEachIndexed
                        when (type) {
                            "photo" -> {
                                val url = mediaObj.stringOrNull("media_url_https") ?: return@forEachIndexed
                                val withOrig = if (url.contains('?')) "$url&name=orig" else "$url?name=orig"
                                val ext = extensionFromUrl(url) ?: "jpg"
                                val key = tweetId to index
                                if (seenMediaKeys.add(key)) {
                                    mediaList += TimelineMedia(tweetId, index, MediaKind.PHOTO, withOrig, ext)
                                }
                            }
                            "video", "animated_gif" -> {
                                val variantUrl = bestVideoVariant(mediaObj)
                                if (variantUrl == null) {
                                    skippedWithoutVariants++
                                    return@forEachIndexed
                                }
                                val kind = if (type == "animated_gif") MediaKind.GIF else MediaKind.VIDEO
                                val key = tweetId to index
                                if (seenMediaKeys.add(key)) {
                                    mediaList += TimelineMedia(tweetId, index, kind, variantUrl, "mp4")
                                }
                            }
                        }
                    }
                }
            }
        }

        return ParsedTimelinePage(
            targetUserId = targetUserId,
            media = mediaList,
            tweetIds = tweetIds,
            bottomCursor = bottomCursor,
            timelinePresent = true,
            skippedWithoutVariants = skippedWithoutVariants,
            skippedRetweets = skippedRetweets
        )
    }

    private fun entriesOf(instruction: JsonObject): List<JsonObject> {
        val type = instruction.stringOrNull("type")
        val entries = mutableListOf<JsonObject>()
        when (type) {
            "TimelineAddEntries" -> instruction["entries"].asArrayOrNull()?.forEach { element ->
                element.asObjectOrNull()?.let(entries::add)
            }
            "TimelineReplaceEntry" -> instruction["entry"].asObjectOrNull()?.let(entries::add)
            else -> {
                instruction["entries"].asArrayOrNull()?.forEach { element ->
                    element.asObjectOrNull()?.let(entries::add)
                }
                instruction["entry"].asObjectOrNull()?.let(entries::add)
            }
        }
        return entries
    }

    private fun itemContentsOf(content: JsonObject): List<JsonObject> {
        val result = mutableListOf<JsonObject>()
        content["itemContent"].asObjectOrNull()?.let(result::add)
        content["items"].asArrayOrNull()?.forEach { moduleItem ->
            val item = moduleItem.asObjectOrNull()?.get("item").asObjectOrNull()
            item?.get("itemContent").asObjectOrNull()?.let(result::add)
        }
        return result
    }

    private fun unwrapTweet(element: JsonElement?): JsonObject? {
        var obj = element.asObjectOrNull() ?: return null
        if (obj.stringOrNull("__typename") == "TweetWithVisibilityResults") {
            obj = obj["tweet"].asObjectOrNull() ?: return null
        }
        if (obj.stringOrNull("__typename") == "TweetTombstone") return null
        return obj
    }

    private fun isRetweet(legacy: JsonObject): Boolean {
        val retweet = legacy["retweeted_status_result"]
        if (retweet != null && retweet !is JsonNull) {
            val obj = retweet.asObjectOrNull()
            if (obj == null || obj.isNotEmpty()) return true
        }
        return legacy["retweeted"]?.asBooleanOrNull() == true
    }

    private fun bestVideoVariant(media: JsonObject): String? {
        val variants = media["video_info"].asObjectOrNull()?.get("variants").asArrayOrNull() ?: return null
        var bestUrl: String? = null
        var bestBitrate = -1L
        var fallbackUrl: String? = null
        for (element in variants) {
            val variant = element.asObjectOrNull() ?: continue
            val contentType = variant.stringOrNull("content_type") ?: continue
            if (contentType != "video/mp4") continue
            val url = variant.stringOrNull("url") ?: continue
            fallbackUrl = fallbackUrl ?: url
            val bitrate = variant.longOrNull("bitrate") ?: 0L
            if (bitrate > bestBitrate) {
                bestBitrate = bitrate
                bestUrl = url
            }
        }
        return bestUrl ?: fallbackUrl
    }

    private fun extensionFromUrl(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val segment = path.substringAfterLast('/')
        val dot = segment.lastIndexOf('.')
        if (dot < 0 || dot == segment.lastIndex) return null
        val ext = segment.substring(dot + 1).lowercase()
        return if (Regex("^[a-z0-9]{2,5}$").matches(ext)) ext else null
    }
}

private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

private fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

private fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    return (element as? JsonPrimitive)?.contentOrNull
}

private fun JsonObject.longOrNull(key: String): Long? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    return (element as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
}

private fun JsonElement?.asBooleanOrNull(): Boolean? {
    val element = this ?: return null
    if (element is JsonNull) return null
    return (element as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
}

@Suppress("unused")
private fun JsonObject.requireArray(key: String): JsonArray =
    (this[key] as? JsonArray) ?: JsonArray(emptyList())
