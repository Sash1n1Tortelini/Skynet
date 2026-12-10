#!/usr/bin/env bash
# Skynet's signature check, tested by --self-test on every CI run.
#
#   apksigner verify --print-certs app.apk | cert.sh check EXPECTED_SHA256
#   cert.sh --self-test
#
# Passes only when apksigner printed at least one "certificate SHA-256 digest" and every one of them (v1, v2, v3
# signers alike) is EXPECTED_SHA256. Case and colons in EXPECTED_SHA256 do not matter.
set -euo pipefail

normal() { tr -d ': \r\n' | tr 'A-F' 'a-f'; }

check() {
  local expected digests
  expected=$(printf '%s' "$1" | normal)
  if ! [[ "$expected" =~ ^[0-9a-f]{64}$ ]]; then
    echo "error: the expected certificate SHA-256 is not 64 hex digits (SKYNET_CERT_SHA256)" >&2
    return 1
  fi
  # The digest is the line's last word, whatever apksigner calls the signer before it.
  digests=$(grep -i "certificate SHA-256 digest:" | awk '{print $NF}' | tr 'A-F' 'a-f' | sort -u || true)
  if [ -z "$digests" ]; then
    echo "error: apksigner printed no certificate SHA-256 digest: the APK is not signed" >&2
    return 1
  fi
  if [ "$digests" != "$expected" ]; then
    echo "error: the APK is signed with $(echo "$digests" | paste -sd, -), not the Skynet key $expected" >&2
    return 1
  fi
  echo "signature: the Skynet key $expected"
}

self_test() {
  local key=9e77fb0144a156948b84eeadec2761c0a87faa1bbb56b8bab3cfeaede63e599e other=1111111111111111111111111111111111111111111111111111111111111111
  local colons
  colons=$(echo "$key" | tr 'a-f' 'A-F' | sed 's/../&:/g; s/:$//')
  local failed=0
  expect() { local name="$1" want="$2" input="$3" exp="$4" got; if printf '%s\n' "$input" | check "$exp" >/dev/null 2>&1; then got=pass; else got=fail; fi; if [ "$got" != "$want" ]; then echo "FAIL $name: got $got, want $want"; failed=1; fi; }
  expect "v2 signer line" pass "Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
V2 Signer: certificate DN: CN=Skynet
V2 Signer: certificate SHA-256 digest: $key
V2 Signer: certificate SHA-1 digest: 0123" "$key"
  expect "numbered signer line" pass "Signer #1 certificate DN: CN=Skynet
Signer #1 certificate SHA-256 digest: $key" "$key"
  expect "v2 and v3 lines, same key" pass "V2 Signer: certificate SHA-256 digest: $key
V3 Signer: certificate SHA-256 digest: $key" "$key"
  expect "expected with colons, upper case" pass "Signer #1 certificate SHA-256 digest: $key" "$colons"
  expect "another key" fail "Signer #1 certificate SHA-256 digest: $other" "$key"
  expect "one signer of two is another key" fail "V2 Signer: certificate SHA-256 digest: $key
V3 Signer: certificate SHA-256 digest: $other" "$key"
  expect "unsigned" fail "DOES NOT VERIFY
ERROR: Missing META-INF/MANIFEST.MF" "$key"
  expect "no expected key" fail "Signer #1 certificate SHA-256 digest: $key" ""
  expect "expected key too short" fail "Signer #1 certificate SHA-256 digest: $key" "9e77fb01"
  if [ "$failed" = 0 ]; then echo "cert.sh: all self-tests passed"; fi
  return $failed
}

case "${1:-}" in
  check) check "${2:-}" ;;
  --self-test) self_test ;;
  *) echo "usage: apksigner verify --print-certs APK | cert.sh check SHA256 | cert.sh --self-test" >&2; exit 64 ;;
esac
