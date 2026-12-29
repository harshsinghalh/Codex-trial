// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Discovery
import io.huly.android.core.enginebridge.Login
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Site
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.work.pauseProfileTimer
import io.huly.android.feature.auth.Access
import io.huly.android.feature.auth.AccountActions
import io.huly.android.feature.auth.Credentials
import io.huly.android.feature.auth.Method
import io.huly.android.feature.auth.WorkspaceRequest
import io.huly.android.feature.auth.beginAction
import io.huly.android.feature.auth.refreshWorkspaces
import io.huly.android.feature.auth.validSelection
import io.huly.android.feature.drive.clearWidgets
import io.huly.android.feature.drive.widgetTarget
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.serviceRetrySeconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import io.huly.android.feature.auth.R as AuthR

private class BusyService(
    val seconds: Int,
) : Exception()

private inline fun <T> requestService(
    endpoint: String,
    operation: () -> T,
): T =
    try {
        operation()
    } catch (failure: BridgeException.Network) {
        val pause = serviceRetrySeconds(endpoint).toInt()
        if (pause > 0) throw BusyService(pause)
        throw failure
    }

internal fun Context.failureText(cause: Throwable): String {
    if (cause is BusyService) return getString(AuthR.string.auth_busy_server, cause.seconds)
    return getString(
        when (cause) {
            is BridgeException.Network -> AuthR.string.auth_network
            is BridgeException.Credential -> AuthR.string.auth_credential
            is BridgeException.Rejected -> AuthR.string.auth_rejected
            is BridgeException.Storage -> AuthR.string.auth_storage
            is BridgeException.Protocol -> AuthR.string.auth_protocol
            is BridgeException.Conflict -> AuthR.string.auth_conflict
            is SecurityException -> AuthR.string.auth_changed
            is java.security.GeneralSecurityException -> AuthR.string.auth_certificate
            is IllegalArgumentException, is BridgeException.Input -> AuthR.string.auth_invalid_input
            else -> AuthR.string.auth_failure
        },
    )
}

private fun AccountModel.text(id: Int) = getApplication<Application>().getString(id)

internal data class Target(
    val profile: Profile,
    val space: Space,
)

internal class AccountModel(
    application: Application,
) : AndroidViewModel(application),
    AccountActions {
    internal val directory by lazy { Accounts(getApplication()) }
    private var login: Login? = null
    val state = MutableStateFlow(Access(busy = false))
    val target = MutableStateFlow<Target?>(null)

    @Volatile internal var listing: Job? = null

    init {
        accounts()
    }

    override fun accounts() =
        perform {
            login?.close()
            login = null
            state.value = Access(profiles = directory.list())
        }

    override fun inspect(settings: Discovery) =
        perform {
            login?.close()
            val active = requestService(settings.front.trimEnd('/') + "/config.json") { directory.discover(settings) }
            login = active
            state.update { it.copy(site = active.site, otpFor = null) }
        }

    override fun authenticate(credentials: Credentials) =
        perform {
            val channel = requireNotNull(login)
            val value =
                requestService(
                    channel.site.accounts,
                ) { channel.authenticate(credentials.method.rpc, credentials.body()) }
            when (credentials.method) {
                Method.RequestCode ->
                    state.update {
                        it.copy(
                            otpFor = credentials.email,
                            codeRequest = it.codeRequest + 1,
                            message = text(AuthR.string.auth_confirm_mail),
                        )
                    }
                Method.Reset -> state.update { it.copy(message = text(AuthR.string.auth_reset_mail)) }
                else -> finish(value, credentials.email)
            }
        }

    override fun authorize(
        site: Site,
        token: String,
    ) {
        if (state.value.site !== site) return
        perform {
            val channel = requireNotNull(login)
            require(channel.site === site)
            val result = requestService(channel.site.accounts) { channel.resolveAccessToken(token) }
            val info = JSONObject(result)
            finish(result, info.optString("name").ifBlank { info.getString("account") })
        }
    }

    private suspend fun finish(
        result: String,
        label: String,
    ) {
        val payload = JSONObject(result)
        if (payload.optBoolean("tfaRequired") || payload.optString("token").isBlank()) {
            state.update { it.copy(message = text(AuthR.string.auth_verify_mail)) }
            return
        }
        val active = requireNotNull(login)
        val profile = directory.remember(active, result, label)
        active.close()
        login = null
        select(profile)
    }

    override fun use(profile: Profile) = perform { select(profile) }

    override fun create(name: String) = perform { select(requireNotNull(state.value.profile), name) }

    override fun open(
        profile: Profile,
        space: Space,
    ) {
        val current = state.value.validSelection(profile, space) ?: return
        target.value = Target(profile, current)
    }

    override fun forget(profile: Profile) =
        perform {
            io.huly.android.feature.love.OfficeCalls
                .leave()
            getApplication<Application>().pauseProfileTimer(profile.id)
            getApplication<Application>().clearWidgets(profile, directory)
            getApplication<Application>().clearAlerts(profile, directory)
            directory.signOut(profile)
            state.value = Access(profiles = directory.list())
        }

    override fun onCleared() {
        login?.close()
        super.onCleared()
    }
}

private fun AccountModel.perform(operation: suspend () -> Unit) {
    if (!state.beginAction()) return
    listing?.cancel()
    listing = null
    viewModelScope.launch(Dispatchers.IO) {
        try {
            flow { emit(operation()) }
                .catch { cause -> state.update { it.copy(message = getApplication<Application>().failureText(cause)) } }
                .collect {}
        } finally {
            state.update { it.copy(busy = false) }
        }
    }
}

private suspend fun AccountModel.select(
    profile: Profile,
    name: String? = null,
) {
    val profiles = directory.list()
    require(profile in profiles)
    val cached = directory.cached(profile)
    val request = WorkspaceRequest(profile)
    val load = directory.prepareRefresh(profile, name)
    state.value = Access(profiles = profiles, profile = profile, spaces = cached, refresh = request)
    if (name == null) {
        listing =
            viewModelScope.launch(Dispatchers.IO) {
                state.refreshWorkspaces(request, getApplication<Application>()::failureText) {
                    requestService(profile.accounts) { load() }
                }
            }
    } else {
        // Keep creation exclusive until the write and subsequent listing both finish.
        state.refreshWorkspaces(request, getApplication<Application>()::failureText) {
            requestService(profile.accounts) { load() }
        }
    }
}

internal fun AccountModel.followWidget() =
    perform {
        getApplication<Application>().widgetTarget(directory)?.let { (profile, space) ->
            state.value = Access(profiles = directory.list(), profile = profile, spaces = directory.cached(profile))
            target.value = Target(profile, space)
        }
    }

internal fun AccountModel.followLink(uri: String) =
    perform {
        val matches =
            directory.list().mapNotNull { profile ->
                val link =
                    io.huly.android.feature.inbox
                        .workspaceLink(uri, profile.front)
                val space =
                    link?.let { pending ->
                        directory.cached(profile).find { pending.belongsTo(it.id, it.slug) }
                    }
                space?.let { Target(profile, it) }
            }
        val match = matches.singleOrNull()
        if (match != null) {
            state.value =
                Access(
                    profiles = directory.list(),
                    profile = match.profile,
                    spaces = directory.cached(match.profile),
                )
            target.value = match
        } else {
            state.update { it.copy(message = text(AuthR.string.auth_choose_link)) }
        }
    }
