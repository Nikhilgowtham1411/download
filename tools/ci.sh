#!/bin/sh
# push + wait for CI + print failing log tail
cd "$(dirname "$0")/.."
git add -A; git -c user.name="Claude" -c user.email="noreply@anthropic.com" commit -q -m "$1

Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>
Claude-Session: https://claude.ai/code/session_013jLAA9oMBpWduN7FGRxRsC"
git -c push.negotiate=true push -q origin main 2>&1 | tail -2
sleep 20
ID=$(gh run list --repo Nikhilgowtham1411/download --limit 1 --json databaseId --jq '.[0].databaseId')
for i in $(seq 1 50); do
  S=$(gh run view $ID --repo Nikhilgowtham1411/download --json status,conclusion --jq '.status+" "+(.conclusion//"")')
  case "$S" in completed*) break;; esac
  sleep 15
done
echo "RUN $ID: $S"
case "$S" in *success*) ;; *) gh run view $ID --repo Nikhilgowtham1411/download --log-failed 2>&1 | grep -E "^build.*(e: |error:|FAILED|What went wrong|Could not|> |Caused by|Execution failed)" | sed 's/^build\t[^\t]*\t[0-9TZ:.-]* //' | head -${2:-40};; esac
