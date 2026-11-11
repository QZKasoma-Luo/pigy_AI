#!/usr/bin/env bash
# shellcheck disable=SC2001  # sed is used to prefix every line of multi-line text
# hub/spoke.sh — dispatch ONE ticket to a DeepSeek-backed spoke.
#
# The spoke is a headless Claude Code run (`claude --bare -p`) pointed at DeepSeek's
# Anthropic-compatible endpoint. It works in its own git worktree on branch
# spoke/<ticket-id> and can only edit files matching the ticket's "## Allowed paths".
# Afterwards this script commits its work, double-checks scope, reruns the gate itself
# and writes hub/results/<ticket-id>.md for the hub to review.
#
# Usage:   hub/spoke.sh hub/tickets/012-notes-list.md [flash|pro]
# Key:     DEEPSEEK_API_KEY in the environment, or in hub/deepseek.env
# Tuning:  SPOKE_MAX_TURNS (60)  SPOKE_EFFORT (max)  SPOKE_WARMUP (1)
#          SPOKE_WORKTREES (../<repo>-spokes)  SPOKE_CONFIG_DIR (~/.claude-spoke)
#          CLAUDE_BIN (claude)
# Exit:    0 = PASS, 1 = anything the hub must look at, 2 = could not run
# Written for macOS's stock bash 3.2 as well as Linux.

set -eo pipefail

die() { echo "spoke: $*" >&2; exit 2; }

# Print the bullet items under "## Allowed paths" in a ticket, one glob per line.
allowed_paths() {
  awk '
    /^## / { inside = ($0 ~ /^## +Allowed paths/); next }
    inside && /^[-*] / {
      line = $0
      sub(/^[-*] +/, "", line); gsub(/`/, "", line); sub(/[ \t]+$/, "", line)
      if (line != "") print line
    }
  ' "$1"
}

# path_allowed FILE GLOBS — true if FILE matches one of the newline-separated globs.
# "**" matches any depth; a trailing "/" means everything under that directory.
path_allowed() {
  local file="$1" pat
  while IFS= read -r pat; do
    [ -z "$pat" ] && continue
    pat="${pat#./}"
    case "$pat" in */) pat="${pat}*" ;; esac
    pat="$(printf '%s' "$pat" | sed 's/\*\*/*/g')"  # in [[ == ]] a single * already crosses "/"
    # shellcheck disable=SC2053  # unquoted on purpose: glob match
    if [[ "$file" == $pat ]]; then return 0; fi
  done <<EOF
$2
EOF
  return 1
}

main() {
  [ $# -ge 1 ] || die "usage: hub/spoke.sh <ticket.md> [flash|pro]"
  local ticket="$1" tier="${2:-flash}"
  case "$ticket" in /*) ;; *) ticket="$PWD/$ticket" ;; esac
  [ -f "$ticket" ] || die "ticket not found: $1"

  local root
  root="$(git rev-parse --show-toplevel 2>/dev/null)" || die "run this inside the project's git repository"
  cd "$root"
  [ -f hub/spoke-rules.md ] || die "hub/spoke-rules.md is missing"
  [ -x hub/gate.sh ] || die "hub/gate.sh is missing or not executable (chmod +x hub/*.sh)"

  # --- DeepSeek key and model -------------------------------------------------
  if [ -z "${DEEPSEEK_API_KEY:-}" ] && [ -f hub/deepseek.env ]; then
    # shellcheck disable=SC1091
    . hub/deepseek.env
  fi
  [ -n "${DEEPSEEK_API_KEY:-}" ] || die "DEEPSEEK_API_KEY is not set (put it in hub/deepseek.env)"

  # "[1m]" tells Claude Code the model has a 1M-token window; it is stripped before the request.
  local model
  case "$tier" in
    flash) model="deepseek-flash[1m]" ;;
    pro)   model="deepseek-v4-pro[1m]" ;;
    *)     die "model tier must be 'flash' or 'pro', got '$tier'" ;;
  esac

  # --- Ticket scope -------------------------------------------------------------
  local id allowed tools pat
  id="$(basename "$ticket" .md)"
  allowed="$(allowed_paths "$ticket")"
  [ -n "$allowed" ] || die "$id has no '## Allowed paths' list; every ticket must say what the spoke may edit"
  tools="Read,Glob,Grep,Bash(./gradlew *),Bash(git status *),Bash(git diff *),Bash(git log *)"
  while IFS= read -r pat; do
    [ -n "$pat" ] && tools="$tools,Edit($pat)"
  done <<EOF
$allowed
EOF

  # --- Base branch and worktree -----------------------------------------------
  local base branch wt_root wt
  base="$(git rev-parse --abbrev-ref HEAD)"
  [ "$base" != "HEAD" ] || die "detached HEAD; check out your base branch first"
  if [ -n "$(git status --porcelain --untracked-files=no -- . ':(exclude)hub')" ]; then
    die "uncommitted changes on $base. Commit them first: the spoke's worktree starts from the last commit"
  fi
  local untracked
  untracked="$(git status --porcelain -- . ':(exclude)hub' | awk '/^\?\?/ {print $2}')"
  if [ -n "$untracked" ]; then
    echo "spoke: note: untracked files on $base are not visible to the spoke:" >&2
    echo "$untracked" | sed 's/^/  /' >&2
  fi

  branch="spoke/$id"
  wt_root="${SPOKE_WORKTREES:-$(dirname "$root")/$(basename "$root")-spokes}"
  wt="$wt_root/$id"
  if [ -d "$wt" ]; then
    echo "spoke: reusing worktree $wt"
    if ! git -C "$wt" merge-base --is-ancestor "$base" HEAD; then
      echo "spoke: merging the latest $base into $branch"
      if ! git -C "$wt" merge -q --no-edit "$base"; then
        git -C "$wt" merge --abort || true
        die "$base does not merge cleanly into $branch; resolve it in $wt or remove that worktree"
      fi
    fi
  else
    mkdir -p "$wt_root"
    if git rev-parse --verify -q "refs/heads/$branch" >/dev/null; then
      git worktree add -q "$wt" "$branch"
    else
      git worktree add -q -b "$branch" "$wt" "$base"
    fi
  fi
  # local.properties (sdk.dir) is git-ignored, so a fresh worktree doesn't have it.
  if [ -f local.properties ] && [ ! -f "$wt/local.properties" ]; then
    cp local.properties "$wt/local.properties"
  fi

  # --- Prompt files -------------------------------------------------------------
  local results n sys prompt
  results="$root/hub/results"
  mkdir -p "$results"
  n=1
  while [ -e "$results/$id.attempt-$n.txt" ]; do n=$((n + 1)); done
  sys="$results/.$id.system.md"
  prompt="$results/.$id.prompt.md"
  {
    cat hub/spoke-rules.md
    if [ -f CLAUDE.md ]; then printf '\n---\n\n'; cat CLAUDE.md; fi
  } >"$sys"
  {
    echo "Ticket: $id. Attempt $n, branch $branch, based on $base."
    if [ "$n" -gt 1 ]; then
      echo "This worktree already contains your previous attempt. Address every item in the review feedback at the end of the ticket."
    fi
    echo
    cat "$ticket"
  } >"$prompt"

  # --- Warm up Gradle so the spoke's first build doesn't hit a tool timeout -----------
  if [ "${SPOKE_WARMUP:-1}" = 1 ] && [ -x "$wt/gradlew" ]; then
    echo "spoke: warming up Gradle in the worktree"
    if ! (cd "$wt" && ./gradlew -q --console=plain help) >"$results/.$id.warmup.log" 2>&1; then
      echo "spoke: Gradle warm-up failed (hub/results/.$id.warmup.log); continuing" >&2
    fi
  fi

  # --- Run the spoke -------------------------------------------------------------
  # --bare never reads your Claude login or keychain, so nothing of Anthropic's reaches DeepSeek.
  # A separate config dir plus --setting-sources user keeps your own settings, hooks and the
  # hub's project permissions out of the spoke; its permissions come only from the flags below.
  local out spoke_exit
  out="$results/$id.attempt-$n.txt"
  echo "spoke: $model is working on $id (attempt $n); this usually takes a few minutes"
  set +e
  (
    cd "$wt" &&
      env -u ANTHROPIC_AUTH_TOKEN -u CLAUDE_CODE_OAUTH_TOKEN -u ANTHROPIC_CUSTOM_HEADERS \
        -u CLAUDE_CODE_USE_BEDROCK -u CLAUDE_CODE_USE_VERTEX -u CLAUDE_CODE_USE_FOUNDRY -u CLAUDECODE \
        CLAUDE_CONFIG_DIR="${SPOKE_CONFIG_DIR:-$HOME/.claude-spoke}" \
        ANTHROPIC_BASE_URL="${DEEPSEEK_BASE_URL:-https://api.deepseek.com/anthropic}" \
        ANTHROPIC_API_KEY="$DEEPSEEK_API_KEY" \
        ANTHROPIC_MODEL="$model" \
        ANTHROPIC_DEFAULT_OPUS_MODEL="$model" \
        ANTHROPIC_DEFAULT_SONNET_MODEL="$model" \
        ANTHROPIC_DEFAULT_HAIKU_MODEL="deepseek-flash" \
        CLAUDE_CODE_SUBAGENT_MODEL="deepseek-flash" \
        CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1 \
        API_TIMEOUT_MS=600000 \
        BASH_DEFAULT_TIMEOUT_MS=600000 \
        BASH_MAX_TIMEOUT_MS=1200000 \
        "${CLAUDE_BIN:-claude}" --bare -p "$(cat "$prompt")" \
        --setting-sources user \
        --append-system-prompt-file "$sys" \
        --permission-mode dontAsk \
        --max-turns "${SPOKE_MAX_TURNS:-60}" \
        --effort "${SPOKE_EFFORT:-max}" \
        --allowedTools "$tools" </dev/null
  ) >"$out" 2>"$out.stderr"
  spoke_exit=$?
  set -e

  # --- Commit whatever the spoke changed ----------------------------------------------
  git -C "$wt" add -A
  if ! git -C "$wt" diff --cached --quiet; then
    if [ -n "$(git -C "$wt" config user.email)" ]; then
      git -C "$wt" commit -q -m "spoke($id): attempt $n [$model]"
    else
      git -C "$wt" -c user.name="spoke" -c user.email="spoke@localhost" \
        commit -q -m "spoke($id): attempt $n [$model]"
    fi
  fi

  # --- Check: scope, gate, status ------------------------------------------------
  local merge_base changed violations f status gate_log gate_exit
  merge_base="$(git -C "$wt" merge-base "$base" HEAD)"
  changed="$(git -C "$wt" diff --name-only "$merge_base" HEAD)"
  violations=""
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    path_allowed "$f" "$allowed" || violations="$violations$f
"
  done <<EOF
$changed
EOF

  status=""
  if awk 'NF { print; exit }' "$out" | grep -q '^BLOCKED:'; then
    status="BLOCKED"
  elif [ -z "$changed" ]; then
    status="NO_CHANGES"
  fi

  gate_log="$results/$id.gate.log"
  gate_exit="skipped"
  if [ -z "$status" ]; then
    echo "spoke: running the gate on $branch"
    if "$root/hub/gate.sh" "$wt" >"$gate_log" 2>&1; then gate_exit=0; else gate_exit=$?; fi
    if [ -n "$violations" ]; then
      status="SCOPE_VIOLATION"
    elif [ "$gate_exit" != 0 ]; then
      status="GATE_FAILED"
    elif [ "$spoke_exit" != 0 ]; then
      status="INCOMPLETE"
    else
      status="PASS"
    fi
  fi

  # --- Report ----------------------------------------------------------------------
  {
    echo "# $id: $status"
    echo
    echo "- status: $status"
    echo "- attempt: $n ($model)"
    echo "- branch: $branch (base: $base)"
    echo "- worktree: $wt"
    echo "- spoke exit code: $spoke_exit"
    echo "- gate exit code: $gate_exit"
    echo "- review with: git diff $base...$branch"
    echo
    echo "## Changed files (vs $base)"
    if [ -n "$changed" ]; then echo "$changed" | sed 's/^/- /'; else echo "(none)"; fi
    echo
    echo "## Scope violations"
    if [ -n "$violations" ]; then printf '%s' "$violations" | sed 's/^/- /'; else echo "(none)"; fi
    echo
    echo "## Spoke report"
    cat "$out"
    if [ "$spoke_exit" != 0 ] && [ -s "$out.stderr" ]; then
      echo
      echo "## Spoke stderr (last 30 lines)"
      echo '```'
      tail -n 30 "$out.stderr"
      echo '```'
    fi
    if [ "$gate_exit" != "skipped" ]; then
      echo
      echo "## Gate log (last 60 lines)"
      echo '```'
      tail -n 60 "$gate_log"
      echo '```'
    fi
  } >"$results/$id.md"

  echo "spoke: $id -> $status (hub/results/$id.md)"
  [ "$status" = "PASS" ]
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  main "$@"
fi
