#!/usr/bin/env bash
# Merge the latest judejulius/jarvis master into a new sync/upstream-<date> branch made from this fork's master.
# Nothing is pushed: review, resolve conflicts, build and test, then push the branch and open a pull request.
# See docs/RELEASING.md, "Branches and upstream updates".
set -euo pipefail

UPSTREAM_URL="https://github.com/judejulius/jarvis"
cd "$(git rev-parse --show-toplevel)"

if [[ -n "$(git status --porcelain --untracked-files=no)" ]]; then
  echo "Commit or stash your changes first." >&2
  exit 1
fi
git remote get-url upstream > /dev/null 2>&1 || git remote add upstream "$UPSTREAM_URL"
git remote set-url --push upstream DISABLED  # this fork never pushes to the original repository

git fetch origin master
git fetch upstream master
branch="sync/upstream-$(date +%Y%m%d)"
behind="$(git rev-list --count origin/master..upstream/master)"
if [[ "$behind" == 0 ]]; then
  echo "master already contains every upstream commit."
  exit 0
fi
echo "Upstream has $behind commit(s) that master does not:"
git log --oneline origin/master..upstream/master

git switch -c "$branch" origin/master
if git merge --no-ff --no-edit -m "Merge upstream judejulius/jarvis $(git rev-parse --short upstream/master)" upstream/master; then
  echo
  echo "Merged into $branch. Next: ./gradlew assembleDebug testDebugUnitTest lintDebug, update CHANGELOG.md,"
  echo "then git push -u origin $branch and open a pull request into master."
else
  echo
  echo "Conflicts in $branch. Resolve them (docs/RELEASING.md lists which side to keep), then:"
  echo "  git add <files> && git commit"
  exit 1
fi
