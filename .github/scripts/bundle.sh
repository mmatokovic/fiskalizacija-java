#!/usr/bin/env bash
set -euo pipefail

export GNUPGHOME
GNUPGHOME=$(mktemp -d)
trap 'gpgconf --kill gpg-agent; rm -rf "$GNUPGHOME"' EXIT

if [[ ${1:-} == --dry-run ]]; then
  export MAVEN_GPG_PASSPHRASE=throwaway
  gpg --batch --pinentry-mode loopback --passphrase "$MAVEN_GPG_PASSPHRASE" \
    --quick-generate-key 'CI <dry-run@example.invalid>' rsa2048 sign 1d
  MAVEN_GPG_KEY=$(gpg --batch --pinentry-mode loopback --passphrase "$MAVEN_GPG_PASSPHRASE" \
    --armor --export-secret-keys)
  export MAVEN_GPG_KEY
else
  gpg --batch --pinentry-mode loopback --passphrase-fd 3 --import \
    3<<< "$MAVEN_GPG_PASSPHRASE" <<< "${MAVEN_GPG_KEY:?Missing signing key}"
fi

./mvnw -B -ntp -Prelease -Drevision="${VERSION:?}" -DskipUpload=true -DskipTests clean deploy
python3 .github/scripts/release.py bundle
