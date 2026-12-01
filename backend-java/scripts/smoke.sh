#!/bin/sh
# Asks a running stack, through its web server, whether the screens and the server answer as they should.
#   scripts/smoke.sh http://localhost:5280 [http://localhost:8225]
# With the mail catcher's address it also signs in as a sample account and sees a message arrive, and then needs
# SEED_PASSWORD, the sample accounts' password.
set -eu
url=${1:?usage: smoke.sh <address of the web server> [address of the mail catcher]}
mailbox=${2:-}
failed=0

# expect <status> <words the answer holds> <path> [curl arguments]
expect() {
    status=$1 words=$2 path=$3
    shift 3
    answer=$(curl --silent --show-error --max-time 20 --write-out '\n%{http_code}' "$@" "$url$path") || answer="unreachable
000"
    got=$(printf '%s' "$answer" | tail -n 1)
    if [ "$got" = "$status" ] && printf '%s' "$answer" | grep -qF -- "$words"; then
        echo "ok    $path $got"
    else
        echo "FAIL  $path answered $got, expected $status holding: $words"
        failed=1
    fi
}

expect 200 '<div id="root">' /
expect 200 '"status":"ok"' /readyz
expect 200 'openapi: 3.1.0' /api/v1/openapi.yaml
expect 404 '"code":"not_found"' /api/v1/nowhere
expect 403 '"code":"cross_origin_refused"' /api/v1/errors -X POST -H 'Content-Type: application/json' -d '{"message":"x"}'
expect 204 '' /api/v1/errors -X POST -H 'Content-Type: application/json' -H 'X-Requested-With: smoke' -H "Origin: $url" -d '{"message":"smoke test"}'
expect 401 '"code":"unauthorized"' /api/v1/auth/me

if [ -n "$mailbox" ] && [ -z "${SEED_PASSWORD:-}" ]; then
    echo "FAIL  signing in was asked for, and SEED_PASSWORD is missing"
    failed=1
elif [ -n "$mailbox" ]; then
    # The cookies of a sign-in, kept where only this user can read them.
    jar=$(mktemp)
    expect 200 '"status":"signed_in"' /api/v1/auth/login -X POST -H 'Content-Type: application/json' \
        -H 'X-Requested-With: smoke' -H "Origin: $url" -c "$jar" \
        -d "{\"email\":\"owner@example.com\",\"password\":\"$SEED_PASSWORD\"}"
    expect 200 '"name":"Alex Foster"' /api/v1/auth/me -b "$jar"
    # A picture of one point: decoded, written anew and stored.
    picture=$(mktemp)
    printf '%s' 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhWTMWQAAAABJRU5ErkJggg==' |
        base64 -d > "$picture"
    expect 200 '"avatarUrl":"/api/v1/files/' /api/v1/profile/avatar -X POST -H 'X-Requested-With: smoke' \
        -H "Origin: $url" -b "$jar" -F "picture=@$picture;type=image/png"
    expect 200 '"name":"Acme"' '/api/v1/teams?q=Acme' -b "$jar"
    expect 200 '"unread":' /api/v1/notifications/summary -b "$jar"
    # The stream stays open: its first words are enough.
    if curl --silent --no-buffer --max-time 5 -b "$jar" "$url/api/v1/notifications/stream" | grep -q 'ready'; then
        echo "ok    /api/v1/notifications/stream"
    else
        echo "FAIL  /api/v1/notifications/stream said nothing"
        failed=1
    fi
    : > "$jar"
    expect 204 '' /api/v1/auth/password/forgot -X POST -H 'Content-Type: application/json' -H 'X-Requested-With: smoke' \
        -H "Origin: $url" -d '{"email":"member@example.com"}'
    found=0 tries=0
    while [ "$found" = 0 ] && [ "$tries" -lt 30 ]; do
        if curl --silent --max-time 5 "$mailbox/api/v1/search?query=to%3Amember%40example.com" | grep -q 'password'; then
            found=1
        else
            tries=$((tries + 1))
            sleep 1
        fi
    done
    if [ "$found" = 1 ]; then
        echo "ok    the worker sent the message"
    else
        echo "FAIL  no message reached the mail catcher"
        failed=1
    fi
else
    echo "skip  signing in: no mail catcher's address was given"
fi
exit $failed
