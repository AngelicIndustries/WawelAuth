#!/usr/bin/env bash
# Disposable Linux proxy + two backend networks. Only the private namespaces get interfaces and routes.
set -euo pipefail
if (( EUID == 0 )); then echo "Run as an unprivileged user" >&2; exit 1; fi
for tool in unshare nsenter ip wg python3; do command -v "$tool" >/dev/null; done
export WA_LINK_CACHE
WA_LINK_CACHE=$(mktemp -d)
trap 'rm -rf -- "$WA_LINK_CACHE"' EXIT
if [[ ${1:-} == --forge1201 ]]; then
    shift
    runner="$(dirname "$0")/velocity1201.py"
    set -- "$@" --split-hosts
else
    runner="$(dirname "$0")/forwarding.py"
    set -- "$@" --online --admission --split-hosts
    python3 -Bu "$runner" "$@"
fi
unshare --user --map-root-user --net --fork --kill-child --pid --mount-proc \
    bash -euo pipefail -s -- "$runner" "$@" <<'ISOLATED'
umask 077
work="$WA_LINK_CACHE"
ip link set lo up
ip link add wa-wg type wireguard
wg genkey > "$work/proxy"
proxy=$(wg pubkey < "$work/proxy")
wg set wa-wg private-key "$work/proxy" listen-port 51515
ip addr add 10.77.0.1/24 dev wa-wg
ip addr add 10.77.0.4/32 dev wa-wg
ip link set wa-wg up
for n in 2 3; do
    unshare --net sh -c 'touch "$1" && exec sleep infinity' _ "$work/ready$n" &
    pid=$!
    for _ in {1..100}; do [[ -e "$work/ready$n" ]] && break; sleep 0.02; done
    [[ -e "$work/ready$n" ]]
    export "WA_BACKEND_NS_$n=$pid"
    remote=(nsenter --net --target "$pid")
    ip link add "wire$n" type veth peer name underlay netns "$pid"
    ip addr add "192.0.$n.1/30" dev "wire$n"
    ip link set "wire$n" up
    "${remote[@]}" ip link set lo up
    "${remote[@]}" ip addr add "192.0.$n.2/30" dev underlay
    "${remote[@]}" ip link set underlay up
    "${remote[@]}" ip link add wa-wg type wireguard
    wg genkey > "$work/backend$n"
    key=$(wg pubkey < "$work/backend$n")
    wg set wa-wg peer "$key" allowed-ips "10.77.0.$n/32" endpoint "192.0.$n.2:51515"
    "${remote[@]}" wg set wa-wg private-key "$work/backend$n" listen-port 51515 \
        peer "$proxy" allowed-ips 10.77.0.1/32,10.77.0.4/32 endpoint "192.0.$n.1:51515"
    "${remote[@]}" ip addr add "10.77.0.$n/24" dev wa-wg
    "${remote[@]}" ip link set wa-wg up
done
python3 -Bu "$@"
wg show wa-wg transfer | awk '$2>0 && $3>0 { used++ } END {exit used != 2}'
echo 'Verified bidirectional WireGuard traffic on both private links'
ISOLATED
