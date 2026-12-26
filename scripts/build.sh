#!/usr/bin/env bash
set -euo pipefail
case "${1:?JDK 17 or 21}" in
  17) image=maven@sha256:1a352420f7aba21f5ad08df31bab55f74c013fb491f1ae8ab1dd7ff9ed698584 ;;
  21) image=maven@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 ;;
  *) exit 2 ;;
esac
docker run --rm --user "$(id -u):$(id -g)" -e MAVEN_CONFIG=/tmp/m2 -e MAVEN_OPTS=-Duser.home=/tmp \
  -v "$PWD:/work" -w /work "$image" mvn -B -ntp -V clean verify
if [[ $1 == 17 ]]; then
  cp pom.xml target/edifact-compare-0.1.0.pom
  (cd target && sha256sum --check ../scripts/SHA256SUMS)
fi
