# Private Huly on a Linux computer

The Android app has no default server. Each user enters their own HTTPS address or reviews their own connection file. The Docker stack here is an optional personal installation. It needs no Cloudflare account, Worker, tunnel, public domain, mobile gateway or public router port. Use a trusted LAN. Away from that network the phone needs a separately configured private route back to it.

## First start

Use a current Linux Docker Engine with the Compose v2 plugin or newer, Python 3.10+, OpenSSL 3, internet for the image pulls, and at least two CPUs and 8 GB of RAM available to Docker. The [upstream self-host guide](https://github.com/hcengineering/huly-selfhost) recommends four CPUs and 16 GB or more. Keep the host awake. Reserve stable private IPv4 addresses in the router for the Linux computer and phone. Keep the phone on the same trusted Wi-Fi and avoid guest isolation. No public DNS is needed.

From the Git project root, use your regular account with local Docker access.

```sh
python3 self-host/host.py up
```

Enter the Linux computer's LAN address and the phone's Wi-Fi address when prompted. Use plain IPv4 addresses without ports. The script binds HTTPS only on the selected host address at TCP 8443. Nginx accepts the host and the single selected device address and rejects other source addresses and wrong hostnames. Leave port forwarding off. An IP allow list is an extra restriction on a trusted LAN. It is not a substitute for Huly authentication or an authenticated VPN. With NAT, Docker Desktop, a guest network or rootless port forwarding, the source address might change. Verify it before relying on the allow list and keep the listener off untrusted networks.

The setup creates a separate Docker Compose project and generates fresh application, database, broker, blob store and TLS credentials. It waits for Compose startup and checks the HTTPS certificate, Huly version and advertised account and collaboration endpoints. It also requests the account provider list from the same HTTPS origin without sending credentials. An empty list is valid when no external providers are configured. First start can take several minutes. If it fails, review the stopped or unhealthy services locally. Run the same command again to reuse the existing instance. No command here deletes data.

## Connect the Android app

1. Sign and install the universal FOSS APK following the main README. To update, reuse the original signing key.
2. After the host reports successful discovery, privately copy only `~/.local/share/huly-android-private/Huly-Connect.txt` to the phone. This contains the server address, public CA certificate and server key fingerprint. Anyone with this file learns the address.
3. Open **Certificate and service settings** and choose **Import private server file**. Compare the full address and SHA-256 pin with the Linux terminal. Reject unexpected settings. Choose **Use these settings**, then **Check server**. Changing the address drops imported trust. The CA applies to this Huly connection and needs no system-wide installation.
4. Check the displayed service address, certificate and version. Create your owner account on the private instance, create a workspace, then test sign-in, workspace switching, sending a message, editing a document, and offline reconnect with non-sensitive data. Some optional integrations such as live media, mail, push and third-party accounts need separate service providers.

## Operations

| Command from the source root | Effect |
|---|---|
| `python3 self-host/host.py audit` | Check the running services, port and private TLS routing without printing the pairing file details. |
| `python3 self-host/host.py status` | Show local container status and verify HTTPS discovery. |
| `python3 self-host/host.py check` | Validate files, identity, proxy rules and rendered Compose configuration without starting services. |
| `python3 self-host/host.py phone` | Replace the allowed phone address, recreate only the proxy and recheck HTTPS. |
| `python3 self-host/host.py renew` | Renew the one-year leaf certificate with the existing key and CA, restart the proxy and verify it. Renew before expiry. |
| `python3 self-host/host.py stop` | Stop the project while retaining volumes. Run `up` to restart. |

Back up both the entire private directory and the matching Docker volumes. Follow upstream backup and migration instructions and verify a restore before upgrading. Losing the private directory loses credentials and the project name needed to reuse those volumes. The local CA expires after ten years. A CA or server key replacement needs fresh pairing, as does moving to a different server IP. Keep old and new deployments separate until migration is verified. Do not use a volume deletion command to troubleshoot a failed start.

The source templates are derived from [hcengineering/huly-selfhost](https://github.com/hcengineering/huly-selfhost/tree/ca3808a57c83518b971343df7d073753f38796ed) under EPL-2.0. The 14 container references are pinned by digest for this configuration. Review upstream releases and security fixes before long-term operation. The single-node setup has no automatic failover. Local Docker administrators have access to its credentials. Treat container logs, configuration dumps and backups as private.

## Verification before a public build

Keep the deployment directory, Android keys, connection file, private ZIP, data and logs off GitHub. No public release should include a particular operator's host. Build from a clean Git clone without the optional `hulyAppLinkHost` property. The universal check scans reachable Git history and the checkout for private files, checks literal app endpoints and inspects the packaged APKs. Supplying the private directory adds exact local address, secret and profile checks without printing the values. This additional check runs only on a trusted machine where the deployment exists.

```sh
python3 scripts/test-universal.py
python3 self-host/test_distribution.py android/app/build/outputs/apk/*/release/*-unsigned.apk
python3 scripts/universal.py --private-dir "$HOME/.local/share/huly-android-private" android/app/build/outputs/apk/*/release/*-unsigned.apk
```

Run `python3 self-host/test_host.py` with Docker Compose and OpenSSL, run `python3 self-host/test_readiness.py` for startup validation, then `python3 self-host/test_proxy.py` with a local nginx executable on PATH or in `NGINX_BIN`. These tests use disposable data. The proxy test substitutes local sockets for the Docker network. After the native host checks and Android debug builds, `python3 self-host/test_pair.py` tests the generated connection format, Kotlin parsing and Rust discovery together. A real deployment, account, physical phone and sustained workload are still required for end-to-end acceptance.

## Audit a running installation

Run `python3 self-host/host.py audit` from the source directory on the Linux host. The check compares the Compose service list and health with the local configuration, requires a single TCP mapping on the chosen private address and verifies the live leaf certificate, rejection of a foreign Host header, discovery and account service. It prints no pairing data. Startup and phone or certificate changes also run these checks before showing pairing details. The audit covers this Compose project. Check the router, firewall and other Docker projects separately.

## Local regression tests

Use `python3 -m unittest discover -s self-host -p 'test_*.py'` with nginx, Docker Compose and OpenSSL to check the setup, routing and readiness logic. The Docker runtime tests feed synthetic listings to a model rendered by Compose. They do not start a Huly instance.

After `scripts/verify-kotlin.sh` and the Android debug build and unit tests, run `python3 self-host/test_pair.py` and `python3 self-host/test_media.py`. The latter uses the compiled editor bridge with temporary encrypted databases and loopback TLS fixtures for the front, Datalake and Hulylake. It checks a cross-workspace refusal, an HTTP 503, a retry, readback, a delayed edit and encrypted reopen. Live Huly sign-in, service compatibility and authorization require a separate test on the actual deployment.
