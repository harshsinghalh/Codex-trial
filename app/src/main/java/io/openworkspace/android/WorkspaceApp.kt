package io.openworkspace.android

import android.app.Application
import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import io.openworkspace.android.transfer.Transfers

class WorkspaceApp : Application() {
    val vault by lazy { Vault(this) }
    val client by lazy { httpClient() }
    val login by lazy { Login(vault, client, "$packageName://oauth/callback", BuildConfig.DEBUG) }
    val transfers by lazy { Transfers(this) }

    @Volatile private var active: Session? = null

    @Synchronized fun session() = active?.takeIf { it.active } ?: login.restore()?.also { active = it }

    @Synchronized fun finish(callback: String): Session {
        check(session() == null)
        return login.finish(callback).also { active = it }
    }

    @Synchronized fun forget() {
        active?.clear()
        active = null
        getSystemService(android.app.NotificationManager::class.java).cancelAll()
        listOf("grant", "attempt", "cursor", "client", "transfer", "push", "drafts").forEach { vault.write(it, null) }
        contentResolver.persistedUriPermissions.forEach { runCatching { contentResolver.releasePersistableUriPermission(it.uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    }
}
