// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.huly.android.core.enginebridge.Discovery
import io.huly.android.core.media.pairingAddress
import io.huly.android.core.media.pairingServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun ServerForm(
    busy: Boolean,
    inspect: (Discovery) -> Unit,
) {
    var front by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var pem by remember { mutableStateOf("") }
    var overrides by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<PrivateServer?>(null) }

    fun changeAddress(value: String) {
        imported = null
        front = value
        invalid = false
    }
    ServerAddress(front, invalid, busy, ::changeAddress)
    PairingButtons(!busy) { value ->
        invalid = value == null
        if (value != null) changeAddress(value)
    }
    AccountLink(enabled = !busy, onClick = { advanced = !advanced }) { Text(stringResource(R.string.auth_advanced)) }
    if (advanced) {
        val profile = imported
        if (profile == null) {
            Setting(pin, R.string.auth_pin, !busy, true) {
                pin = it
                invalid = false
            }
            Setting(pem, R.string.auth_pem, !busy) {
                pem = it
                invalid = false
            }
            Setting(overrides, R.string.auth_overrides, !busy) {
                overrides = it
                invalid = false
            }
            ImportServer(!busy) {
                changeAddress(it.address)
                overrides = ""
                pem = ""
                pin = ""
                imported = it
            }
        } else {
            Text(profile.pin)
            AccountLink(
                enabled = !busy,
                onClick = { imported = null },
            ) { Text(stringResource(R.string.auth_clear_file)) }
        }
    }
    if (invalid) InvalidAddress()
    AccountButton(onClick = {
        val settings = parseSettings(front, overrides, imported?.pem ?: pem, imported?.pin ?: pin)
        invalid = settings == null
        if (settings != null) inspect(settings)
    }, enabled = !busy && front.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.auth_check))
    }
}

@Composable
private fun PairingButtons(
    enabled: Boolean,
    set: (String?) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val coroutine = rememberCoroutineScope()
    val photo =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                coroutine.launch {
                    set(withContext(Dispatchers.IO) { runCatching { resolver.pairingServer(uri) }.getOrNull() })
                }
            }
        }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { image ->
            if (image != null) {
                coroutine.launch {
                    set(withContext(Dispatchers.Default) { runCatching { image.pairingServer() }.getOrNull() })
                }
            }
        }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AccountLink(enabled = enabled, onClick = {
            try {
                photo.launch("image/*")
            } catch (_: android.content.ActivityNotFoundException) {
                set(null)
            }
        }) { Text(stringResource(R.string.auth_image)) }
        AccountLink(enabled = enabled, onClick = {
            try {
                camera.launch(null)
            } catch (_: android.content.ActivityNotFoundException) {
                set(null)
            }
        }) { Text(stringResource(R.string.auth_scan)) }
    }
}

@Composable
private fun Setting(
    value: String,
    label: Int,
    enabled: Boolean,
    single: Boolean = false,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(label)) },
        singleLine = single,
        textStyle = MaterialTheme.typography.bodyLarge.addressStyle(),
    )
}

private fun parseSettings(
    front: String,
    overrides: String,
    pem: String,
    pin: String,
): Discovery? =
    runCatching {
        val endpoints = JSONObject(overrides.ifBlank { "{}" })
        Discovery(
            pairingAddress(front),
            endpoints.toString(),
            pem.trim().ifBlank { null },
            pin.trim().ifBlank { null },
        )
    }.getOrNull()

@Composable
private fun ServerAddress(
    front: String,
    invalid: Boolean,
    busy: Boolean,
    changeAddress: (String) -> Unit,
) {
    Title(stringResource(R.string.auth_connect))
    Text(stringResource(R.string.auth_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(
        front,
        changeAddress,
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.auth_server)) },
        singleLine = true,
        isError = invalid,
        textStyle = MaterialTheme.typography.bodyLarge.addressStyle(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        enabled = !busy,
    )
}

@Composable
private fun InvalidAddress() {
    Text(
        stringResource(R.string.auth_invalid),
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
