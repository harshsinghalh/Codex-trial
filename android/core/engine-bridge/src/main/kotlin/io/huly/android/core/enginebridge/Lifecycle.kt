// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import org.json.JSONArray

private const val POLL_MS = 500u

suspend fun Session.collectChanges(
    context: Context,
    engine: Engine,
) {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkChanged(network.networkHandle.toULong())
            }
        }
    manager.registerDefaultNetworkCallback(callback)
    try {
        while (currentCoroutineContext().isActive) {
            val message = nextEvent(POLL_MS) ?: continue
            engine.acceptEvent(message)
        }
    } finally {
        manager.unregisterNetworkCallback(callback)
    }
}

private fun Engine.acceptEvent(message: String) {
    val values = if (message.startsWith("[")) JSONArray(message) else JSONArray("[$message]")
    for (i in 0 until values.length()) {
        val tx = values.optJSONObject(i) ?: continue
        if (tx.has("objectId") || tx.has("txes")) apply(tx.toString(), false)
    }
}
