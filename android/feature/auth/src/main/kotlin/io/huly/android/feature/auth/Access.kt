// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import io.huly.android.core.enginebridge.Discovery
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Site
import io.huly.android.core.enginebridge.Space
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject

@Immutable
data class Access(
    val profiles: PersistentList<Profile> = persistentListOf(),
    val site: Site? = null,
    val profile: Profile? = null,
    val spaces: PersistentList<Space> = persistentListOf(),
    val busy: Boolean = true,
    val refresh: WorkspaceRequest? = null,
    val codeRequest: Long = 0L,
    val message: String? = null,
    val otpFor: String? = null,
)

enum class Method(
    val label: Int,
    val rpc: String,
) {
    Password(R.string.auth_password_action, "login"),
    RequestCode(R.string.auth_request_action, "loginOtp"),
    Code(R.string.auth_code_action, "validateOtp"),
    Join(R.string.auth_join_action, "signUp"),
    Reset(R.string.auth_reset_action, "requestPasswordReset"),
}

class Credentials(
    val method: Method,
    val email: String,
    private val secret: String,
    private val first: String,
    private val last: String,
) {
    fun body(): String {
        val data = JSONObject().put("email", email.trim())
        when (method) {
            Method.Password -> data.put("password", secret)
            Method.Join -> data.put("password", secret).put("firstName", first.trim()).put("lastName", last.trim())
            Method.Code -> data.put("code", secret.trim())
            Method.Reset, Method.RequestCode -> Unit
        }
        return data.toString()
    }
}

@Stable
interface AccountActions {
    fun inspect(settings: Discovery)

    fun authenticate(credentials: Credentials)

    fun authorize(
        site: Site,
        token: String,
    )

    fun accounts()

    fun use(profile: Profile)

    fun forget(profile: Profile)

    fun create(name: String)

    fun open(
        profile: Profile,
        space: Space,
    )
}
