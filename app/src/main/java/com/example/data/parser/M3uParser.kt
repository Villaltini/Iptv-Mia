package com.example.data.parser

data class ParsedChannel(
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val groupTitle: String = "General",
    val userAgent: String? = null,
    val referrer: String? = null,
    val orderIndex: Int = 0
)

object M3uParser {

    private val attributeRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")

    /**
     * Parses an M3U / M3U8 playlist text into a list of [ParsedChannel].
     * Also detects if [rawText] is a direct HLS media/master playlist (e.g. #EXT-X-STREAM-INF or
     * #EXT-X-TARGETDURATION) and wraps [sourceUrl] as a playable live channel.
     */
    fun parse(rawText: String, sourceUrl: String? = null): List<ParsedChannel> {
        val cleaned = rawText.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return emptyList()

        // If the user pasted or loaded a direct HLS stream manifest rather than an IPTV channel list
        val isHlsStreamManifest =
            (cleaned.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
                cleaned.contains("#EXT-X-TARGETDURATION", ignoreCase = true) ||
                cleaned.contains("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true)) &&
                !cleaned.contains("#EXTINF:", ignoreCase = true)

        if (isHlsStreamManifest && !sourceUrl.isNullOrBlank()) {
            return listOf(
                ParsedChannel(
                    name = deriveChannelNameFromUrl(sourceUrl),
                    streamUrl = sourceUrl.trim(),
                    groupTitle = "En vivo",
                    orderIndex = 0
                )
            )
        }

        val lines = cleaned.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val channels = mutableListOf<ParsedChannel>()

        var pendingName: String? = null
        var pendingLogo: String? = null
        var pendingGroup: String? = null
        var pendingUserAgent: String? = null
        var pendingReferrer: String? = null

        for (line in lines) {
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    continue
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val info = parseExtInfLine(line)
                    pendingName = info.name
                    pendingLogo = info.logoUrl
                    if (!info.groupTitle.isNullOrBlank()) {
                        pendingGroup = info.groupTitle
                    }
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val grp = line.substringAfter(":").trim()
                    if (grp.isNotEmpty()) {
                        pendingGroup = grp
                    }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(":").trim()
                    when {
                        opt.startsWith("http-user-agent=", ignoreCase = true) -> {
                            pendingUserAgent = opt.substringAfter("=").trim().trim('"')
                        }
                        opt.startsWith("http-referrer=", ignoreCase = true) -> {
                            pendingReferrer = opt.substringAfter("=").trim().trim('"')
                        }
                    }
                }
                line.startsWith("#") -> {
                    // Other metadata tags (#KODIPROP, comments, etc.)
                    continue
                }
                else -> {
                    // Stream URL line
                    val resolvedUrl = resolveStreamUrl(line, sourceUrl)
                    if (isPlayableStreamLine(resolvedUrl)) {
                        val channelName = pendingName?.takeIf { it.isNotBlank() }
                            ?: deriveChannelNameFromUrl(resolvedUrl)
                        channels.add(
                            ParsedChannel(
                                name = channelName,
                                streamUrl = resolvedUrl,
                                logoUrl = pendingLogo?.takeIf { it.isNotBlank() },
                                groupTitle = pendingGroup?.takeIf { it.isNotBlank() } ?: "General",
                                userAgent = pendingUserAgent?.takeIf { it.isNotBlank() },
                                referrer = pendingReferrer?.takeIf { it.isNotBlank() },
                                orderIndex = channels.size
                            )
                        )
                    }
                    // Reset pending metadata for next channel
                    pendingName = null
                    pendingLogo = null
                    pendingGroup = null
                    pendingUserAgent = null
                    pendingReferrer = null
                }
            }
        }

        // Fallback: if the text itself is just one or more direct stream URLs without #EXTINF
        if (channels.isEmpty() && !sourceUrl.isNullOrBlank() && isDirectStreamUrl(sourceUrl)) {
            return listOf(
                ParsedChannel(
                    name = deriveChannelNameFromUrl(sourceUrl),
                    streamUrl = sourceUrl.trim(),
                    groupTitle = "En vivo",
                    orderIndex = 0
                )
            )
        }

        return channels
    }

    fun isLikelyUrl(input: String): Boolean {
        val trimmed = input.trim()
        return (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)) &&
            !trimmed.contains('\n') &&
            !trimmed.contains('\r')
    }

    fun isDirectStreamUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        val pathPart = lower.substringBefore('?')
        return pathPart.endsWith(".m3u8") ||
            pathPart.endsWith(".ts") ||
            pathPart.endsWith(".mp4") ||
            pathPart.endsWith(".mpd")
    }

    fun deriveChannelNameFromUrl(url: String): String {
        val clean = url.trim().substringBefore('?').substringAfterLast('/')
        val withoutExt = clean.substringBeforeLast('.')
        return withoutExt
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .takeIf { it.isNotBlank() && it.length <= 40 }
            ?.replaceFirstChar { it.uppercase() }
            ?: "Transmisión en vivo"
    }

    private data class ExtInfData(
        val name: String,
        val logoUrl: String?,
        val groupTitle: String?
    )

    private fun parseExtInfLine(line: String): ExtInfData {
        val commaIndex = findChannelNameCommaIndex(line)
        val headerPart = if (commaIndex >= 0) line.substring(0, commaIndex) else line
        val displayName = if (commaIndex >= 0) {
            line.substring(commaIndex + 1).trim()
        } else {
            ""
        }

        var logo: String? = null
        var group: String? = null
        var tvgName: String? = null

        for (match in attributeRegex.findAll(headerPart)) {
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim()
            when (key) {
                "tvg-logo", "logo" -> if (value.isNotEmpty()) logo = value
                "group-title", "group" -> if (value.isNotEmpty()) group = value
                "tvg-name" -> if (value.isNotEmpty()) tvgName = value
            }
        }

        val resolvedName = displayName.ifBlank { tvgName ?: "" }
        return ExtInfData(
            name = resolvedName,
            logoUrl = logo,
            groupTitle = group
        )
    }

    /**
     * Finds the comma separating #EXTINF attributes from the channel name, ignoring commas
     * inside quoted attribute values.
     */
    private fun findChannelNameCommaIndex(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '"') {
                inQuotes = !inQuotes
            } else if (ch == ',' && !inQuotes) {
                return i
            }
        }
        return -1
    }

    private fun isPlayableStreamLine(line: String): Boolean {
        val lower = line.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("rtsp://") ||
            lower.startsWith("rtmp://")
    }

    private fun resolveStreamUrl(rawLine: String, baseUrl: String?): String {
        val trimmed = rawLine.trim()
        if (trimmed.contains("://") || baseUrl.isNullOrBlank()) return trimmed
        // Handle relative paths if an M3U playlist references relative streams
        return try {
            java.net.URI(baseUrl).resolve(trimmed).toString()
        } catch (_: Exception) {
            trimmed
        }
    }
}
