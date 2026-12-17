#!/bin/sh
# Moves a checked new version of the app into the place of the old one, after the old one has quit, and opens it.
# Left running by the app itself (MacInstall.swapWhenClosed); every path is an argument.
pid=$1 app=$2 new=$3 old=$4 stage=$5 result=$6 version=$7 opener=$8

reopen() {
  # The same folders as before, when they were given (a trial run keeps its own settings).
  set --
  [ -n "$CLAUDE_PERSIST_HOME" ] && set -- "$@" --env "CLAUDE_PERSIST_HOME=$CLAUDE_PERSIST_HOME"
  [ -n "$CLAUDE_PERSIST_DRIVER" ] && set -- "$@" --env "CLAUDE_PERSIST_DRIVER=$CLAUDE_PERSIST_DRIVER"
  [ -n "$CLAUDE_PERSIST_RELEASES" ] && set -- "$@" --env "CLAUDE_PERSIST_RELEASES=$CLAUDE_PERSIST_RELEASES"
  for try in 1 2 3; do
    "$opener" "$@" "$app" && return
    sleep 1
  done
}

fail() {
  printf 'failed %s\n' "$1" > "$result"
  rm -rf "$stage"
}

tries=0
while kill -0 "$pid" 2>/dev/null; do
  tries=$((tries + 1))
  if [ "$tries" -gt "${SWAP_WAIT:-300}" ]; then
    fail "Claude Persist didn't close, so the update was not installed."
    exit 1
  fi
  sleep 0.2
done

if [ ! -d "$new" ] || [ -e "$old" ] || ! mv "$app" "$old"; then
  fail "The old version couldn't be moved aside, so the update was not installed."
  reopen
  exit 1
fi
if ! mv "$new" "$app"; then
  mv "$old" "$app"
  fail "The new version couldn't be moved into place, so the old one was kept."
  reopen
  exit 1
fi
printf 'ok %s\n' "$version" > "$result"
rm -rf "$old" "$stage"
reopen
