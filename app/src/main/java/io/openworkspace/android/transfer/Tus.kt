package io.openworkspace.android.transfer

import io.openworkspace.android.auth.Session
import io.openworkspace.android.data.*
import java.io.*
import java.security.MessageDigest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

object Tus {
    fun path(id: String, given: String): String {
        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,256}")) || given != "/workspace-api/uploads/$id")throw InvalidReply()
        return given
    }
    fun chunk(unit: Long, offset: Long, size: Long): Int {
        if (unit !in 1..16777216L || offset !in 0..size || (offset != size && offset % unit != 0L))throw InvalidReply()
        return minOf((2097152L / unit).coerceAtLeast(1L) * unit, size - offset).toInt()
    }
    fun digest(source: InputStream, check: () -> Unit = {}): Pair<Long, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        var size = 0L
        source.use {
            while (true) {
                check()
                val count = it.read(buf)
                if (count < 0)break
                size += count
                md.update(buf, 0, count)
            }
        }
        return size to md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun send(session: Session, info: JSONObject, size: Long, open: () -> InputStream, progress: (Long) -> Unit = {}) {
        val wire = session.wire
        val route = path(info.string("id"), info.string("url"))
        if (info.getLong("size") != size)throw InvalidReply()
        if (info.getBoolean("finished"))return
        val unit = info.getLong("partSize")
        var offset = session.authenticated(true) { token ->
            wire.execute(wire.request(route, token).head().header("Tus-Resumable", "1.0.0").build()) {
                if (it.header("Upload-Length")?.toLongOrNull() != size)throw InvalidReply()
                it.header("Upload-Offset")?.toLongOrNull() ?: throw InvalidReply()
            }
        }
        DataInputStream(open().buffered()).use { input ->
            chunk(unit, offset, size)
            var skip = offset
            while (skip > 0) {
                val n = input.skip(skip)
                if (n == 0L) {
                    input.readByte()
                    skip--
                } else {
                    skip -= n
                }
            }
            while (true) {
                progress(offset)
                val buf = ByteArray(chunk(unit, offset, size))
                input.readFully(buf)
                val end = offset + buf.size
                val request = wire.request(route, session.bearer()).header("Upload-Offset", offset.toString())
                    .header("Tus-Resumable", "1.0.0").patch(buf.toRequestBody("application/offset+octet-stream".toMediaType())).build()
                val finished = wire.execute(request) { reply ->
                    when (reply.code) {
                        200 -> {
                            if (end != size || JSONObject(reply.peekBody(1048576L).string()).string("id") != info.string("fileId"))throw InvalidReply()
                            true
                        }
                        204 -> {
                            if (end <= offset || reply.header("Upload-Offset")?.toLongOrNull() != end)throw InvalidReply()
                            false
                        }
                        else -> throw InvalidReply()
                    }
                }
                if (finished)return
                offset = end
            }
        }
    }
    fun download(session: Session, id: String, output: OutputStream) {
        require(Op.Read in session.allowed)
        val wire = session.wire
        val route = wire.origin.endpoint("/workspace-api/files").newBuilder().addPathSegment(id).addPathSegment("content").build().encodedPath
        require(route.split('/').size == 5)
        session.authenticated(true) { token ->
            wire.execute(wire.request(route, token).build(), true) {
                if (it.code != 200 || it.header("X-Content-Kind") != "bytes")throw InvalidReply()
                val body = it.body ?: throw InvalidReply()
                val total = body.byteStream().copyTo(output, 65536)
                if (body.contentLength() >= 0 && body.contentLength() != total)throw EOFException()
            }
        }
    }
}
