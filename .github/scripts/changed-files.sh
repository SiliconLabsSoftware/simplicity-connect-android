#!/usr/bin/env bash
# Print files added, copied, modified, or renamed by this push or pull request.
set -euo pipefail

event_name="${1:-}"
base_sha="${2:-}"
head_sha="${3:-HEAD}"
zero_sha="0000000000000000000000000000000000000000"

if [ "$event_name" = "pull_request" ] && [ -n "$base_sha" ]; then
  git diff --name-only --diff-filter=ACMR "$base_sha" "$head_sha"
elif [ -n "$base_sha" ] && [ "$base_sha" != "$zero_sha" ]; then
  git diff --name-only --diff-filter=ACMR "$base_sha" "$head_sha"
elif git rev-parse --verify --quiet origin/main >/dev/null; then
  git diff --name-only --diff-filter=ACMR origin/main...HEAD
elif git rev-parse --verify --quiet origin/master >/dev/null; then
  git diff --name-only --diff-filter=ACMR origin/master...HEAD
else
  git fetch --depth=1 origin main
  git diff --name-only --diff-filter=ACMR FETCH_HEAD...HEAD
fi
