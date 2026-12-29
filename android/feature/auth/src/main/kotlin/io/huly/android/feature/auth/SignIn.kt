// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.hulyFocusRing
import io.huly.android.core.designsystem.monoId
import io.huly.android.core.enginebridge.Site

@Composable
fun SignIn(
    state: Access,
    actions: AccountActions,
) {
    val posture = currentWindowAdaptiveInfo().windowPosture
    val fold = posture.hingeList.firstOrNull { it.isSeparating || it.isOccluding }
    SignInContent(state, actions, fold?.bounds)
}

@Composable
internal fun SignInContent(
    state: Access,
    actions: AccountActions,
    hinge: Rect?,
) {
    val showBack = state.profile != null || state.site != null
    BackHandler(showBack && !state.busy) { actions.accounts() }
    val help =
        when {
            state.profile != null -> R.string.auth_space_help
            state.site != null -> R.string.auth_account_help
            else -> R.string.auth_server_help
        }
    AccessFrame(hinge, help) { compact ->
        key(state.profile, state.site, state.codeRequest) {
            if (state.profile != null) {
                Workspaces(state.profile, state, actions, compact)
            } else {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AccountHeader(compact, state, actions)
                    if (state.site != null) {
                        Identity(state.site, state, actions)
                    } else {
                        SavedAccounts(state, actions)
                        ServerForm(state.busy, actions::inspect)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountHeader(
    compact: Boolean,
    state: Access,
    actions: AccountActions,
) {
    if (compact) Brand()
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.profile != null || state.site != null) {
        AccountLink(onClick = actions::accounts, enabled = !state.busy) { Text(stringResource(R.string.auth_accounts)) }
    }
    state.message?.let { message ->
        Surface(shape = MaterialTheme.shapes.medium, color = LocalHulyColors.current.surface2) {
            Text(
                message,
                Modifier.fillMaxWidth().padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SavedAccounts(
    state: Access,
    actions: AccountActions,
) {
    if (state.profiles.isEmpty()) return
    Title(stringResource(R.string.auth_saved))
    state.profiles.forEach { profile ->
        AccountRow(profile.label, profile.front, !state.busy) { actions.use(profile) }
    }
    HorizontalDivider()
}

@Composable
internal fun Title(
    value: String,
    address: Boolean = false,
) {
    val style = MaterialTheme.typography.headlineSmall
    Text(value, style = if (address) style.addressStyle() else style, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun AccountRow(
    title: String,
    detail: String,
    enabled: Boolean,
    click: () -> Unit,
) {
    Surface(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).hulyFocusRing(),
        color = LocalHulyColors.current.surface2,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = monoId.addressStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Identity(
    site: Site,
    state: Access,
    actions: AccountActions,
) {
    Title(site.front, address = true)
    Text(stringResource(R.string.auth_service) + "\n" + site.accounts, style = monoId.addressStyle())
    Text(
        if (site.version.isBlank()) {
            stringResource(R.string.auth_missing_version)
        } else {
            stringResource(R.string.auth_version, site.version)
        },
    )
    var certificate by remember { mutableStateOf(false) }
    AccountLink(onClick = { certificate = !certificate }) {
        Text(stringResource(if (certificate) R.string.auth_hide_cert else R.string.auth_view_cert))
    }
    if (certificate) SelectionContainer { Text(site.certificate, style = monoId.addressStyle()) }
    if (site.supported) {
        LoginForm(state, actions)
        if (!state.busy) OAuth(site.accounts) { token -> actions.authorize(site, token) }
    } else {
        Text(stringResource(R.string.auth_incompatible))
    }
}

private fun completeName(
    method: Method,
    first: String,
    last: String,
): Boolean = method != Method.Join || (first.isNotBlank() && last.isNotBlank())

@Composable
private fun LoginForm(
    state: Access,
    actions: AccountActions,
) {
    var method by remember(state.otpFor) { mutableStateOf(if (state.otpFor == null) Method.Password else Method.Code) }
    var email by remember { mutableStateOf(state.otpFor.orEmpty()) }
    var secret by remember(method) { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    val otp = method == Method.Code
    val requiresSecret = method != Method.RequestCode && method != Method.Reset
    val join = method == Method.Join
    EmailField(email, !state.busy && !otp) { email = it }
    if (join) {
        NameField(first, R.string.auth_first, !state.busy) { first = it }
        NameField(last, R.string.auth_last, !state.busy) { last = it }
    }
    if (requiresSecret) {
        OutlinedTextField(
            secret,
            { secret = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(if (otp) R.string.auth_code else R.string.auth_password)) },
            singleLine = true,
            enabled = !state.busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (otp) KeyboardType.NumberPassword else KeyboardType.Password,
                ),
        )
    }
    val valid = !state.busy && email.isNotBlank() && (!requiresSecret || secret.isNotBlank())
    AccountButton(
        enabled = valid && completeName(method, first, last),
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            actions.authenticate(Credentials(method, email.trim(), secret, first, last))
            secret = ""
        },
    ) { Text(stringResource(method.label)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Method.entries.filter { it != method && it != Method.Code }.forEach { choice ->
            AccountLink(onClick = { method = choice }, enabled = !state.busy) { Text(stringResource(choice.label)) }
        }
    }
}

@Composable
private fun NameField(
    value: String,
    label: Int,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(label)) },
        singleLine = true,
    )
}

@Composable
private fun EmailField(
    value: String,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.auth_email)) },
        singleLine = true,
        enabled = enabled,
        textStyle = MaterialTheme.typography.bodyLarge.addressStyle(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        colors =
            OutlinedTextFieldDefaults.colors(
                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledBorderColor = MaterialTheme.colorScheme.outline,
            ),
    )
}
