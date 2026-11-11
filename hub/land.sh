#!/usr/bin/env bash
# hub/land.sh — merge a reviewed spoke branch into the current (base) branch,
# run the gate on the result, then remove the spoke's worktree and branch.
#
# Usage:  hub/land.sh <ticket-id>        e.g. hub/land.sh 012-notes-list
# If the gate fails after the merge, nothing is cleaned up and the merge can be
# undone with: git reset --hard ORIG_HEAD

set -eo pipefail

die() { echo "land: $*" >&2; exit 2; }

[ $# -ge 1 ] || die "usage: hub/land.sh <ticket-id>"
id="$(basename "$1" .md)"
root="$(git rev-parse --show-toplevel 2>/dev/null)" || die "run this inside the project's git repository"
cd "$root"
branch="spoke/$id"
git rev-parse --verify -q "refs/heads/$branch" >/dev/null || die "no branch $branch"
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  die "the base branch has uncommitted changes; commit or stash them first"
fi

base="$(git rev-parse --abbrev-ref HEAD)"
if ! git merge --no-ff --no-edit -m "Land $id" "$branch"; then
  die "merge conflict while landing $branch into $base; resolve it, commit, then run hub/gate.sh ."
fi

mkdir -p hub/results
log="hub/results/$id.land.log"
echo "land: running the gate on $base"
if ! hub/gate.sh . >"$log" 2>&1; then
  tail -n 40 "$log" >&2
  echo "land: the gate failed after merging (full log: $log). Undo with: git reset --hard ORIG_HEAD" >&2
  exit 1
fi

wt="$(git worktree list --porcelain | awk -v b="branch refs/heads/$branch" '
  /^worktree / { w = substr($0, 10) }
  $0 == b      { print w }
')"
if [ -n "$wt" ]; then
  git worktree remove "$wt" || echo "land: could not remove $wt; remove it by hand" >&2
fi
git branch -d "$branch" >/dev/null || echo "land: could not delete $branch" >&2
echo "land: $id is merged into $base and the gate passed"
