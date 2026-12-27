#!/usr/bin/env bash
set -euo pipefail
tag=v0.1.0
repo="repos/$GITHUB_REPOSITORY"
test "$GITHUB_REPOSITORY" = DASTA-GmbH/edifact-compare-java
test "$GITHUB_REF" = refs/heads/main
test "$GITHUB_EVENT_NAME" = workflow_dispatch
test "$GITHUB_RUN_ATTEMPT" = 1
test "$APPROVED_SHA" = "$GITHUB_SHA"
test "$CONFIRM" = "de.dasta-gmbh:edifact-compare:0.1.0"
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
test "$(gh api "$repo/git/ref/heads/main" --jq .object.sha)" = "$GITHUB_SHA"
release_sha=$GITHUB_SHA
if [[ $1 == github ]]; then
  test "$(gh api "$repo/git/matching-refs/tags/$tag" --jq length)" = 0
  gh api "$repo/releases?per_page=100" --paginate --jq '.[].tag_name' > target/existing-tags
  if grep -Fxq "$tag" target/existing-tags; then exit 1; fi
  (cd target && sha256sum -c ../scripts/SHA256SUMS)
  gh api -X POST "$repo/git/refs" -f ref="refs/tags/$tag" -f sha="$GITHUB_SHA" --silent
  test "$(gh api "$repo/git/ref/tags/$tag" --jq .object.sha)" = "$GITHUB_SHA"
  gh release create "$tag" --verify-tag --title "DASTA EDIFACT Compare for Java 0.1.0" \
    --notes "Compare two D.96A test messages by order and line reference. Run mvn test on Java 17 or later in the source tree. The example detects two differences even though both totals are 36 pieces." \
    target/edifact-compare-0.1.0{.jar,-sources.jar,-javadoc.jar,.pom} scripts/SHA256SUMS
else
  test "$1" = central
  # The workflow may advance independently of the immutable 0.1.0 artifacts.
  release_sha=ef366d13755440a961c410515a068988c5143cb2
  test "$APPROVED_RUN" = "$GITHUB_RUN_NUMBER"
fi
test "$(gh api "$repo/git/ref/tags/$tag" --jq .object.sha)" = "$release_sha"
test "$(gh api "$repo/releases/tags/$tag" --jq '.draft or .prerelease')" = false
gh release download "$tag" --dir verified
cmp scripts/SHA256SUMS verified/SHA256SUMS
(cd verified && sha256sum -c SHA256SUMS)
