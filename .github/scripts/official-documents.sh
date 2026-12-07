#!/usr/bin/env bash
# Fails when Porezna uprava publishes Fiskalizacija 2.0 schemas or a technical specification other than those
# this library follows.
set -euo pipefail

BASE=https://porezna.gov.hr/fiskalizacija
PAGE=$BASE/bezgotovinski-racuni/fiskalizacija-bezgotovinskih-racuna
XSD=fiskalizacija-core/src/main/resources/io/github/mmatokovic/fiskalizacija/internal/xml/xsd
# Tehnička specifikacija Fiskalizacija eRačuna i eIzvještavanje v1.17 (25. 11. 2026.)
SPEC_SHA256=184fb6f30567dd443312e4cd526a63a33762d433d642ecc0f9fe8a76d1422667

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
fail=0
schemas=0
specs=0

curl -fsSL "$PAGE" -o "$tmp/page.html"
for id in $(grep -oE 'api/dokumenti/[0-9]+' "$tmp/page.html" | grep -oE '[0-9]+$' | sort -un); do
  file=$tmp/$id
  url=$BASE/api/dokumenti/$id
  name=$(curl -fsSL -D - -o "$file" "$url" | grep -io 'filename="[^"]*"' | cut -d'"' -f2 || true)
  case "$name" in
    eFiskalizacijaSchema.zip | eIzvjestavanjeSchema.zip)
      schemas=$((schemas + 1))
      unzip -q "$file" -d "$file.d"
      while IFS= read -r xsd; do
        repo=$XSD/$(basename "$xsd")
        if [ ! -f "$repo" ]; then
          echo "::error::$url contains $(basename "$xsd"), which is not in $XSD"
          fail=1
        elif ! diff -u <(tr -d '\r' < "$repo") <(tr -d '\r' < "$xsd"); then
          echo "::error::$(basename "$xsd") in $url differs from $repo"
          fail=1
        fi
      done < <(find "$file.d" -name '*.xsd')
      ;;
    tehnicka-specifikacija-fiskalizacija-*)
      specs=$((specs + 1))
      if [ "$(sha256sum < "$file" | cut -d' ' -f1)" != "$SPEC_SHA256" ]; then
        echo "::error::New technical specification at $url: review its change history, then update SPEC_SHA256 in $0"
        fail=1
      fi
      ;;
  esac
done

if [ "$schemas" -ne 2 ] || [ "$specs" -ne 1 ]; then
  echo "::error::Expected 2 schema archives and 1 specification on $PAGE, found $schemas and $specs"
  fail=1
fi
exit $fail
