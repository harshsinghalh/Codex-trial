// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

private const val EDITOR_IMAGE_LIMIT = 10L * 1024 * 1024
private const val HEX = 16
private const val COUNTER = 0xffffff
private const val MILLIS = 1000
private const val STAMP = 8
private const val SUFFIX = 6
private val random = SecureRandom()
private val instance = ByteArray(5).also(random::nextBytes).joinToString("") { "%02x".format(it) }
private val sequence = AtomicInteger(random.nextInt())

fun documentId(): String {
    val seconds = (System.currentTimeMillis() / MILLIS).toString(HEX).padStart(STAMP, '0')
    val counter = (sequence.getAndIncrement() and COUNTER).toString(HEX).padStart(SUFFIX, '0')
    return seconds + instance + counter
}

@Immutable
data class CollectionLink(
    val id: String,
    val type: String,
    val name: String,
)

@Immutable
data class Submission(
    val transactionId: String,
    val actor: String,
    val timestamp: Long,
) {
    init {
        require(transactionId.isNotBlank() && actor.isNotBlank() && timestamp > 0L)
    }
}

@Immutable
data class Change(
    val id: String,
    val type: String,
    val space: String,
    val body: String,
    val create: Boolean = false,
    val link: CollectionLink? = null,
    val remove: Boolean = false,
    val mixin: String? = null,
    val submission: Submission? = null,
) {
    private fun transactionKind() =
        when {
            mixin != null -> "core:class:TxMixin"
            remove -> "core:class:TxRemoveDoc"
            create -> "core:class:TxCreateDoc"
            else -> "core:class:TxUpdateDoc"
        }

    fun envelope(person: String): String {
        require(person.isNotBlank() && id.isNotBlank() && space.isNotBlank())
        require(!create || !remove)
        require(submission == null || submission.actor == person)
        val tx =
            JSONObject()
                .put("_id", submission?.transactionId ?: documentId())
                .put("_class", transactionKind())
                .put("space", "core:space:Tx")
                .put("objectId", id)
                .put("objectClass", type)
                .put("objectSpace", space)
                .put("modifiedOn", submission?.timestamp ?: System.currentTimeMillis())
                .put("modifiedBy", person)
        if (mixin != null) {
            attachMixin(tx, mixin)
        } else if (create) {
            tx.put("createdBy", person).put("attributes", JSONObject(body))
        } else if (!remove) {
            tx.put("operations", JSONObject(body))
        }
        link?.let {
            require(it.id.isNotBlank() && it.type.isNotBlank() && it.name.isNotBlank())
            tx.put("attachedTo", it.id).put("attachedToClass", it.type).put("collection", it.name)
        }
        return tx.toString()
    }

    private fun attachMixin(
        tx: JSONObject,
        name: String,
    ) {
        require(name.isNotBlank() && !create && !remove && link == null)
        tx.put("mixin", name).put("attributes", JSONObject(body))
    }
}

@Stable
interface WorkspaceData {
    suspend fun query(request: Query): PersistentList<Record>

    suspend fun write(change: Change)

    suspend fun image(file: String): ByteArray

    suspend fun uploadImage(
        file: File,
        mime: String,
    )

    suspend fun history(
        document: Record,
        source: String,
    ): String

    suspend fun draft(name: String): String?

    suspend fun save(
        name: String,
        value: String?,
    )
}

class Resources(
    private val profile: Profile,
    private val pending: () -> Unit,
) : WorkspaceData {
    val collaboration = Collaboration(profile.account, this, pending, ::db, ::channel)

    @Volatile private var engine: Engine? = null

    @Volatile private var online: Session? = null

    suspend fun local(
        db: Engine,
        block: suspend () -> Unit,
    ) {
        engine = db
        collaboration.engine.value = db
        try {
            block()
        } finally {
            collaboration.engine.value = null
            engine = null
        }
    }

    suspend fun connected(
        session: Session,
        block: suspend () -> Unit,
    ) {
        online = session
        try {
            block()
        } finally {
            collaboration.session.value = null
            online = null
        }
    }

    private fun db() = engine ?: throw BridgeException.Storage()

    private val channel: Session get() = online ?: throw BridgeException.Network()

    override suspend fun query(request: Query): PersistentList<Record> =
        withContext(Dispatchers.IO) {
            val db = db()
            try {
                online?.takeIf { it.state() == "Active" }?.refresh(db, request)
            } catch (_: BridgeException.Network) {
                return@withContext records(db.query(request.type, request.filter, request.options))
            }
            records(db.query(request.type, request.filter, request.options))
        }

    override suspend fun write(change: Change) =
        withContext(Dispatchers.IO) {
            val db = db()
            val person = collaboration.actor()
            db.apply(change.envelope(person), true)
            pending()
        }

    override suspend fun image(file: String): ByteArray = withContext(Dispatchers.IO) { channel.imageBytes(file) }

    override suspend fun uploadImage(
        file: File,
        mime: String,
    ): Unit =
        withContext(Dispatchers.IO) {
            val engine = db()
            val session = channel
            val size = file.length()
            require(size in 1..EDITOR_IMAGE_LIMIT && mime in setOf("image/png", "image/jpeg"))
            val sent = session.uploadNext(engine, file.path, file.name, mime)
            check(sent.toLong() == size)
            engine.saveDraft("system:upload:${file.name}", null)
            if (online !== session || this@Resources.engine !== engine) throw BridgeException.Network()
        }

    override suspend fun history(
        document: Record,
        source: String,
    ): String =
        withContext(Dispatchers.IO) {
            channel.getMarkup(document.type, document.id, CONTENT, source)
        }

    override suspend fun draft(name: String): String? = withContext(Dispatchers.IO) { db().draft("user.$name") }

    override suspend fun save(
        name: String,
        value: String?,
    ) = withContext(Dispatchers.IO) {
        db().saveDraft("user.$name", value)
    }
}
