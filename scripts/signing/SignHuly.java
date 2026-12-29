// SPDX-License-Identifier: EPL-2.0
// Local signing of a pre-verified, pinned FOSS release APK. No network operations.
import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import com.android.apksig.KeyConfig;
import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;

public final class SignHuly {
    private static final Console CONSOLE = System.console();
    private static final String TITLE = "Huly Android | Local release signing";
    private static final String ALIAS = "huly-release";
    private static final Path HOME = Path.of(System.getProperty("user.home")).toAbsolutePath();
    private static final Path KEYS = HOME.resolve("Huly-Android-Keys");
    private static final Path STORE = KEYS.resolve("Huly-release.p12");
    private static final Path PIN = KEYS.resolve("certificate.sha256");

    private static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }

    private static void message(String text, boolean error) {
        if (CONSOLE != null || java.awt.GraphicsEnvironment.isHeadless()) {
            (error ? System.err : System.out).println(text);
        } else {
            JOptionPane.showMessageDialog(null, text, TITLE,
                error ? JOptionPane.ERROR_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static void authorize() {
        String text = "Create the first release key for io.huly.android in\n" + KEYS +
            "\n\nIf you already have a release key, cancel and restore your key folder." +
            "\nSave the password separately and back up the folder before distribution.";
        boolean confirmed;
        if (CONSOLE != null) {
            confirmed = "CREATE".equals(CONSOLE.readLine("%s%nType CREATE to continue: ", text));
        } else {
            confirmed = JOptionPane.showConfirmDialog(null, text, TITLE, JOptionPane.YES_NO_OPTION)
                == JOptionPane.YES_OPTION;
        }
        if (!confirmed) throw new CancellationException();
    }

    private static char[] password(String prompt) {
        if (CONSOLE != null) {
            char[] value = CONSOLE.readPassword("%s: ", prompt);
            if (value == null) throw new CancellationException();
            return value;
        }
        JPasswordField field = new JPasswordField(32);
        try {
            int choice = JOptionPane.showConfirmDialog(null, new Object[]{prompt, field},
                TITLE, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) throw new CancellationException();
            return field.getPassword();
        } finally {
            field.setText("");
        }
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) != -1;) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String fingerprint(X509Certificate cert) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
    }

    private static void createStore(char[] pass) throws Exception {
        require(pass.length >= 12, "Choose at least 12 characters.");
        for (char c : pass) require(c >= 32 && c <= 126, "Use printable ASCII for PKCS12 compatibility.");
        char[] again = password("Repeat the new password");
        try {
            require(Arrays.equals(pass, again), "The passwords differ. No key was created.");
        } finally {
            Arrays.fill(again, '\0');
        }
        String exe = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")
            ? "keytool.exe" : "keytool";
        Path tool = Path.of(System.getProperty("java.home"), "bin", exe);
        require(Files.isRegularFile(tool), "Install a full JDK 17 or 21 with keytool.");
        boolean posix = Files.getFileStore(HOME).supportsFileAttributeView("posix");
        Path stage = posix
            ? Files.createTempDirectory(HOME, ".huly-key-", PosixFilePermissions.asFileAttribute(
                PosixFilePermissions.fromString("rwx------")))
            : Files.createTempDirectory(HOME, ".huly-key-");
        Path key = stage.resolve(STORE.getFileName());
        Path pin = stage.resolve(PIN.getFileName());
        try {
            Process process = new ProcessBuilder(tool.toString(), "-genkeypair",
                "-storetype", "PKCS12", "-keystore", key.toString(), "-alias", ALIAS,
                "-keyalg", "RSA", "-keysize", "3072", "-sigalg", "SHA256withRSA",
                "-validity", "10950", "-dname", "CN=Huly Android Release")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            // Passwords only cross the private stdin pipe, never argv, a file or the environment.
            try (OutputStream pipe = process.getOutputStream()) {
                for (int repeat = 0; repeat < 2; repeat++) {
                    for (char ch : pass) pipe.write(ch);
                    pipe.write('\n');
                }
            } finally {
                if (!process.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly().waitFor();
            }
            require(process.exitValue() == 0, "The JDK could not generate the key. Check your JDK and home directory.");
            if (posix) Files.setPosixFilePermissions(key, PosixFilePermissions.fromString("rw-------"));
            KeyStore ks = open(key, pass);
            Files.writeString(pin, fingerprint((X509Certificate)ks.getCertificate(ALIAS)) + "\n",
                StandardOpenOption.CREATE_NEW);
            Files.move(stage, KEYS); // Never replace or merge an existing key directory.
        } finally {
            Files.deleteIfExists(pin);
            Files.deleteIfExists(key);
            Files.deleteIfExists(stage);
        }
    }

    private static KeyStore open(Path store, char[] password) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(store)) {
            ks.load(input, password);
        }
        require(ks.size() == 1 && ks.isKeyEntry(ALIAS), "Unexpected key alias. Restore the original key folder.");
        return ks;
    }

    private static void run() throws Exception {
        require(CONSOLE != null || !java.awt.GraphicsEnvironment.isHeadless(),
            "Run java -jar Sign-Huly.jar in an interactive terminal.");
        Path root = Path.of(SignHuly.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        Path input = root.resolve("production/Huly-Android-unsigned.apk");
        Path output = root.resolve("Huly-Android.apk");
        require(!Files.exists(output, LinkOption.NOFOLLOW_LINKS),
            "Huly-Android.apk already exists. Move it before signing again.");
        require(sha256(root.resolve("production/apksig-8.11.1.jar")).equals(BuildPins.APKSIG),
            "Android signing library mismatch. Extract the original package again.");
        Path stage = Files.createTempDirectory(root, ".sign-");
        Path copy = stage.resolve("input.apk");
        Path result = stage.resolve("signed.apk");
        try {
            Files.copy(input, copy);
            require(sha256(copy).equals(BuildPins.APK), "APK mismatch. Extract the original package again.");
            boolean first = Files.notExists(KEYS, LinkOption.NOFOLLOW_LINKS);
            if (first) {
                authorize();
            } else {
                require(Files.isDirectory(KEYS, LinkOption.NOFOLLOW_LINKS) &&
                    Files.isRegularFile(STORE, LinkOption.NOFOLLOW_LINKS) &&
                    Files.isRegularFile(PIN, LinkOption.NOFOLLOW_LINKS),
                    "Incomplete key folder. Restore the original Huly-Android-Keys backup before continuing.");
            }
            char[] pass = password(first ? "New key password (12+ printable ASCII characters)" : "Release key password");
            String trusted;
            try {
                if (first) createStore(pass);
                KeyStore ks = open(STORE, pass);
                X509Certificate cert = (X509Certificate) ks.getCertificate(ALIAS);
                cert.checkValidity();
                trusted = Files.readString(PIN).strip();
                require(fingerprint(cert).equals(trusted), "Stored certificate fingerprint mismatch. Signing stopped.");
                Android.sign(copy, result, (PrivateKey)ks.getKey(ALIAS, pass), cert);
            } finally {
                Arrays.fill(pass, '\0');
            }
            Files.move(result, output);
            message("Signed APK verified\n" + output + "\n\nCertificate SHA-256\n" + trusted +
                "\n\nBack up this private folder securely\n" + KEYS +
                "\nKeep your password separately. Share only the APK.\nRelease approval is still pending.", false);
        } finally {
            Files.deleteIfExists(copy);
            Files.deleteIfExists(result);
            Files.deleteIfExists(stage);
        }
    }

    private static final class Android {
        static void sign(Path input, Path result, PrivateKey key, X509Certificate cert) throws Exception {
            ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder(ALIAS, new KeyConfig.Jca(key), List.of(cert)).build();
            new ApkSigner.Builder(List.of(signer))
                .setInputApk(input.toFile()).setOutputApk(result.toFile())
                .setDebuggableApkPermitted(false).setOtherSignersSignaturesPreserved(false)
                .setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true)
                .setV4SigningEnabled(false).setAlignmentPreserved(true).setLibraryPageAlignmentBytes(16384)
                .build().sign();
            ApkVerifier.Result verified = new ApkVerifier.Builder(result.toFile()).build().verify();
            require(verified.isVerified() && verified.isVerifiedUsingV2Scheme() &&
                verified.isVerifiedUsingV3Scheme() && verified.getSignerCertificates().equals(List.of(cert)),
                "The signed APK did not verify with the expected certificate.");
        }
    }

    public static void main(String[] args) {
        try {
            require(args.length == 0, "Run without arguments. Enter your password only at the prompt.");
            run();
        } catch (CancellationException cancelled) {
            message("Signing cancelled.", false);
            System.exit(2);
        } catch (Exception error) {
            message("Signing stopped. " + error.getMessage(), true);
            System.exit(1);
        }
    }
}
