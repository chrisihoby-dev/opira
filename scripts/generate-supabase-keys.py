#!/usr/bin/env python3
"""Generates the JWT secret and the two API keys that the self-hosted Supabase auth of the Docker stack needs.

    python scripts/generate-supabase-keys.py          # fresh random values (write them to your .env)
    python scripts/generate-supabase-keys.py --demo   # the public demo values docker-compose.yml defaults to

Without Python on your machine:

    docker run --rm -v "$PWD/scripts:/s" python:3.13-alpine python /s/generate-supabase-keys.py

The keys are HS256 JWTs signed with the secret: `STACK_ANON_KEY` has the role `anon` and `STACK_SERVICE_ROLE_KEY` the
role `service_role`. The demo values are public: use them on your own machine only, never on a server others can reach.
"""
import base64
import hashlib
import hmac
import json
import secrets
import sys
import time

DEMO_SECRET = "opira-demo-only-jwt-secret-never-use-outside-localhost"
DEMO_ISSUED_AT = 1_700_000_000  # fixed, so the demo keys are always the same
DEMO_EXPIRES_AT = 4_102_444_800  # 2100-01-01
RANDOM_LIFETIME_SECONDS = 10 * 365 * 24 * 3600


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def sign(secret: str, role: str, issued_at: int, expires_at: int) -> str:
    header = b64url(json.dumps({"alg": "HS256", "typ": "JWT"}, separators=(",", ":")).encode())
    payload = b64url(
        json.dumps({"role": role, "iss": "supabase-demo", "iat": issued_at, "exp": expires_at}, separators=(",", ":")).encode()
    )
    signature = b64url(hmac.new(secret.encode(), f"{header}.{payload}".encode(), hashlib.sha256).digest())
    return f"{header}.{payload}.{signature}"


def main() -> None:
    if "--demo" in sys.argv[1:]:
        secret, issued_at, expires_at = DEMO_SECRET, DEMO_ISSUED_AT, DEMO_EXPIRES_AT
    else:
        secret = secrets.token_urlsafe(48)
        issued_at = int(time.time())
        expires_at = issued_at + RANDOM_LIFETIME_SECONDS
    print(f"STACK_JWT_SECRET={secret}")
    print(f"STACK_ANON_KEY={sign(secret, 'anon', issued_at, expires_at)}")
    print(f"STACK_SERVICE_ROLE_KEY={sign(secret, 'service_role', issued_at, expires_at)}")


if __name__ == "__main__":
    main()
