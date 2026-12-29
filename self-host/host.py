#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Set up a private Huly instance on a Linux Docker host. No Cloudflare dependency."""

import argparse
import base64
import hashlib
import http.client
import ipaddress
import json
import os
import re
from pathlib import Path
import secrets
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import time

SOURCE = Path(__file__).resolve().parent
HOME = Path.home() / ".local/share/huly-android-private"
PRIVATE = tuple(ipaddress.ip_network(n) for n in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"))
PORT = 8443
PAIR = "Huly-Connect.txt"


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def lan(value):
    addr = ipaddress.IPv4Address(value)
    require(any(addr in n for n in PRIVATE), "Use a private IPv4 address on your trusted LAN.")
    return str(addr)


def shell(args, cwd, data=None):
    return subprocess.run(
        args, cwd=cwd, input=data, check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE
    ).stdout


def tls(root, address):
    def run(*args, data=None):
        return shell(["openssl", *args], root, data)

    key = ["-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes", "-sha256"]
    run(
        "req",
        "-x509",
        *key,
        "-days",
        "3650",
        "-subj",
        "/CN=Huly local CA",
        "-keyout",
        "ca.key",
        "-out",
        "ca.crt",
        "-addext",
        "basicConstraints=critical,CA:TRUE,pathlen:0",
        "-addext",
        "keyUsage=critical,keyCertSign,cRLSign",
    )
    run("req", "-new", *key, "-subj", "/CN=Huly private", "-keyout", "server.key", "-out", "server.csr")
    (root / "extensions").write_text(
        "basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature\n"
        f"extendedKeyUsage=serverAuth\nsubjectAltName=IP:{address}\n"
    )
    run(
        "x509",
        "-req",
        "-in",
        "server.csr",
        "-CA",
        "ca.crt",
        "-CAkey",
        "ca.key",
        "-CAcreateserial",
        "-days",
        "365",
        "-sha256",
        "-extfile",
        "extensions",
        "-out",
        "server.crt",
    )
    run("verify", "-CAfile", "ca.crt", "-purpose", "sslserver", "-verify_ip", address, "server.crt")
    public = run("x509", "-in", "server.crt", "-pubkey", "-noout")
    spki = run("pkey", "-pubin", "-outform", "DER", data=public)
    pin = "sha256/" + base64.b64encode(hashlib.sha256(spki).digest()).decode()
    ca = base64.b64encode(run("x509", "-in", "ca.crt", "-outform", "DER")).decode()
    (root / PAIR).write_text(f"Huly-Android-1\nhttps://{address}:{PORT}/\n{pin}\n{ca}\n")


def directory_ok(root):
    require(not root.is_symlink(), "Refusing a linked deployment directory.")
    resolved = root.resolve()
    require(
        SOURCE.parent not in resolved.parents and SOURCE.parent != resolved,
        "Keep the deployment outside the source tree.",
    )
    require(
        not any(
            (p / ".git").exists() or (p / "source.bundle").exists() for p in [resolved, *resolved.parents]
        ),
        "Keep the deployment outside Git and extracted distribution folders.",
    )


def setup(root, address, phone):
    address, phone = lan(address), lan(phone)
    require(address != phone, "Enter distinct addresses for the phone and server.")
    directory_ok(root)
    require(not root.exists(), "An existing instance was found. Refusing to replace any data.")
    root.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=root.parent) as scratch:
        stage = Path(scratch) / "server"
        stage.mkdir(mode=0o700)
        tls(stage, address)
        nginx = (SOURCE / "nginx.conf.in").read_text().replace("@LAN@", address).replace("@PHONE@", phone)
        (stage / "nginx.conf").write_text(nginx)
        shutil.copyfile(SOURCE / "private.yml", stage / "compose.yml")
        db = secrets.token_hex(32)
        values = dict(
            LAN_IP=address,
            HOST_ADDRESS=f"{address}:{PORT}",
            SECURE="true",
            DESKTOP_CHANNEL="0.7.426",
            DOCKER_NAME="huly_private_" + secrets.token_hex(6),
            CR_DATABASE="defaultdb",
            CR_USERNAME="selfhost",
            CR_USER_PASSWORD=db,
            CR_DB_URL=f"postgres://selfhost:{db}@cockroach:26257/defaultdb",
            REDPANDA_ADMIN_USER="superadmin",
            REDPANDA_ADMIN_PWD=secrets.token_hex(32),
            SECRET=secrets.token_hex(32),
            BLOB_USER=secrets.token_hex(10),
            BLOB_KEY=secrets.token_hex(32),
        )
        (stage / ".env").write_text("".join(f"{k}={v}\n" for k, v in values.items()))
        for file in stage.iterdir():
            file.chmod(0o600)
        stage.rename(root)


def run(root, *args, capture=False):
    # Prevent parent-shell variables from overriding addresses, names, credentials, volumes or Compose files.
    clean = {
        k: os.environ[k]
        for k in ("PATH", "HOME", "DOCKER_CONFIG", "XDG_RUNTIME_DIR", "LANG")
        if k in os.environ
    }
    return subprocess.run(
        ["docker", "compose", "--env-file", ".env", "-f", "compose.yml", *args],
        cwd=root,
        check=True,
        env=clean,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.PIPE if capture else None,
    ).stdout


def validate(root):
    directory_ok(root)
    require(
        root.stat().st_uid == os.getuid() and not root.stat().st_mode & 0o077,
        "Check private folder permissions.",
    )
    for file in (".env", "compose.yml", "nginx.conf", "ca.crt", "ca.key", "server.key", "server.crt", PAIR):
        path = root / file
        require(
            not path.is_symlink()
            and path.is_file()
            and path.stat().st_uid == os.getuid()
            and not path.stat().st_mode & 0o077,
            "Incomplete deployment or unsafe file permissions.",
        )
    env = dict(row.split("=", 1) for row in (root / ".env").read_text().splitlines())
    address = lan(env["LAN_IP"])
    url = f"https://{address}:{PORT}"
    nginx = (root / "nginx.conf").read_text()
    rules = re.findall(r"^    allow ([0-9.]+);$", nginx, re.MULTILINE)
    require(
        len(rules) == 2 and rules[0] == address and lan(rules[1]) != address, "Unexpected proxy allow list."
    )
    expected = (SOURCE / "nginx.conf.in").read_text().replace("@LAN@", address).replace("@PHONE@", rules[1])
    require(nginx == expected, "Proxy settings differ from the reviewed template. Check changes locally.")
    require(
        (root / "compose.yml").read_bytes() == (SOURCE / "private.yml").read_bytes(),
        "Deployment version changed. Review migration and backups first.",
    )
    require(
        env.get("SECURE") == "true" and env.get("HOST_ADDRESS") == f"{address}:{PORT}", "Check TLS settings."
    )
    require(re.fullmatch("huly_private_[0-9a-f]{12}", env["DOCKER_NAME"]), "Unexpected project name.")
    cfg = json.loads(run(root, "config", "--format", "json", capture=True))
    services = cfg["services"]
    published = [
        (name, p["host_ip"], str(p["published"]), p["target"])
        for name, v in services.items()
        for p in v.get("ports", [])
    ]
    require(published == [("nginx", address, str(PORT), PORT)], "Unexpected service port exposure.")
    require(
        all(not s.get("privileged") and not s.get("network_mode") for s in services.values()),
        "Unexpected network or privilege configuration.",
    )
    require(all(m["read_only"] for m in services["nginx"]["volumes"]), "Proxy mounts must be read-only.")
    require(
        services["front"]["environment"]["ACCOUNTS_URL"] == url + "/_accounts"
        and services["account"]["environment"]["TRANSACTOR_URL"].endswith(
            ";wss://" + env["HOST_ADDRESS"] + "/_transactor"
        ),
        "Discovery endpoints do not match the private host.",
    )
    for service in services.values():
        storage = service.get("environment", {}).get("STORAGE_CONFIG")
        if storage:
            require(
                storage.endswith("accessKey=" + env["BLOB_USER"] + "&secretKey=" + env["BLOB_KEY"]),
                "Object storage configuration mismatch.",
            )
    lines = (root / PAIR).read_text().splitlines()
    public = shell(["openssl", "x509", "-in", "server.crt", "-pubkey", "-noout"], root)
    spki = shell(["openssl", "pkey", "-pubin", "-outform", "DER"], root, public)
    key = shell(["openssl", "pkey", "-in", "server.key", "-pubout", "-outform", "DER"], root)
    require(spki == key, "Server key and leaf certificate do not match.")
    pin = "sha256/" + base64.b64encode(hashlib.sha256(spki).digest()).decode()
    ca = base64.b64encode(shell(["openssl", "x509", "-in", "ca.crt", "-outform", "DER"], root)).decode()
    require(lines == ["Huly-Android-1", url + "/", pin, ca], "Connection file and TLS identity differ.")
    return address


def replace_phone(root, address, phone):
    phone = lan(phone)
    require(phone != address, "Use a different address for your phone.")
    new = (SOURCE / "nginx.conf.in").read_text().replace("@LAN@", address).replace("@PHONE@", phone)
    with tempfile.TemporaryDirectory(dir=root) as temp:
        conf = Path(temp) / "nginx.conf"
        conf.write_text(new)
        conf.chmod(0o600)
        conf.replace(root / "nginx.conf")


def renew(root, address):
    # Keep the same server public key, CA and pinned identity across leaf certificate renewals.
    with tempfile.TemporaryDirectory(dir=root) as temp:
        path = Path(temp)
        (path / "extensions").write_text(
            "basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature\n"
            f"extendedKeyUsage=serverAuth\nsubjectAltName=IP:{address}\n"
        )
        shell(
            [
                "openssl",
                "req",
                "-new",
                "-key",
                "server.key",
                "-subj",
                "/CN=Huly private",
                "-out",
                path / "server.csr",
            ],
            root,
        )
        out = path / "server.crt"
        shell(
            [
                "openssl",
                "x509",
                "-req",
                "-in",
                path / "server.csr",
                "-CA",
                "ca.crt",
                "-CAkey",
                "ca.key",
                "-set_serial",
                "0x" + secrets.token_hex(16),
                "-days",
                "365",
                "-sha256",
                "-extfile",
                path / "extensions",
                "-out",
                out,
            ],
            root,
        )
        shell(
            ["openssl", "verify", "-CAfile", "ca.crt", "-purpose", "sslserver", "-verify_ip", address, out],
            root,
        )
        out.chmod(0o600)
        out.replace(root / "server.crt")


def service_rows(raw):
    text = raw.decode() if isinstance(raw, bytes) else raw
    rows = json.loads(text) if text.lstrip().startswith("[") else [
        json.loads(line) for line in text.splitlines() if line.strip()
    ]
    require(rows and all(isinstance(row, dict) for row in rows), "No running Compose project found.")
    return rows


def check_services(model, rows, address):
    services = model["services"]
    seen = set()
    ports = []
    for row in rows:
        name = row.get("Service")
        require(row.get("Project") == model["name"], "Unexpected Compose project.")
        require(name in services and name not in seen, "Unexpected or duplicate service.")
        seen.add(name)
        require(row.get("State") == "running", "A service is not running.")
        health = row.get("Health")
        require(
            health == "healthy" or (not services[name].get("healthcheck") and health == ""),
            "A service has not passed its health checks.",
        )
        publishers = row.get("Publishers")
        require("Publishers" in row and (publishers is None or isinstance(publishers, list)),
                "Missing port information.")
        for port in publishers or []:
            require(isinstance(port, dict), "Unexpected port information.")
            if port.get("PublishedPort") == 0 and not port.get("URL"):
                continue
            ports.append((name, port.get("URL"), port.get("PublishedPort"),
                          port.get("TargetPort"), port.get("Protocol")))
    require(seen == set(services), "Missing Compose services.")
    require(ports == [("nginx", address, PORT, PORT, "tcp")], "Unexpected published ports or bind address.")


def check_runtime(root, address):
    model = json.loads(run(root, "config", "--format", "json", capture=True))
    rows = service_rows(run(root, "ps", "--all", "--format", "json", capture=True))
    check_services(model, rows, address)


def verify_certificate(conn, root):
    conn.connect()
    expected = ssl.PEM_cert_to_DER_cert((root / "server.crt").read_text())
    require(conn.sock.getpeercert(binary_form=True) == expected, "The proxy is serving a different certificate.")


def check_routing(root, address):
    ctx = ssl.create_default_context(cafile=str(root / "ca.crt"))
    conn = http.client.HTTPSConnection(address, PORT, context=ctx, timeout=6)
    try:
        verify_certificate(conn, root)
        conn.request("GET", "/config.json", headers={"Host": "unlisted.invalid"})
        require(conn.getresponse().status == 421, "The proxy did not reject a foreign Host header.")
    finally:
        conn.close()


def check_front(root, address):
    ctx = ssl.create_default_context(cafile=str(root / "ca.crt"))

    def read(path):
        conn = http.client.HTTPSConnection(address, PORT, context=ctx, timeout=6)
        try:
            verify_certificate(conn, root)
            conn.request("GET", path, headers={"Accept": "application/json"})
            result = conn.getresponse()
            require(result.status == 200, f"Private readiness request failed for {path}.")
            raw = result.read(65537)
            require(len(raw) <= 65536, "Unexpected response size.")
            return json.loads(raw)
        finally:
            conn.close()

    data = read("/config.json")
    require(
        isinstance(data, dict)
        and data.get("ACCOUNTS_URL") == f"https://{address}:{PORT}/_accounts"
        and data.get("COLLABORATOR_URL") == f"wss://{address}:{PORT}/_collaborator",
        "Front advertised a different service address.",
    )
    require(str(data.get("VERSION", "")).lstrip("v").startswith("0.7."), "Unexpected Huly version.")
    # The front can return config while the account service is still starting.
    # Query only this origin. No credentials, redirects, or external provider requests.
    providers = read("/_accounts/providers")
    require(
        isinstance(providers, list) and all(isinstance(entry, dict) for entry in providers),
        "Private account service did not return its provider list.",
    )


def require_local_docker():
    require(not os.getenv("DOCKER_HOST") and not os.getenv("DOCKER_CONTEXT"), "Use a local Docker context.")
    context = json.loads(subprocess.check_output(["docker", "context", "inspect"]))[0]
    require(
        context["Endpoints"]["docker"]["Host"].startswith("unix:///"), "Docker must run on this computer."
    )
    info = json.loads(subprocess.check_output(["docker", "info", "--format", "{{json .}}"]))
    require(
        info["OSType"] == "linux" and info["NCPU"] >= 2 and info["MemTotal"] >= 7500000000,
        "Huly needs a Linux Docker engine with at least two CPUs and 8 GB RAM.",
    )


def main():
    os.umask(0o077)
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("command", choices=("audit", "up", "status", "stop", "check", "renew", "phone"))
    command = cli.parse_args().command
    directory_ok(HOME)
    if command != "check":
        require_local_docker()
    if command == "up" and not HOME.exists():
        address = lan(input("Linux computer's private IPv4 address: ").strip())
        with socket.socket() as probe:
            probe.bind((address, PORT))
        phone = lan(input("Phone's private Wi-Fi IPv4 address: ").strip())
        setup(HOME, address, phone)
    address = validate(HOME)
    if command not in ("stop", "renew"):
        shell(
            [
                "openssl",
                "verify",
                "-CAfile",
                "ca.crt",
                "-purpose",
                "sslserver",
                "-verify_ip",
                address,
                "server.crt",
            ],
            HOME,
        )
    if command == "check":
        print("Private configuration validated. No containers started.")
        return
    if command == "stop":
        run(HOME, "stop")
        return
    if command == "renew":
        renew(HOME, address)
        run(HOME, "up", "-d", "--no-deps", "--force-recreate", "nginx")
    elif command == "phone":
        replace_phone(HOME, address, lan(input("New phone Wi-Fi IPv4 address: ").strip()))
        run(HOME, "up", "-d", "--no-deps", "--force-recreate", "nginx")
    elif command == "up":
        run(HOME, "up", "-d", "--wait", "--wait-timeout", "420")
    elif command == "status":
        run(HOME, "ps")
    deadline = time.monotonic() + (300 if command == "up" else 0 if command in ("status", "audit") else 30)
    while True:
        try:
            check_runtime(HOME, address)
            check_routing(HOME, address)
            check_front(HOME, address)
            break
        except (OSError, ValueError, KeyError, http.client.HTTPException):
            if time.monotonic() >= deadline:
                raise SystemExit(
                    "Service, port or HTTPS verification failed. Keep your data. Check Docker Compose status and logs locally."
                )
            time.sleep(5)
    if command == "audit":
        print("Services, ports, TLS, routing, discovery and account checks passed.")
        return
    print(
        "HTTPS discovery and account service checks passed. Compare both values on the phone before accepting."
    )
    print(*(HOME / PAIR).read_text().splitlines()[1:3], sep="\n")
    print("Transfer only this connection file privately to the phone:", HOME / PAIR)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, subprocess.CalledProcessError) as error:
        sys.exit(f"Private server setup stopped. {error}")
