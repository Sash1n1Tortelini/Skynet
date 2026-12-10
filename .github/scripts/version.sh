#!/usr/bin/env bash
# Skynet's version rules, in one place, tested by --self-test on every CI run.
#
#   version.sh code 1.2.3           -> 1020399   (Android versionCode)
#   version.sh code 1.2.3-beta.4    -> 1020304
#   version.sh newer 1.0.0 1.0.0-beta.1  -> exit 0 when the first is strictly newer, 1 otherwise
#   version.sh --self-test
#
# Versions are X.Y.Z (a release) or X.Y.Z-beta.N (a test build before X.Y.Z), with Y and Z under 100, N 1 to 98
# and X under 2000. versionCode = X*1000000 + Y*10000 + Z*100 + (N for a beta, 99 for the release), so every beta
# of X.Y.Z installs over the one before, X.Y.Z installs over all its betas, and nothing older ever installs over
# something newer.
set -euo pipefail

code() {
  local v="$1"
  if [[ "$v" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)(-beta\.([0-9]+))?$ ]]; then
    local x=$((10#${BASH_REMATCH[1]})) y=$((10#${BASH_REMATCH[2]})) z=$((10#${BASH_REMATCH[3]})) n=99
    if [ -n "${BASH_REMATCH[4]}" ]; then n=$((10#${BASH_REMATCH[5]})); fi
    if (( x >= 2000 || y > 99 || z > 99 || n < 1 || n > 99 )) || { [ -n "${BASH_REMATCH[4]}" ] && (( n > 98 )); }; then
      echo "error: '$v' is out of range (X < 2000, Y and Z under 100, beta 1 to 98)" >&2
      return 1
    fi
    echo $(( x * 1000000 + y * 10000 + z * 100 + n ))
  else
    echo "error: '$v' is not a version like 1.2.3 or 1.2.3-beta.4" >&2
    return 1
  fi
}

newer() {
  local a b
  a=$(code "$1") && b=$(code "$2") || return 2
  (( a > b ))
}

self_test() {
  local failed=0
  expect_code() { local got; got=$(code "$1" 2>/dev/null) || got="error"; if [ "$got" != "$2" ]; then echo "FAIL code $1: got $got, want $2"; failed=1; fi; }
  expect_newer() { if newer "$1" "$2" 2>/dev/null; then r=yes; else r=no; fi; if [ "$r" != "$3" ]; then echo "FAIL newer $1 $2: got $r, want $3"; failed=1; fi; }
  expect_code 1.0.0 1000099
  expect_code 1.0.0-beta.1 1000001
  expect_code 1.2.3 1020399
  expect_code 1.2.3-beta.4 1020304
  expect_code 0.9.99 99999
  expect_code 1999.99.99 1999999999
  expect_code 1.0 error
  expect_code 1.0.0-rc.1 error
  expect_code 1.0.0-beta.0 error
  expect_code 1.0.0-beta.99 error
  expect_code 1.100.0 error
  expect_code 2000.0.0 error
  expect_code v1.0.0 error
  expect_newer 1.0.0 1.0.0-beta.1 yes
  expect_newer 1.0.0-beta.2 1.0.0-beta.1 yes
  expect_newer 1.0.0-beta.1 1.0.0 no
  expect_newer 1.0.1-beta.1 1.0.0 yes
  expect_newer 1.0.0 1.0.0 no
  expect_newer 1.10.0 1.9.0 yes
  expect_newer 2.0.0 1.99.99 yes
  if [ "$failed" = 0 ]; then echo "version.sh: all self-tests passed"; fi
  return $failed
}

case "${1:-}" in
  code) code "$2" ;;
  newer) newer "$2" "$3" ;;
  --self-test) self_test ;;
  *) echo "usage: version.sh code VERSION | newer A B | --self-test" >&2; exit 64 ;;
esac
