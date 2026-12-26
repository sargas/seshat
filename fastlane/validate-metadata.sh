#!/usr/bin/env bash
set -euo pipefail

export LC_ALL=C.UTF-8

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
METADATA_ROOT="${1:-${SCRIPT_DIR}/metadata/android}"

readonly MAX_TITLE_CHARS=30
readonly MAX_SHORT_DESC_CHARS=80
readonly MAX_FULL_DESC_CHARS=4000
readonly MAX_ICON_BYTES=1048576
readonly MAX_FEATURE_GRAPHIC_BYTES=15728640

errors=0

fail() {
  echo "::error::$*" >&2
  errors=$((errors + 1))
}

require_cmd() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "::error::Required command not found: $1" >&2
    exit 1
  fi
}

validate_text_file() {
  local locale="$1"
  local filename="$2"
  local max_chars="$3"
  local single_line="$4"
  local file_path="${METADATA_ROOT}/${locale}/${filename}"

  if [ ! -f "$file_path" ]; then
    fail "${locale}/${filename}: required file is missing"
    return
  fi

  if ! iconv -f UTF-8 -t UTF-8 "$file_path" >/dev/null 2>&1; then
    fail "${locale}/${filename}: file is not valid UTF-8"
    return
  fi

  if LC_ALL=C grep -q $'\r' "$file_path"; then
    fail "${locale}/${filename}: file contains CR (CRLF) line endings; use LF only"
    return
  fi

  local raw=""
  IFS= read -r -d '' raw < "$file_path" || true
  local content="${raw%$'\n'}"

  if [ -z "${content//[[:space:]]/}" ]; then
    fail "${locale}/${filename}: file must not be empty or whitespace-only"
    return
  fi

  if [ "$single_line" = "true" ]; then
    if [[ "$content" == *$'\n'* ]]; then
      fail "${locale}/${filename}: must be a single line with at most one trailing newline"
      return
    fi
    if [[ "$content" =~ ^[[:space:]] || "$content" =~ [[:space:]]$ ]]; then
      fail "${locale}/${filename}: must not have leading or trailing whitespace"
      return
    fi
  fi

  local char_count="${#content}"
  if [ "$char_count" -gt "$max_chars" ]; then
    fail "${locale}/${filename}: length ${char_count} exceeds Google Play limit of ${max_chars} characters"
    return
  fi

  if [ "$filename" = "full_description.txt" ]; then
    if grep -Fq '**' "$file_path" || grep -Eq '\]\(https?://' "$file_path" || grep -Eq '^#{1,6}[[:space:]]' "$file_path"; then
      fail "${locale}/${filename}: contains raw Markdown syntax; use plain text for Google Play"
      return
    fi
    if [ "$locale" = "en-US" ]; then
      if ! grep -Fqi 'Bullet Journal®' "$file_path" || ! grep -Fqi 'not affiliated with or endorsed by Bullet Journal®' "$file_path"; then
        fail "${locale}/${filename}: missing required Bullet Journal® independence disclaimer"
        return
      fi
    fi
  fi

  echo "  OK  ${locale}/${filename} (${char_count}/${max_chars} chars)"
}

validate_icon() {
  local locale="$1"
  local icon_path="${METADATA_ROOT}/${locale}/images/icon.png"

  if [ ! -f "$icon_path" ]; then
    fail "${locale}/images/icon.png: required 512x512 app icon is missing"
    return
  fi

  local byte_size
  byte_size="$(wc -c < "$icon_path" | tr -d '[:space:]')"
  if [ "$byte_size" -eq 0 ] || [ "$byte_size" -gt "$MAX_ICON_BYTES" ]; then
    fail "${locale}/images/icon.png: size ${byte_size} bytes must be between 1 and ${MAX_ICON_BYTES} bytes (1 MiB)"
    return
  fi

  local identify_out
  if ! identify_out="$(identify -regard-warnings -format '%m %w %h %z\n' "$icon_path" 2>&1)"; then
    fail "${locale}/images/icon.png: ImageMagick failed to decode PNG (${identify_out})"
    return
  fi

  local frame_count
  frame_count="$(printf '%s\n' "$identify_out" | wc -l | tr -d '[:space:]')"
  if [ "$frame_count" -ne 1 ] || [ "$identify_out" != "PNG 512 512 8" ]; then
    fail "${locale}/images/icon.png: expected single-frame 'PNG 512 512 8', got '${identify_out}'"
    return
  fi

  local color_type
  color_type="$(od -An -tx1 -j 25 -N 1 "$icon_path" | tr -d '[:space:]')"
  if [ "$color_type" != "06" ]; then
    fail "${locale}/images/icon.png: expected 32-bit RGBA PNG (IHDR color type 06), got '${color_type}'"
    return
  fi

  echo "  OK  ${locale}/images/icon.png (PNG 512x512 32-bit RGBA, ${byte_size} bytes)"
}

validate_optional_feature_graphic() {
  local locale="$1"
  local fg_path="${METADATA_ROOT}/${locale}/images/featureGraphic.png"

  if [ ! -f "$fg_path" ]; then
    return
  fi

  local byte_size
  byte_size="$(wc -c < "$fg_path" | tr -d '[:space:]')"
  if [ "$byte_size" -eq 0 ] || [ "$byte_size" -gt "$MAX_FEATURE_GRAPHIC_BYTES" ]; then
    fail "${locale}/images/featureGraphic.png: size ${byte_size} bytes exceeds 15 MiB limit"
    return
  fi

  local identify_out
  if ! identify_out="$(identify -regard-warnings -format '%m %w %h %z\n' "$fg_path" 2>&1)"; then
    fail "${locale}/images/featureGraphic.png: ImageMagick failed to decode PNG (${identify_out})"
    return
  fi

  local frame_count
  frame_count="$(printf '%s\n' "$identify_out" | wc -l | tr -d '[:space:]')"
  if [ "$frame_count" -ne 1 ] || [ "$identify_out" != "PNG 1024 500 8" ]; then
    fail "${locale}/images/featureGraphic.png: expected single-frame 'PNG 1024 500 8', got '${identify_out}'"
    return
  fi

  echo "  OK  ${locale}/images/featureGraphic.png (PNG 1024x500, ${byte_size} bytes)"
}

main() {
  require_cmd identify
  require_cmd iconv
  require_cmd od

  if [ ! -d "$METADATA_ROOT" ]; then
    echo "::error::Metadata root directory not found: ${METADATA_ROOT}" >&2
    exit 1
  fi

  if [ ! -d "${METADATA_ROOT}/en-US" ]; then
    fail "Required default locale directory missing: ${METADATA_ROOT}/en-US"
  fi

  local found_locales=0
  shopt -s nullglob
  for locale_dir in "${METADATA_ROOT}"/*; do
    [ -d "$locale_dir" ] || continue
    found_locales=$((found_locales + 1))
    local locale
    locale="$(basename "$locale_dir")"
    echo "Validating Google Play metadata locale: ${locale}"
    validate_text_file "$locale" "title.txt" "$MAX_TITLE_CHARS" "true"
    validate_text_file "$locale" "short_description.txt" "$MAX_SHORT_DESC_CHARS" "true"
    validate_text_file "$locale" "full_description.txt" "$MAX_FULL_DESC_CHARS" "false"
    validate_icon "$locale"
    validate_optional_feature_graphic "$locale"
  done
  shopt -u nullglob

  if [ "$found_locales" -eq 0 ]; then
    fail "No locale directories found under ${METADATA_ROOT}"
  fi

  if [ "$errors" -gt 0 ]; then
    echo "Metadata validation failed with ${errors} error(s)." >&2
    exit 1
  fi

  echo "Google Play metadata validation passed (${found_locales} locale(s))."
}

main "$@"
