// SPDX-License-Identifier: EPL-2.0
import io.huly.android.feature.auth.PrivateServer;
import io.huly.android.feature.auth.PrivateServerKt;
import io.huly.android.nativebridge.BridgeException;
import io.huly.android.nativebridge.Server;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

// Cross the real Android pairing parser, generated host binding, TLS verifier and discovery client.
public final class CheckPair {
    public static void main(String[] args) throws Exception {
        PrivateServer pair;
        try (var source = Files.newInputStream(Path.of(args[0]))) {
            pair = PrivateServerKt.readPrivateServer(source);
        }
        String front = pair.getAddress();
        String wrong = "sha256/" + Base64.getEncoder().encodeToString(new byte[32]);
        try {
            Server.Companion.discover(front, "{}", pair.getPem(), wrong).close();
            throw new AssertionError("Wrong pin accepted");
        } catch (BridgeException.Network expected) {
            // Valid private CA with a different leaf key must fail before HTTP.
        }
        try (Server server = Server.Companion.discover(front, "{}", pair.getPem(), pair.getPin())) {
            if (!server.origin().equals(front) || !server.accountsUrl().equals(front + "_accounts")) {
                throw new AssertionError("Unexpected service address");
            }
        }
        System.out.println("Private profile import, TLS rejection and trusted relative discovery passed");
    }
}
