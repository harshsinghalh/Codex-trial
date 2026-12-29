// SPDX-License-Identifier: EPL-2.0
import io.huly.android.nativebridge.Engine
import java.security.SecureRandom

fun main(args: Array<String>) {
    val seed = ByteArray(32).also(SecureRandom()::nextBytes)
    fun open() = Engine.open(args[0] + "/inbox", args[1], args[2], args[3], seed)
    try {
        val registration = open().use { it.notificationRegistration() }
        println(registration)
        val device = readln()
        val wire = readln()
        open().use {
            check(it.notificationRegistration() == registration)
            val plain = it.openNotification(wire)
            it.forgetNotifications(device)
            check(it.notificationRegistration() != registration)
            try {
                it.openNotification(wire)
                error("Old ciphertext accepted after key rotation")
            } catch (_: io.huly.android.nativebridge.BridgeException.Credential) {
                println(plain)
            }
        }
    } finally {
        seed.fill(0)
    }
}
