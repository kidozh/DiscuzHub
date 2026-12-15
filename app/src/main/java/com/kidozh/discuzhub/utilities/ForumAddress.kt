package com.kidozh.discuzhub.utilities

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Accept a Discuz page, including a subdirectory installation, as the address. */
object ForumAddress {
    @JvmStatic fun base(raw: String): String? {
        val text = raw.trim()
        if (text.isBlank() || text.any { it.isWhitespace() || it.isISOControl() } || '\\' in text) return null
        val input = when {
            text.startsWith("//") -> "https:$text"
            "://" in text -> text
            else -> "https://$text"
        }
        val url = input.toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        var path = url.encodedPath.trimEnd('/')
        val leaf = path.substringAfterLast('/').lowercase()
        if (path.endsWith("/api/mobile/index.php", true)) {
            path = path.dropLast("/api/mobile/index.php".length)
        } else if (leaf.endsWith(".php") || leaf.endsWith(".html") || leaf.endsWith(".htm")) {
            path = path.substringBeforeLast('/')
        }
        return url.newBuilder().query(null).fragment(null).encodedPath(path.ifEmpty { "/" })
            .build().toString().trimEnd('/')
    }
}
