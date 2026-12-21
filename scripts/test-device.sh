#!/bin/bash
set -eu
exec python3 "$(dirname "$0")/launcher_device.py" test-device "$@"
