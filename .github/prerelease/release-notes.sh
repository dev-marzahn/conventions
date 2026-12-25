#!/usr/bin/env bash
set -euo pipefail

[ $# -ge 1 ] || {
  echo 'release-notes: usage: release-notes.sh <git-cliff option or range>...' >&2
  echo 'writes the notes to NOTES_FILE and the run summary, which first warns when they list no commit' >&2
  exit 2
}
git_cliff=$(dirname "$0")/git-cliff.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

mark_each_word_of_the_commits() {
  jq --arg mark "$1" '
    (.[].commits[] | .. | objects |
      (.message, .raw_message, .body, .breaking_description, .pr_title, .value) | strings)
    |= gsub("(?<word>\\S+)"; .word + $mark)'
}
notes_surely_list_no_commit() {
  local mark='␞' marked_notes
  "$git_cliff" "$@" --context >"$work/release.json" &&
    mark_each_word_of_the_commits "$mark" <"$work/release.json" >"$work/marked.json" &&
    marked_notes=$("$git_cliff" --from-context "$work/marked.json" --strip header) &&
    [[ $marked_notes != *"$mark"* ]]
}

"$git_cliff" "$@" --strip header >"$NOTES_FILE"
if notes_surely_list_no_commit "$@"; then
  echo '> **Warning:** the release notes list no commit. If this release changes something users notice, approve it, then add the change to the notes of the GitHub release.' >>"$GITHUB_STEP_SUMMARY"
  echo >>"$GITHUB_STEP_SUMMARY"
fi
cat "$NOTES_FILE" >>"$GITHUB_STEP_SUMMARY"
