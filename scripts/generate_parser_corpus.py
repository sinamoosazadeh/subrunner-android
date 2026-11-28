#!/usr/bin/env python3
"""Generate a synthetic corpus of hostile and degenerate proxy URIs.

The corpus is deterministic: the same --cases value always produces the same file, so a failing
case can be reproduced from its line number.
"""
import argparse
import base64
import json
import os
import random
import string

SCHEMES = [
    "vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "tuic", "anytls",
    "socks", "socks5", "http", "https", "ssr", "juicity", "snell", "mieru",
    "mtproto", "tg", "wireguard", "hysteria", "naive+https", "vless2", "",
]
HOSTS = [
    "example.com", "1.1.1.1", "127.0.0.1", "10.0.0.1", "192.168.0.1",
    "169.254.169.254", "100.64.0.1", "[::1]", "[2001:db8::1]", "0.0.0.0",
    "localhost", "a" * 300, "-bad-.example", "例子.example", "example:80",
]
PORTS = ["", "0", "1", "22", "443", "8443", "65535", "65536", "-1", "abc", "4434 "]
QUERIES = [
    "", "?security=tls", "?security=reality&pbk=x&sid=1", "?type=xhttp",
    "?type=ws&path=/a", "?type=grpc&serviceName=x", "?flow=xtls-rprx-vision",
    "?flow=bogus", "?alpn=h2,http/1.1", "?alpn=%%%", "?sni=" + "x" * 400,
    "?allowInsecure=1", "?obfs=salamander&obfs-password=x", "?token=abc",
    "?congestion_control=bbr", "?protocol=quic", "?&=&=", "?%zz=%zz",
    "?plugin=obfs-local;obfs=http", "?plugin=v2ray-plugin",
]
FRAGMENTS = ["", "#name", "#" + "n" * 500, "#%00", "#emoji🎉", "#a b c"]


def candidate(rng: random.Random) -> str:
    scheme = rng.choice(SCHEMES)
    host = rng.choice(HOSTS)
    port = rng.choice(PORTS)
    user = "".join(rng.choice(string.ascii_letters + "+/=") for _ in range(rng.randint(0, 40)))
    query = rng.choice(QUERIES)
    fragment = rng.choice(FRAGMENTS)
    roll = rng.random()
    if scheme == "vmess":
        body = json.dumps({
            "v": rng.choice(["2", "1", "", "x"]),
            "add": host,
            "port": port or "443",
            "id": rng.choice([
                "11111111-2222-3333-4444-555555555555",
                "not-a-uuid",
                "",
            ]),
            "net": rng.choice(["tcp", "ws", "grpc", "xhttp", ""]),
            "tls": rng.choice(["tls", "", "reality"]),
            "ps": "stress",
        }).encode()
        encoded = base64.b64encode(body).decode()
        if roll < 0.2:
            encoded = encoded.rstrip("=")
        if roll > 0.9:
            encoded = "!" + encoded
        return f"vmess://{encoded}{fragment}"
    if scheme == "ss":
        userinfo = base64.urlsafe_b64encode(
            f"{rng.choice(['aes-256-gcm', '2022-blake3-aes-256-gcm', 'bogus-cipher'])}:{'p' * 8}".encode()
        ).decode().rstrip("=")
        return f"ss://{userinfo}@{host}:{port or '8388'}{query}{fragment}"
    if roll < 0.05:
        return "".join(rng.choice(string.printable) for _ in range(rng.randint(0, 80)))
    if roll < 0.1:
        return "x" * rng.randint(0, 12000)
    return f"{scheme}://{user}@{host}:{port}{query}{fragment}"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--cases", type=int, default=250000)
    parser.add_argument("--out", default="app/build/parser-corpus")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)
    rng = random.Random(20261128)
    with open(os.path.join(args.out, "uris.txt"), "w", encoding="utf-8") as handle:
        for _ in range(args.cases):
            line = candidate(rng).replace("\n", " ").replace("\r", " ")
            handle.write(line + "\n")
    print(f"wrote {args.cases} cases to {args.out}/uris.txt")


if __name__ == "__main__":
    main()
