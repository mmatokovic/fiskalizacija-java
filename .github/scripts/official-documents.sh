#!/usr/bin/env bash
# Changes require review. Never update trust anchors automatically.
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

b2c=$BASE/gotovinski-racuni/tehnicki-podaci/o
curl -fsSL "$b2c/tehnicki-podaci" -o "$tmp/technical"
curl -fsSL "$b2c/certifikati-za-preuzimanje" -o "$tmp/certificates"

check_latest() {
  local url
  url=$(grep -Eo 'https://porezna-uprava\.gov\.hr/UserDocsImages/Fiskalizacija/[^"<> ]+' "$tmp/$1" |
    grep -iE "/$2" | sed -n '1p') || true
  if [[ -z "$url" ]] || ! curl -fsSL "$url" -o "$tmp/latest" ||
      ! echo "$3  $tmp/latest" | sha256sum -c --status; then
    echo "::error::Review B2C $2 on $b2c ($url)"
    fail=1
  fi
}

# Technical specification v2.7 and WSDL v1.10
check_latest technical 'Fiskalizacija.*specifikacija.*korisnike.*\.pdf$' 634ef792c5a01814f20666a324d5965a8c4057c4c016e4644a194af0d86718d5
check_latest technical 'Fiskalizacija-WSDL-EDUC.*\.zip$' 1b6faf82f70defedf82f962a2182dc0a9427935c6a819e8695be041f4df2abeb
check_latest technical 'Fiskalizacija-WSDL-PROD.*\.zip$' 5552464d9128dccfe33efd9961ffd001a98ed0e8a268e1737ff0eb64d9a0f401
check_latest certificates 'fiskalcis.*\.zip$' 94b736d5986c0d12f8e8dc431f5dad5837b1adeddfa89eafeb4744cbfe9a1429
check_latest certificates 'cis\.porezna-uprava\.hr.*\.zip$' b4eaf67c111744f4add268dbee484240e864a249b44a29103a19b4d9b27568a3
exit $fail
