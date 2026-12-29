// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.work.InboxChecks
import io.huly.android.core.work.alertScope
import io.huly.android.nativebridge.BridgeException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Context.saveEndpoint(
    id: String,
    endpoint: String?,
) {
    val app = applicationContext
    CoroutineScope(Dispatchers.IO).launch { InboxChecks(app).updateEndpoint(id, PROVIDER, endpoint) }
}

internal suspend fun Context.clearAlerts(
    profile: Profile,
    accounts: Accounts,
) {
    val checks = InboxChecks(this)
    for (space in accounts.cached(profile)) {
        val id = alertScope(profile, space)
        if (checks.enabled(id)) {
            val push = checks.pushRequested(id)
            checks.disable(profile, space, remote = false)
            if (push) unsubscribe(id)
        }
    }
}

private suspend fun Context.gatewayAvailable(to: Target): Boolean =
    withContext(Dispatchers.IO) {
        try {
            Accounts(this@gatewayAvailable).connect(to.profile, to.space).use { it.notificationsAvailable() }
        } catch (_: BridgeException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

@Composable
internal fun InboxSettings(
    to: Target,
    online: Boolean,
) {
    val host = LocalActivity.current ?: return
    val app = host.applicationContext
    val checks = remember(app) { InboxChecks(app) }
    val id = alertScope(to.profile, to.space)
    var enabled by remember(id) { mutableStateOf(checks.enabled(id)) }
    var status by remember(id) { mutableStateOf("") }
    var busy by remember(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            if (allowed) {
                checks.enable(id)
                enabled = true
                status = ""
            } else {
                status = "Allow notifications in Android settings to receive inbox alerts."
            }
        }
    Text("Workspace notifications", style = MaterialTheme.typography.titleMedium)
    if (!enabled) {
        TextButton(onClick = {
            if (host.needsNotificationPermission()) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                checks.enable(id)
                enabled = true
                status = ""
            }
        }) { Text("Check inbox every 30 minutes") }
    } else {
        Text("Checks run when connected and battery permits.")
        TextButton(enabled = online && !busy, onClick = {
            busy = true
            scope.launch {
                if (app.gatewayAvailable(to)) {
                    checks.allowPush(id)
                    subscribe(host, id) { status = it }
                } else {
                    status = "Mobile gateway unavailable. Periodic checks are on."
                }
                busy = false
            }
        }) { Text("Set up encrypted push") }
        TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                val push = checks.pushRequested(id)
                withContext(Dispatchers.IO) { checks.disable(to.profile, to.space, online) }
                if (push) app.unsubscribe(id)
                enabled = false
                status = ""
                busy = false
            }
        }) { Text("Turn off inbox notifications") }
    }
    if (status.isNotEmpty()) Text(status)
}

private fun Context.needsNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
