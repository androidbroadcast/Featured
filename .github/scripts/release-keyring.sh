#!/usr/bin/env bash
# Export a public verification key from the configured signer. Never store the secret in the stage.
set -euo pipefail
export GNUPGHOME
GNUPGHOME=$(mktemp -d)
trap 'gpgconf --kill gpg-agent || true; rm -rf "$GNUPGHOME"' EXIT
[[ -n "$SIGNING_KEY_ID" && -n "$SIGNING_KEY" ]]
# Gradle's in-memory signer accepts an armored key or the base64 body alone.
python3 -B - <<'PY' | gpg --batch --no-tty --import
import base64
import os
import sys
text = os.environ["SIGNING_KEY"].replace("\\n", "\n").strip()
if text.startswith("-----BEGIN PGP PRIVATE KEY BLOCK-----"):
    sys.stdout.buffer.write(text.encode("ascii") + b"\n")
else:
    sys.stdout.buffer.write(base64.b64decode("".join(text.split()), validate=True))
PY
unset SIGNING_KEY
gpg --batch --export "$SIGNING_KEY_ID" > "$1"
test -s "$1"
