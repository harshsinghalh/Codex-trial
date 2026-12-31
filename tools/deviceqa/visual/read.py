"""Decode PNG screenshots sent by the isolated debug companion."""
import base64
from pathlib import Path
import sys

dst = Path(sys.argv[1])
captures = {k: bytearray() for k in ("liquid", "opaque", "season")}
saved = set()
ok = False
for line in sys.stdin:
    line = line.strip()
    if line.startswith("INSTRUMENTATION_STATUS: png="):
        name, content = line.split("=", 1)[1].split(" ", 1)
        captures[name].extend(base64.b64decode(content, validate=True))
        continue
    if line.startswith("INSTRUMENTATION_STATUS: saved="):
        name = line.split("=", 1)[1]
        data = captures[name]
        if not data.startswith(b"\x89PNG\r\n\x1a\n") or data[-8:] != b"IEND\xaeB\x60\x82":
            raise ValueError("Incomplete screenshot")
        (dst / (name + ".png")).write_bytes(data)
        saved.add(name)
    if line == "INSTRUMENTATION_RESULT: result=PASS debug previews":
        ok = True
    if line and not line.startswith("INSTRUMENTATION_STATUS_CODE:"):
        print(line)
if not ok or saved != set(captures):
    sys.exit(1)
