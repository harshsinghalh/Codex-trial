#!/usr/bin/env bash
set -euo pipefail
# Use only with the test APK on a dedicated disposable emulator.
flow=${1:-start}
out=${2:-android-run}
pkg=io.openworkspace.android.debug
mkdir -p "$out"
adb reverse tcp:4999 tcp:4999
runner=$pkg.test/io.openworkspace.android.Journeys
if [[ $flow == signed ]]; then
    : "${FIXTURE:?Set FIXTURE to the private directory of a running synthetic server}"
    test -f "$FIXTURE/caller.json"
    test ! -f "$FIXTURE/callback.tmp"
    test ! -f "$FIXTURE/fixture.in"
    umask 077
    (
        trap 'rm -f "$FIXTURE/android.tmp"' EXIT
        for i in $(seq 1 150); do
            if adb exec-out run-as "$pkg" cat files/authorize.link >"$FIXTURE/android.tmp" 2>/dev/null &&
                grep -q '^http://127.0.0.1:4999/workspace-api/oauth/authorize?' "$FIXTURE/android.tmp"; then
                adb shell -n run-as "$pkg" rm files/authorize.link
                mv "$FIXTURE/android.tmp" "$FIXTURE/fixture.in"
                for j in $(seq 1 100); do
                    if test -f "$FIXTURE/callback.tmp"; then
                        adb shell -T "run-as $pkg sh -c 'cat >files/return.tmp && mv files/return.tmp files/return.link'" <"$FIXTURE/callback.tmp"
                        rm "$FIXTURE/callback.tmp"
                        exit 0
                    fi
                    sleep 1
                done
                exit 1
            fi
            sleep 1
        done
        exit 1
    ) &
    helper=$!
    trap 'kill "$helper" 2>/dev/null || true' EXIT
fi
adb shell -n am instrument -w -e flow "$flow" "$runner" | tee "$out/$flow.log"
if [[ $flow == signed ]]; then wait "$helper"; trap - EXIT; fi
while read -r name; do
    adb exec-out run-as "$pkg" cat "files/$name.png" >"$out/$name.png"
    test -s "$out/$name.png"
done < <(sed -n 's/^.*step=Captured \([a-z-]*\).*$/\1/p' "$out/$flow.log")
grep -q 'result=PASS' "$out/$flow.log"
