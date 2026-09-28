#!/bin/sh
set -e
cd "$(dirname "$0")/.."
python3 validation/validate-project.py
sh validation/test-safety-policies.sh
sh validation/check-beacon-mode.sh
sh validation/check-ble-idle-resilience.sh
echo "OK: regresiones estructurales y políticas críticas verificadas"
