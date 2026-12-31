#!/usr/bin/env python3
"""Write a publishable client profile outside the source tree."""
import getpass
import json
import os
from pathlib import Path
import re

def main():
    root = Path(__file__).resolve().parents[1]
    out = Path.home().resolve() / "OpenWorkspace-Personal.json"
    if out.is_relative_to(root):
        raise SystemExit("Choose a home directory outside the project.")
    url = input("Supabase project URL: ").strip().rstrip("/")
    if not re.fullmatch(r"https://[a-z0-9]{20}\.supabase\.co", url):
        raise SystemExit("Use the standard HTTPS project URL.")
    key = getpass.getpass("Publishable key: ").strip()
    if not re.fullmatch(r"sb_publishable_[a-zA-Z0-9_-]{24,160}", key):
        raise SystemExit("Use a publishable client key only.")
    profile = {"format":"openworkspace-personal-v1", "url":url, "key":key}
    with os.fdopen(os.open(out, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as f:
        json.dump(profile, f)
    print("Created", out)

if __name__ == "__main__":
    main()
