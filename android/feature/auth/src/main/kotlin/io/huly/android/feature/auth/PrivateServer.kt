// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import io.huly.android.core.media.pairingAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

private const val MAX_IMPORT = 16384
private const val FIELDS = 4
private const val PEM_WIDTH = 64
private const val SHA_BYTES = 32

internal class PrivateServer(
    val address: String,
    val pin: String,
    val pem: String,
)

// One endpoint, one leaf SPKI pin and one CA. No credentials or endpoint overrides.
internal fun readPrivateServer(input: InputStream): PrivateServer {
    val bytes = ByteArray(MAX_IMPORT + 1)
    var count = 0
    while (count < bytes.size) {
        val read = input.read(bytes, count, bytes.size - count)
        if (read == -1) break
        require(read > 0)
        count += read
    }
    require(count in 1..MAX_IMPORT)
    val lines = String(bytes, 0, count, Charsets.US_ASCII).trimEnd().lines()
    require(lines.size == FIELDS && lines.first() == "Huly-Android-1")
    val (address, pin, encoded) = lines.drop(1)
    require(address == pairingAddress(address) && address.all { it in '!'..'~' })
    require(pin.startsWith("sha256/") && Base64.getDecoder().decode(pin.removePrefix("sha256/")).size == SHA_BYTES)
    val der = Base64.getDecoder().decode(encoded)
    val ca = CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
    require(ca.encoded.contentEquals(der) && ca.basicConstraints >= 0)
    ca.checkValidity()
    ca.verify(ca.publicKey)
    val body =
        Base64
            .getEncoder()
            .encodeToString(der)
            .chunked(PEM_WIDTH)
            .joinToString("\n")
    return PrivateServer(address, pin, "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----")
}

@Composable
internal fun ImportServer(
    enabled: Boolean,
    use: (PrivateServer) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var candidate by remember { mutableStateOf<PrivateServer?>(null) }
    var invalid by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val file =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                reading = true
                scope.launch {
                    candidate =
                        withContext(Dispatchers.IO) {
                            runCatching { resolver.openInputStream(uri)?.use(::readPrivateServer) }.getOrNull()
                        }
                    invalid = candidate == null
                    reading = false
                }
            }
        }
    AccountLink(enabled = enabled && !reading, onClick = {
        try {
            file.launch(arrayOf("text/plain", "application/octet-stream"))
        } catch (_: ActivityNotFoundException) {
            invalid = true
        }
    }) { Text(stringResource(R.string.auth_import)) }
    if (invalid) Text(stringResource(R.string.auth_invalid_file))
    candidate?.let { server ->
        AlertDialog(
            onDismissRequest = { candidate = null },
            title = { Text(stringResource(R.string.auth_review)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.auth_compare))
                    val style =
                        androidx.compose.material3.LocalTextStyle.current.copy(
                            textDirection = TextDirection.Ltr,
                        )
                    Text(server.address, style = style)
                    Text(server.pin, style = style)
                }
            },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    candidate = null
                    use(server)
                }) { Text(stringResource(R.string.auth_use_file)) }
            },
            dismissButton = {
                TextButton(onClick = { candidate = null }) { Text(stringResource(R.string.auth_cancel_file)) }
            },
        )
    }
}
