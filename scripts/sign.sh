#!/usr/bin/env bash
# Requires the verified release files. Keep the signer separate from portal credentials.
set -euo pipefail
umask 077
: "${GPG_PRIVATE_KEY:?}" "${GPG_PASSPHRASE:?}" "${GPG_FINGERPRINT:?}"
[[ $GPG_FINGERPRINT =~ ^[0-9A-F]{40}$ ]]
secret=$GPG_PRIVATE_KEY
phrase=$GPG_PASSPHRASE
unset GPG_PRIVATE_KEY GPG_PASSPHRASE
export GNUPGHOME
GNUPGHOME=$(mktemp -d)
trap 'gpgconf --kill gpg-agent || true; rm -rf -- "$GNUPGHOME"' EXIT
(cd verified && sha256sum -c ../scripts/SHA256SUMS)
printf '%s\n' "$secret" | gpg --batch --import
unset secret
# Verify signatures in a separate keyring against the public key distributed to Central.
public="$GNUPGHOME/public"
mkdir "$public"
gpg --homedir "$public" --batch --import public.asc
for suffix in .jar -sources.jar -javadoc.jar .pom; do
  file=verified/edifact-compare-0.1.0$suffix
  printf '%s\n' "$phrase" | gpg --batch --pinentry-mode loopback --passphrase-fd 0 \
    --local-user "$GPG_FINGERPRINT" --armor --detach-sign "$file"
  gpg --homedir "$public" --batch --status-fd 1 --verify "$file.asc" "$file" > "$GNUPGHOME/status"
  grep -Eq "^\\[GNUPG:\\] VALIDSIG .* $GPG_FINGERPRINT$" "$GNUPGHOME/status"
  if grep -Eq 'EXPKEYSIG|EXPSIG|REVKEYSIG|BADSIG' "$GNUPGHOME/status"; then exit 1; fi
done
