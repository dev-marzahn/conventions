#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
repo_root=$(cd "$scripts/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

remote="$work/remote.git"
seed="$work/seed"
git init --bare -q "$remote"
git clone -q "$remote" "$seed"
git -C "$seed" config user.name test
git -C "$seed" config user.email test@example.com
git -C "$seed" config commit.gpgsign false
git -C "$seed" config tag.gpgsign false
cp "$repo_root/cliff.toml" "$seed/cliff.toml"
git -C "$seed" add cliff.toml
git -C "$seed" commit -q -m "chore: initial"
git -C "$seed" tag 100.0.0
git -C "$seed" push -q origin HEAD:refs/heads/main refs/tags/100.0.0

git -C "$seed" checkout -q -b prev-only
printf 'prev\n' >"$seed/prev.txt"
git -C "$seed" add prev.txt
git -C "$seed" commit -q -m "feat(workflows): previous canary"
previous=$(git -C "$seed" rev-parse HEAD)
git -C "$seed" push -q origin HEAD:refs/tags/canary

git -C "$seed" checkout -q main
git -C "$seed" branch -q -D prev-only
printf 'next\n' >"$seed/next.txt"
git -C "$seed" add next.txt
git -C "$seed" commit -q -m "fix(workflows): retry after crash"
head=$(git -C "$seed" rev-parse HEAD)
git -C "$seed" push -q origin main

previous_step=$(python3 -I -c '
import sys, yaml
with open(sys.argv[1]) as workflow:
    steps = yaml.safe_load(workflow)["jobs"]["publish"]["steps"]
body, = [s["run"] for s in steps if s.get("id") == "previous"]
print(body)' "$repo_root/.github/workflows/publish-prerelease.yml")

bin_dir="$work/bin"
state_dir="$work/state"
mkdir -p "$bin_dir" "$state_dir"
ln -s "$scripts/fake-gh.sh" "$bin_dir/gh"

reset_crash() {
  git -C "$remote" update-ref -d refs/tags/canary
  : >"$state_dir/live"
  : >"$state_dir/live_tag"
  echo canary-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old >"$state_dir/draft1_tag"
  echo "$previous" >"$state_dir/draft1_sha"
  : >"$state_dir/draft2_tag"
  : >"$state_dir/draft2_sha"
}

reset_crash
checkout="$work/checkout"
git clone -q --no-local --branch main "$remote" "$checkout"
if git -C "$checkout" rev-parse --verify --quiet "$previous^{commit}" >/dev/null; then
  echo 'previous commit unexpectedly present in fresh checkout' >&2
  exit 1
fi

export FAKE_GH_DIR="$state_dir" FAKE_GH_CHANNEL=canary FAKE_GH_REMOTE="$remote"
export SCRIPTS="$scripts" GITHUB_REPOSITORY=o/r CHANNEL=canary
export GITHUB_OUTPUT="$work/output" GITHUB_ENV="$work/env"
: >"$GITHUB_OUTPUT"
: >"$GITHUB_ENV"

(
  cd "$checkout"
  PATH="$bin_dir:$PATH" bash -euo pipefail -c "$previous_step"
)

grep -qx "commit=$previous" "$GITHUB_OUTPUT"
grep -qx "CHANNEL_SNAPSHOT=1:$previous" "$GITHUB_ENV"

notes=$(cd "$checkout" && "$scripts/notes.sh" canary "$head" "$previous" \
  https://example.com/o/r https://example.com/o/r/actions/runs/1)
grep -Fq 'Fix: Retry after crash' <<<"$notes"
grep -Fq "${previous:0:7}...${head:0:7}" <<<"$notes"

reset_crash
checkout_mismatch="$work/checkout-mismatch"
git clone -q --no-local --branch main "$remote" "$checkout_mismatch"
: >"$GITHUB_OUTPUT"
: >"$GITHUB_ENV"
mismatch_status=0
mismatch_out=$(
  cd "$checkout_mismatch"
  FAKE_GH_OVERRIDE_TAG_SHA="$head" PATH="$bin_dir:$PATH" bash -euo pipefail -c "$previous_step" 2>&1
) || mismatch_status=$?
[ "$mismatch_status" -eq 2 ] || { echo "expected exit 2 on mismatch, got $mismatch_status: $mismatch_out" >&2; exit 1; }
grep -Fq "::error::Restored canary tag points to $head, expected $previous" <<<"$mismatch_out" || {
  echo "expected mismatch error, got: $mismatch_out" >&2
  exit 1
}
[ ! -s "$GITHUB_OUTPUT" ] || { echo "expected empty GITHUB_OUTPUT on mismatch" >&2; exit 1; }

reset_crash
checkout_lost="$work/checkout-lost"
git clone -q --no-local --branch main "$remote" "$checkout_lost"
(
  cd "$checkout_lost"
  FAKE_GH_LOST_COMMIT="$previous" FAKE_GH_REJECT_RESTORE_TAG=true PATH="$bin_dir:$PATH" bash -euo pipefail -c "$previous_step"
)
grep -qx "commit=$previous" "$GITHUB_OUTPUT"
grep -qx "CHANNEL_SNAPSHOT=: 1:$previous" "$GITHUB_ENV"
lost_notes=$(cd "$checkout_lost" && "$scripts/notes.sh" canary "$head" "$previous" \
  https://example.com/o/r https://example.com/o/r/actions/runs/1)
[ "$lost_notes" = "$notes" ] || { echo "notes since a lost release differ: $lost_notes" >&2; exit 1; }
