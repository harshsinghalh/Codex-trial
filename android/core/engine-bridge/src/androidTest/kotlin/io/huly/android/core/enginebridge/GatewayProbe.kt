// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import android.os.Bundle
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import io.huly.android.core.security.Vault
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val PROGRESS = 2
private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

/** Test APK only. Each stage runs in a fresh process, with no signing or workspace credentials. */
internal object GatewayProbe {
    fun exchange(
        stage: String,
        input: Bundle,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        AndroidTrust.load(targetContext)
        val account = UUID.fromString(input.getString("account")).toString()
        val workspace = UUID.fromString(input.getString("workspace")).toString()
        val vault = Vault(targetContext)
        val path = File(targetContext.filesDir, workspace).absolutePath
        val value =
            vault.withSeed(workspace) { seed ->
                Engine.open(path, "https://front.invalid/base/", account, workspace, seed).use { engine ->
                    when (stage) {
                        "register" -> engine.notificationRegistration()
                        "receive" -> receive(engine, input)
                        else -> error("Unknown integration step")
                    }
                }
            }
        val result = Base64.encodeToString(value.encodeToByteArray(), FLAGS)
        instrumentation.sendStatus(PROGRESS, Bundle().apply { putString("payload", result) })
    }

    private fun receive(
        engine: Engine,
        input: Bundle,
    ): String {
        val original = engine.notificationRegistration()
        val device = JSONObject(original).getString("device")
        val frame = Base64.decode(requireNotNull(input.getString("frame")), FLAGS).decodeToString()
        check(JSONObject(frame).getString("device") == device)
        val plain = engine.openNotification(frame)
        engine.forgetNotifications(device)
        check(original != engine.notificationRegistration())
        return try {
            engine.openNotification(frame)
            error("Revoked key accepted a previous notification")
        } catch (_: BridgeException.Credential) {
            plain
        }
    }
}
