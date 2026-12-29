// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.CodeVerifierUtil
import net.openid.appauth.ResponseTypeValues
import java.net.URI

internal fun oauthEndpoint(
    value: String,
    accounts: String,
): String {
    val uri = URI.create(value.trim())
    val approved = URI.create(accounts)
    require(uri.scheme == "https" && uri.host != null && uri.host == approved.host)
    require(uri.port == approved.port && uri.userInfo == null && uri.fragment == null)
    return uri.toASCIIString()
}

private fun createRequest(
    context: Context,
    accounts: String,
    authorization: String,
    token: String,
    client: String,
): AuthorizationRequest {
    val config =
        AuthorizationServiceConfiguration(
            Uri.parse(oauthEndpoint(authorization, accounts)),
            Uri.parse(oauthEndpoint(token, accounts)),
        )
    val redirect = Uri.parse("${context.packageName}:/oauth2redirect")
    val verifier = CodeVerifierUtil.generateRandomCodeVerifier()
    require(client.isNotBlank())
    return AuthorizationRequest
        .Builder(config, client.trim(), ResponseTypeValues.CODE, redirect)
        .setCodeVerifier(verifier)
        .build()
}

@Composable
internal fun OAuth(
    accounts: String,
    complete: (String) -> Unit,
) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    AccountLink(onClick = {
        show = !show
    }) { Text(stringResource(if (show) R.string.auth_hide_oauth else R.string.auth_oauth)) }
    if (!show) return
    var client by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf(false) }
    val service = remember(context) { AuthorizationService(context) }
    DisposableEffect(service) { onDispose { service.dispose() } }
    val launcher = rememberExchange({ service }, complete) { issue = true }
    Text(stringResource(R.string.auth_oauth_info, "${context.packageName}:/oauth2redirect"))
    OutlinedTextField(client, {
        client = it
    }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge.addressStyle(), label = {
        Text(stringResource(R.string.auth_client))
    }, singleLine = true)
    OutlinedTextField(start, {
        start = it
    }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge.addressStyle(), label = {
        Text(stringResource(R.string.auth_auth_url))
    }, singleLine = true)
    OutlinedTextField(token, {
        token = it
    }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge.addressStyle(), label = {
        Text(stringResource(R.string.auth_token_url))
    }, singleLine = true)
    AccountButton(onClick = {
        issue = false
        try {
            val request = createRequest(context, accounts, start, token, client)
            launcher.launch(service.getAuthorizationRequestIntent(request))
        } catch (_: IllegalArgumentException) {
            issue = true
        } catch (_: android.content.ActivityNotFoundException) {
            issue = true
        }
    }) { Text(stringResource(R.string.auth_browser)) }
    if (issue) Text(stringResource(R.string.auth_oauth_error))
}

@Composable
private fun rememberExchange(
    service: () -> AuthorizationService,
    complete: (String) -> Unit,
    fail: () -> Unit,
) = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    val response = result.data?.let(AuthorizationResponse::fromIntent)
    if (response?.authorizationCode == null || response.state == null || response.state != response.request.state) {
        fail()
    } else {
        service().performTokenRequest(response.createTokenExchangeRequest()) { data, _ ->
            val value = data?.accessToken
            if (value.isNullOrBlank()) fail() else complete(value)
        }
    }
}
