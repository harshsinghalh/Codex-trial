// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import android.content.Context
import io.huly.android.core.security.Vault
import io.huly.android.core.security.scope
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Server
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.PersistentList
import org.json.JSONObject
import java.io.Closeable

private const val INDEX = "profile-index"

// All Accounts instances in this process share the same encrypted profile index.
private val workspaceUpdates = WorkspaceUpdates()

class Discovery(
    val front: String,
    val overrides: String = "{}",
    val pem: String? = null,
    val pin: String? = null,
) {
    fun encode(): String =
        JSONObject()
            .put("front", front)
            .put("overrides", overrides)
            .put("pem", pem)
            .put("pin", pin)
            .toString()

    internal fun discover(): Server = Server.discover(front, overrides, pem, pin)

    companion object {
        fun parse(raw: String): Discovery =
            with(JSONObject(raw)) {
                Discovery(
                    required("front"),
                    required("overrides"),
                    optString("pem").ifBlank { null },
                    optString("pin").ifBlank { null },
                )
            }
    }
}

class Login internal constructor(
    private val server: Server,
    internal val settings: Discovery,
) : Closeable {
    val site =
        Site(
            server.origin(),
            server.accountsUrl(),
            JSONObject(server.manifest()).optString("VERSION"),
            describeCertificate(server.frontCertificate()),
        )

    fun authenticate(
        method: String,
        request: String,
    ): String {
        require(site.supported)
        return server.call(method, request, null)
    }

    fun resolveAccessToken(token: String): String {
        require(site.supported)
        val result = JSONObject(server.call("getLoginInfoByToken", "{}", token))
        return result.put("token", token).toString()
    }

    override fun close() = server.close()
}

class Accounts(
    context: Context,
) {
    private val application = context.applicationContext
    private val vault = Vault(application)

    init {
        AndroidTrust.load(application)
    }

    fun discover(settings: Discovery): Login {
        val server = settings.discover()
        return try {
            Login(server, settings)
        } catch (e: java.security.cert.CertificateException) {
            server.close()
            throw e
        }
    }

    fun list(): PersistentList<Profile> = profiles(vault.read(INDEX))

    fun remember(
        login: Login,
        result: String,
        label: String,
    ): Profile {
        val info = JSONObject(result)
        val id = info.required("account")
        val profile = Profile(login.site.front, id, label, login.site.accounts)
        workspaceUpdates.replace(profile.id) {
            val previous = list()
            val items = previous.removeAll { it.id == profile.id }.add(0, profile)
            vault.update(
                INDEX to items.encoded(),
                "account.${profile.id}" to info.required("token"),
                "server.${profile.id}" to login.settings.encode(),
                "spaces.${profile.id}" to
                    if (previous.any { it.id == profile.id && it.accounts == profile.accounts }) {
                        vault.read("spaces.${profile.id}")
                    } else {
                        null
                    },
            )
        }
        return profile
    }

    fun signOut(profile: Profile) {
        workspaceUpdates.replace(profile.id) {
            vault.update(
                INDEX to list().removeAll { it.id == profile.id }.encoded(),
                "account.${profile.id}" to null,
                "server.${profile.id}" to null,
                "spaces.${profile.id}" to null,
            )
        }
    }

    fun cached(profile: Profile): PersistentList<Space> = spaces(vault.read("spaces.${profile.id}") ?: "[]")

    fun refresh(
        profile: Profile,
        create: String? = null,
    ): PersistentList<Space> = prepareRefresh(profile, create).invoke()

    fun prepareRefresh(
        profile: Profile,
        create: String? = null,
    ): () -> PersistentList<Space> {
        val request =
            workspaceUpdates.prepare(
                key = profile.id,
                fetch = {
                    withServer(this@Accounts, profile, vault) { server, token ->
                        if (create != null) {
                            server.call("createWorkspace", JSONObject().put("workspaceName", create).toString(), token)
                            ensureCurrent()
                        }
                        val result = server.call("getUserWorkspaces", "{}", token)
                        result to spaces(result)
                    }
                },
                persist = { (raw, _) -> vault.update("spaces.${profile.id}" to raw) },
            )
        return { request().second }
    }

    fun connect(
        profile: Profile,
        space: Space,
    ): Session =
        workspaceUpdates.access(profile.id) {
            withServer(this@Accounts, profile, vault) { server, token ->
                val session = server.select(token, space.slug)
                var accepted = false
                try {
                    current {
                        if (session.workspaceId() != space.id) throw SecurityException("The workspace identity changed")
                        accepted = true
                        session
                    }
                } finally {
                    if (!accepted) session.close()
                }
            }
        }

    fun local(
        profile: Profile,
        space: Space,
    ): Engine {
        require(profile in list() && cached(profile).any { it.id == space.id })
        val id = scope(profile.front, profile.account, space.id)
        val path = application.noBackupFilesDir.resolve("$id.db")
        return vault.withSeed(id) { Engine.open(path.path, profile.front, profile.account, space.id, it) }
    }

    fun discovery(profile: Profile): Discovery {
        require(profile in list())
        return Discovery.parse(requireNotNull(vault.read("server.${profile.id}")))
    }
}

private fun <T> WorkspaceUpdates.Access.withServer(
    accounts: Accounts,
    profile: Profile,
    vault: Vault,
    action: (Server, String) -> T,
): T {
    val settings = current { accounts.discovery(profile) }
    return settings.discover().use { server ->
        if (profile.front != server.origin() || profile.accounts != server.accountsUrl()) {
            throw SecurityException("The authentication endpoint changed")
        }
        val token = current { requireNotNull(vault.read("account.${profile.id}")) }
        action(server, token)
    }
}
