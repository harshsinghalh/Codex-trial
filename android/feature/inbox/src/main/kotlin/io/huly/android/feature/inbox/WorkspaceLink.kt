// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.match
import java.net.URI
import java.net.URISyntaxException

private val slug = Regex("[a-zA-Z0-9_~-][a-zA-Z0-9_.~-]{0,254}")
private val tenantId = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
private val notificationId = Regex("[a-zA-Z0-9_.:~-]{1,128}")
private val issueKey = Regex("[^/\\s]+-[0-9]+")
private const val MAX_LINK = 4096
private const val TARGET_SEGMENTS = 3

data class WorkspaceLink(
    val workspace: String,
    val query: Query,
) {
    fun belongsTo(
        id: String,
        slug: String,
    ): Boolean = workspace == if (query.type == "notification:class:InboxNotification") id else slug
}

fun workspaceLink(
    text: String,
    front: String,
): WorkspaceLink? {
    if (text.length > MAX_LINK)return null
    return try {
        val address = URI(text)
        val site = URI(front)
        val base = site.path.trimEnd('/') + "/workbench/"
        val segments =
            address.path
                ?.takeIf { it.startsWith(base) }
                ?.removePrefix(base)
                ?.trimEnd('/')
                ?.split('/')
                .orEmpty()
        if (address.accepts(site) && segments.size >= TARGET_SEGMENTS && slug.matches(segments.first())) {
            address.extract(segments)?.let { WorkspaceLink(segments.first(), it) }
        } else {
            null
        }
    } catch (_: URISyntaxException) {
        null
    }
}

private fun URI.accepts(front: URI): Boolean {
    val authorized = host != null && host.equals(front.host, true)
    val clean = rawUserInfo == null && fragment == null && !rawPath.orEmpty().contains("%2f", true)
    return authorized && clean && scheme in setOf("huly", "https") && (port == front.port)
}

private fun URI.extract(path: List<String>): Query? {
    val value = path[2]
    return when (path[1]) {
        "inbox" -> inboxTarget(path)
        "tracker" ->
            value.takeIf { issueKey.matches(it) && path.size == TARGET_SEGMENTS }?.let {
                match("tracker:class:Issue", "identifier", it)
            }
        "document" ->
            value.substringAfterLast('-', "").takeIf { slug.matches(it) && path.size == TARGET_SEGMENTS }?.let {
                match("document:class:Document", "_id", it)
            }
        "chunter" -> {
            val key =
                rawQuery
                    .orEmpty()
                    .split('&')
                    .singleOrNull { it.startsWith("message=") }
                    ?.substringAfter('=')
            val type = if (path.size > TARGET_SEGMENTS)"chunter:class:ThreadMessage" else "chunter:class:ChatMessage"
            key?.takeIf(slug::matches)?.let { match(type, "_id", it) }
        }
        else -> null
    }
}

private fun URI.inboxTarget(path: List<String>): Query? =
    path[2]
        .takeIf { path.size == TARGET_SEGMENTS && tenantId.matches(path.first()) && rawQuery == null }
        ?.takeIf { notificationId.matches(it) && it != "." && it != ".." }
        ?.let { match("notification:class:InboxNotification", "_id", it) }
