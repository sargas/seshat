#!/usr/bin/env bash
set -euo pipefail

export LC_ALL=C.UTF-8

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VALIDATOR="${SCRIPT_DIR}/validate-metadata.sh"

IM_CREATE="$(command -v magick || command -v convert || true)"
if [ -z "$IM_CREATE" ]; then
  echo "ImageMagick (magick or convert) is required to run validator tests." >&2
  exit 1
fi

TMP_ROOT="$(mktemp -d)"
trap 'rm -rf "$TMP_ROOT"' EXIT

passed=0
failed=0

make_valid_fixture() {
  local dir="$1"
  mkdir -p "${dir}/en-US/images"
  printf 'Seshat — Rolling Journal\n' > "${dir}/en-US/title.txt"
  printf 'Calm, offline-first rolling monthly journal with guilt-free daily reflection.\n' > "${dir}/en-US/short_description.txt"
  cat > "${dir}/en-US/full_description.txt" <<'TXT'
Seshat is a calm rolling monthly journal for Android.

INSPIRED BY BULLET JOURNAL®
Seshat is an independent project inspired by Bullet Journal® and is not affiliated with or endorsed by Bullet Journal®.
TXT
  "$IM_CREATE" -size 512x512 xc:'#2C323B' "PNG32:${dir}/en-US/images/icon.png"
}

assert_pass() {
  local name="$1"
  local target="$2"
  local out
  if out="$(bash "$VALIDATOR" "$target" 2>&1)"; then
    echo "PASS: ${name}"
    passed=$((passed + 1))
  else
    echo "FAIL: ${name} (expected success, got failure)" >&2
    printf '%s\n' "$out" >&2
    failed=$((failed + 1))
  fi
}

assert_fail() {
  local name="$1"
  local target="$2"
  local expected_pattern="$3"
  local out
  if out="$(bash "$VALIDATOR" "$target" 2>&1)"; then
    echo "FAIL: ${name} (expected failure matching '${expected_pattern}', got success)" >&2
    failed=$((failed + 1))
  elif printf '%s\n' "$out" | grep -Fq "$expected_pattern"; then
    echo "PASS: ${name}"
    passed=$((passed + 1))
  else
    echo "FAIL: ${name} (failed, but output did not contain '${expected_pattern}')" >&2
    printf '%s\n' "$out" >&2
    failed=$((failed + 1))
  fi
}

# 1. Valid synthetic fixture
fx="${TMP_ROOT}/valid"
make_valid_fixture "$fx"
assert_pass "valid fixture passes" "$fx"

# 2. Missing en-US locale
fx="${TMP_ROOT}/missing-locale"
mkdir -p "$fx"
assert_fail "missing en-US locale fails" "$fx" "Required default locale directory missing"

# 3. Missing required title.txt
fx="${TMP_ROOT}/missing-title"
make_valid_fixture "$fx"
rm -f "${fx}/en-US/title.txt"
assert_fail "missing title.txt fails" "$fx" "en-US/title.txt: required file is missing"

# 4. Title exceeding 30 characters
fx="${TMP_ROOT}/long-title"
make_valid_fixture "$fx"
printf '1234567890123456789012345678901\n' > "${fx}/en-US/title.txt"
assert_fail "title > 30 chars fails" "$fx" "exceeds Google Play limit of 30"

# 5. Multiline title
fx="${TMP_ROOT}/multiline-title"
make_valid_fixture "$fx"
printf 'Seshat\nJournal\n' > "${fx}/en-US/title.txt"
assert_fail "multiline title fails" "$fx" "must be a single line"

# 6. Short description exceeding 80 characters
fx="${TMP_ROOT}/long-short"
make_valid_fixture "$fx"
printf '123456789012345678901234567890123456789012345678901234567890123456789012345678901\n' > "${fx}/en-US/short_description.txt"
assert_fail "short_description > 80 chars fails" "$fx" "exceeds Google Play limit of 80"

# 7. CRLF line endings
fx="${TMP_ROOT}/crlf"
make_valid_fixture "$fx"
printf 'Seshat\r\n' > "${fx}/en-US/title.txt"
assert_fail "CRLF line endings fail" "$fx" "CRLF"

# 8. Full description exceeding 4,000 characters
fx="${TMP_ROOT}/long-full"
make_valid_fixture "$fx"
printf -v long_body '%*s' 4001 ''
printf '%s\n' "${long_body// /a}" > "${fx}/en-US/full_description.txt"
assert_fail "full_description > 4000 chars fails" "$fx" "exceeds Google Play limit of 4000"

# 9. Full description containing raw Markdown
fx="${TMP_ROOT}/markdown-full"
make_valid_fixture "$fx"
cat > "${fx}/en-US/full_description.txt" <<'TXT'
**Seshat** is a calm journal.

Not affiliated with or endorsed by Bullet Journal®.
TXT
assert_fail "raw Markdown in full_description fails" "$fx" "raw Markdown syntax"

# 10. Full description missing Bullet Journal disclaimer
fx="${TMP_ROOT}/missing-disclaimer"
make_valid_fixture "$fx"
printf 'Seshat is a calm rolling monthly journal for Android.\n' > "${fx}/en-US/full_description.txt"
assert_fail "missing Bullet Journal disclaimer fails" "$fx" "missing required Bullet Journal® independence disclaimer"

# 11. Corrupt icon.png
fx="${TMP_ROOT}/corrupt-icon"
make_valid_fixture "$fx"
printf 'not a real png' > "${fx}/en-US/images/icon.png"
assert_fail "corrupt icon.png fails" "$fx" "ImageMagick failed to decode PNG"

# 12. Wrong icon dimensions
fx="${TMP_ROOT}/wrong-size-icon"
make_valid_fixture "$fx"
"$IM_CREATE" -size 256x256 xc:'#2C323B' "PNG32:${fx}/en-US/images/icon.png"
assert_fail "256x256 icon.png fails" "$fx" "expected single-frame 'PNG 512 512 8'"

# 13. Non-RGBA 24-bit RGB icon (color type 02 instead of 06)
fx="${TMP_ROOT}/rgb-icon"
make_valid_fixture "$fx"
"$IM_CREATE" -size 512x512 xc:'#2C323B' "PNG24:${fx}/en-US/images/icon.png"
assert_fail "24-bit RGB icon.png fails" "$fx" "expected 32-bit RGBA PNG (IHDR color type 06)"

# 14. Oversized icon.png (> 1 MiB)
fx="${TMP_ROOT}/oversized-icon"
make_valid_fixture "$fx"
dd if=/dev/zero bs=1048577 count=1 status=none >> "${fx}/en-US/images/icon.png"
assert_fail "oversized icon.png (> 1 MiB) fails" "$fx" "must be between 1 and 1048576 bytes"

# 15. Optional valid featureGraphic.png passes when present
fx="${TMP_ROOT}/with-feature-graphic"
make_valid_fixture "$fx"
"$IM_CREATE" -size 1024x500 xc:'#2C323B' "PNG32:${fx}/en-US/images/featureGraphic.png"
assert_pass "optional valid 1024x500 featureGraphic.png passes" "$fx"

# 16. Optional invalid featureGraphic.png fails when present
fx="${TMP_ROOT}/bad-feature-graphic"
make_valid_fixture "$fx"
"$IM_CREATE" -size 800x400 xc:'#2C323B' "PNG32:${fx}/en-US/images/featureGraphic.png"
assert_fail "invalid featureGraphic.png dimensions fail" "$fx" "expected single-frame 'PNG 1024 500 8'"

# 17. Actual repository metadata passes end-to-end
assert_pass "repository fastlane/metadata/android passes" "${SCRIPT_DIR}/metadata/android"

echo ""
echo "Validator tests complete: ${passed} passed, ${failed} failed."
[ "$failed" -eq 0 ]
