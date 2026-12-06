package io.sadaftube.app.data.importexport

import io.sadaftube.app.domain.model.ChannelItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses subscription exports from:
 * 1. Google Takeout CSV (Channel Id,Channel Url,Channel Title)
 * 2. Google Takeout JSON (YouTube Data API subscription array)
 * 3. NewPipe JSON export ({"subscriptions": [{"url": "...", "name": "..."}]})
 */
object SubscriptionImportParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val channelIdRegex = Regex("""(?:youtube\.com/channel/)(UC[a-zA-Z0-9_-]+)""")

    fun parse(rawContent: String): List<ChannelItem> {
        val cleaned = rawContent.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return emptyList()

        return if (cleaned.startsWith("{") || cleaned.startsWith("[")) {
            parseJson(cleaned)
        } else {
            parseCsv(cleaned)
        }.distinctBy { it.id }
    }

    internal fun parseCsv(content: String): List<ChannelItem> {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return emptyList()

        val result = mutableListOf<ChannelItem>()
        for ((index, line) in lines.withIndex()) {
            val cols = splitCsvLine(line)
            if (cols.isEmpty()) continue
            // Skip header row
            if (index == 0 && cols[0].equals("Channel Id", ignoreCase = true)) continue

            val rawId = cols.getOrNull(0)?.trim().orEmpty()
            val rawUrl = cols.getOrNull(1)?.trim().orEmpty()
            val rawTitle = cols.getOrNull(2)?.trim().orEmpty()

            val channelId = when {
                rawId.startsWith("UC") -> rawId
                else -> extractChannelId(rawUrl) ?: continue
            }
            val url = rawUrl.ifBlank { "https://www.youtube.com/channel/$channelId" }
            val name = rawTitle.ifBlank { channelId }

            result.add(ChannelItem(id = channelId, name = name, url = url))
        }
        return result
    }

    internal fun parseJson(content: String): List<ChannelItem> {
        val element = runCatching { json.parseToJsonElement(content) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<ChannelItem>()

        when (element) {
            is JsonArray -> {
                // Google Takeout JSON array
                for (item in element) {
                    val obj = item as? JsonObject ?: continue
                    val snippet = obj["snippet"]?.jsonObject ?: obj
                    val title = snippet["title"]?.jsonPrimitive?.contentOrNull
                        ?: obj["name"]?.jsonPrimitive?.contentOrNull
                    val channelId = snippet["resourceId"]?.jsonObject?.get("channelId")?.jsonPrimitive?.contentOrNull
                        ?: obj["channelId"]?.jsonPrimitive?.contentOrNull
                        ?: extractChannelId(obj["url"]?.jsonPrimitive?.contentOrNull)
                    if (!channelId.isNullOrBlank()) {
                        result.add(
                            ChannelItem(
                                id = channelId,
                                name = title?.ifBlank { channelId } ?: channelId,
                                url = "https://www.youtube.com/channel/$channelId"
                            )
                        )
                    }
                }
            }
            is JsonObject -> {
                // NewPipe JSON format: { "subscriptions": [ { "service_id": 0, "url": "...", "name": "..." } ] }
                val subs = element["subscriptions"]?.jsonArray ?: return emptyList()
                for (item in subs) {
                    val obj = item as? JsonObject ?: continue
                    val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val channelId = extractChannelId(url) ?: continue
                    result.add(
                        ChannelItem(
                            id = channelId,
                            name = name.ifBlank { channelId },
                            url = url.ifBlank { "https://www.youtube.com/channel/$channelId" }
                        )
                    )
                }
            }
            else -> Unit
        }
        return result
    }

    internal fun splitCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    fields.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }

    private fun extractChannelId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return channelIdRegex.find(url)?.groupValues?.get(1)
    }
}
