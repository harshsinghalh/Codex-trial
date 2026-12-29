// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import android.content.Context

internal object AndroidTrust {
    @JvmStatic
    external fun initialize(context: Context): Boolean

    private var loaded = false

    @Synchronized
    fun load(context: Context) {
        if (!loaded) {
            System.loadLibrary("huly_uniffi")
            check(initialize(context.applicationContext))
            loaded = true
        }
    }
}
