// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.content.Context
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.Theme
import io.huly.android.core.security.protectScreen
import io.huly.android.core.security.verifyOwner
import io.huly.android.core.work.hideInboxAlerts
import io.huly.android.feature.auth.SignIn
import io.huly.android.feature.drive.hideWidgets

internal fun FragmentActivity.bindHuly() {
    enableEdgeToEdge()
    val state = ScreenState(this)
    setContent {
        LifecycleStartEffect(state) {
            onStopOrDispose { if (!isChangingConfigurations) state.lock() }
        }
        state.Render()
    }
}

@androidx.compose.runtime.Stable
private class ScreenState(
    private val host: FragmentActivity,
) {
    private val settings get() = host.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private var locked by mutableStateOf(true)
    private var options by mutableStateOf(Options())
    private var notice by mutableStateOf<String?>(null)

    init {
        options =
            Options(
                theme = Theme.entries.find { it.name == settings.getString("theme", null) } ?: Theme.Oled,
                protect = settings.getBoolean("protect", true),
                lock = settings.getBoolean("lock", false),
                compact = settings.getBoolean("compact", false),
            )
        host.protectScreen(options.protect)
        locked = options.lock
    }

    @Composable
    fun Render() {
        HulyTheme(options.theme, options.compact) {
            Surface(Modifier.fillMaxSize(), color = LocalHulyColors.current.canvas) {
                Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    if (locked) {
                        Button(
                            onClick = { host.verifyOwner { locked = !it } },
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            Text("Unlock Huly")
                        }
                    } else {
                        MainScreen(options, notice, ::change)
                    }
                }
            }
        }
    }

    fun lock() {
        if (options.lock) locked = true
    }

    private fun change(value: Options) {
        notice = null
        if (options.lock != value.lock) {
            host.verifyOwner { ok ->
                if (ok) persist(value) else notice = "Device verification was unsuccessful. Check the screen lock."
            }
        } else {
            persist(value)
        }
    }

    private fun persist(value: Options) {
        settings
            .edit()
            .putBoolean("lock", value.lock)
            .putBoolean("protect", value.protect)
            .putBoolean("compact", value.compact)
            .putString("theme", value.theme.name)
            .apply()
        if (value.lock && !options.lock) {
            host.hideWidgets()
            host.hideInboxAlerts()
        }
        host.protectScreen(value.protect)
        options = value
    }
}

internal data class Options(
    val theme: Theme = Theme.Oled,
    val protect: Boolean = true,
    val lock: Boolean = false,
    val compact: Boolean = false,
)

@Composable
private fun MainScreen(
    options: Options,
    notice: String?,
    change: (Options) -> Unit,
) {
    val model: AccountModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val target by model.target.collectAsStateWithLifecycle()
    val chosen = target
    OpenWorkspaceLink(model, state.busy, chosen)
    if (chosen == null) {
        SignIn(state, model)
    } else {
        key(chosen.profile.id, chosen.space.id) {
            WorkspaceBrowser(chosen, options, notice, change) {
                io.huly.android.feature.love.OfficeCalls
                    .leave()
                model.target.value = null
            }
        }
    }
}
