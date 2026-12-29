// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.os.ParcelUuid
import android.telecom.DisconnectCause
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

private class RoutingCall(
    parent: CoroutineScope,
    private val accepted: Boolean,
    private val change: Boolean,
) : CallControlScope,
    CoroutineScope by parent {
    val devices =
        listOf(
            CallEndpointCompat("Phone", CallEndpointCompat.TYPE_EARPIECE, ParcelUuid(UUID.randomUUID())),
            CallEndpointCompat("Phone", CallEndpointCompat.TYPE_SPEAKER, ParcelUuid(UUID.randomUUID())),
            CallEndpointCompat("Headset", CallEndpointCompat.TYPE_BLUETOOTH, ParcelUuid(UUID.randomUUID())),
        )
    val choices = mutableListOf<CallEndpointCompat>()
    private val id = ParcelUuid(UUID.randomUUID())
    override val currentCallEndpoint = flowOf(devices[1])
    override val availableEndpoints = flowOf(devices)
    override val isMuted = flowOf(true, false)

    override fun getCallId() = id

    override suspend fun setActive() =
        if (accepted) {
            CallControlResult.Success()
        } else {
            CallControlResult.Error(CallException.ERROR_CALL_NOT_PERMITTED_AT_PRESENT_TIME)
        }

    override suspend fun setInactive() = CallControlResult.Success()

    override suspend fun answer(callType: Int) = setActive()

    override suspend fun disconnect(disconnectCause: DisconnectCause) = CallControlResult.Success()

    override suspend fun requestEndpointChange(endpoint: CallEndpointCompat): CallControlResult {
        choices.add(endpoint)
        return if (change) CallControlResult.Success() else CallControlResult.Error(CallException.ERROR_UNKNOWN)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioRouteTest {
    @Test fun routesByPlatformIdentityAndNeverAutoEnablesTheMicrophone() {
        runBlocking {
            val routes = SoundRoutes()
            val call = RoutingCall(this, accepted = true, change = true)
            var mutes = 0
            routes.telecom(call, { mutes++ }, { error("Unexpected rejection") }) {
                withTimeout(3000) {
                    while (routes.selected < 0) yield()
                    assertEquals(1, routes.selected)
                    assertEquals(listOf("Phone", "Phone", "Headset"), routes.names)
                    routes.select(-1)
                    routes.select(3)
                    routes.select(2)
                }
            }
            assertEquals(1, mutes)
            assertFalse(routes.muted)
            assertSame(call.devices[2], call.choices.single())
        }
    }

    @Test fun rejectionDoesNotPretendTheOutputChanged() {
        runBlocking {
            val routes = SoundRoutes()
            val call = RoutingCall(this, accepted = true, change = false)
            var declined = false
            routes.telecom(call, {}, { declined = true }) {
                withTimeout(3000) {
                    while (routes.selected < 0) yield()
                    routes.select(0)
                }
            }
            assertTrue(declined)
            assertEquals(1, routes.selected)
        }
    }

    @Test fun mediaCannotStartIfTelecomDeniesTheCall() {
        var joined = false
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                val call = RoutingCall(this, accepted = false, change = true)
                SoundRoutes().telecom(call, {}, {}) { joined = true }
            }
        }
        assertFalse(joined)
    }
}
