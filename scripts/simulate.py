"""Exercise an isolated evaluation deployment using only Python's standard library."""
import argparse
import concurrent.futures
import hashlib
import hmac
import json
import math
import os
import random
import threading
import time
import urllib.error
import urllib.request
import uuid
from collections import Counter


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--orders", type=int, default=200)
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--seconds", type=int, default=120)
    parser.add_argument("--lat", type=float, default=13.0827)
    parser.add_argument("--lng", type=float, default=80.2707)
    parser.add_argument("--allow-remote", action="store_true")
    args = parser.parse_args()
    from urllib.parse import urlparse
    if urlparse(args.base).hostname not in ("localhost", "127.0.0.1", "::1") and not args.allow_remote:
        parser.error("Use --allow-remote only for an isolated deployment you own")
    if not (1 <= args.riders <= 200 and args.orders > 0 and args.seconds > 0):
        parser.error("Invalid rider, order, or duration count")
    secret = os.environ.get("PAYMENT_WEBHOOK_SECRET")
    if not secret:
        parser.error("Set PAYMENT_WEBHOOK_SECRET to the deployment's webhook secret")
    base = args.base.rstrip("/")
    counts = Counter()
    lock = threading.Lock()
    stop = threading.Event()
    handled = set()

    def count(name):
        with lock:
            counts[name] += 1

    def request(method, path, body=None, token=None, headers=None, timeout=30):
        raw = None if body is None else json.dumps(body, separators=(",", ":")).encode()
        h = {"Content-Type": "application/json", **(headers or {})}
        if token:
            h["Authorization"] = "Bearer " + token
        req = urllib.request.Request(base + path, data=raw, headers=h, method=method)
        with urllib.request.urlopen(req, timeout=timeout) as response:
            data = response.read()
            return json.loads(data) if data else None

    actors = request("POST", "/api/eval/actors", {
        "riders": args.riders, "restaurants": 1, "customers": 1,
        "near": {"lat": args.lat, "lng": args.lng}, "rider_capacity": 2}, timeout=900)
    riders, restaurant, customer = actors["riders"], actors["restaurants"][0], actors["customers"][0]
    menu = request("GET", "/api/restaurants/" + restaurant["id"] + "/menu", token=customer["token"])
    if not menu:
        raise RuntimeError("Evaluation restaurant has no menu")
    started = time.monotonic()

    def ping(rider):
        phase = (int(uuid.UUID(rider["id"])) % 6283) / 1000
        angle = phase + (time.monotonic() - started) / 30
        request("POST", "/api/riders/" + rider["id"] + "/location",
                {"lat": args.lat + 0.003 * math.sin(angle),
                 "lng": args.lng + 0.003 * math.cos(angle)}, rider["token"])

    def accept(rider):
        offers = request("GET", "/api/riders/" + rider["id"] + "/offers", token=rider["token"])["offers"]
        for offer in offers:
            try:
                request("POST", "/api/riders/" + rider["id"] + "/offers/" + offer["offer_id"] + "/accept",
                        token=rider["token"])
            except urllib.error.HTTPError as error:
                if error.code not in (409, 410):
                    raise
                continue
            count("accepted_offers")
            order_id = offer["order_id"]
            with lock:
                if order_id in handled:
                    counts["duplicate_assignment"] += 1
                handled.add(order_id)
            request("POST", "/api/orders/" + order_id + "/status", {"status": "PICKED_UP"}, rider["token"])
            request("POST", "/api/orders/" + order_id + "/status", {"status": "DELIVERED"}, rider["token"])
            count("delivered")

    def create(index):
        order = request("POST", "/api/orders", {
            "restaurantId": restaurant["id"], "items": [{"menuItemId": menu[0]["id"], "quantity": 1}],
            "deliveryLat": args.lat + random.uniform(-0.002, 0.002),
            "deliveryLng": args.lng + random.uniform(-0.002, 0.002)}, customer["token"],
            {"Idempotency-Key": str(uuid.uuid4())})
        order_id = order["id"]
        event = {"id": str(uuid.uuid4()), "type": "payment.succeeded",
                 "data": {"order_id": order_id, "amount": order["total"]}}
        raw = json.dumps(event, separators=(",", ":")).encode()
        timestamp = str(int(time.time()))
        digest = hmac.new(secret.encode(), timestamp.encode() + b"." + raw, hashlib.sha256).hexdigest()
        request("POST", "/api/payments/webhook", event, headers={"X-Signature": f"t={timestamp},v1={digest}"})
        for status in ("ACCEPTED", "READY"):
            request("POST", "/api/orders/" + order_id + "/status", {"status": status}, restaurant["token"])
        count("ready")

    def run_safe(fn, arg):
        try:
            fn(arg)
        except (OSError, ValueError, KeyError) as error:
            count("errors_" + type(error).__name__)

    def rider_loop():
        with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
            while not stop.is_set():
                tick = time.monotonic()
                list(pool.map(lambda r: run_safe(ping, r), riders))
                list(pool.map(lambda r: run_safe(accept, r), riders))
                stop.wait(max(0, 5 - (time.monotonic() - tick)))

    thread = threading.Thread(target=rider_loop, daemon=True)
    thread.start()
    try:
        with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
            list(pool.map(lambda i: run_safe(create, i), range(args.orders)))
        remaining = args.seconds - (time.monotonic() - started)
        stop.wait(max(0, remaining))
    finally:
        stop.set()
        thread.join()
    print(json.dumps({"elapsed_seconds": round(time.monotonic() - started, 1), **counts}, indent=2))
    if counts["duplicate_assignment"] or counts["delivered"] != args.orders or any(
            key.startswith("errors_") for key in counts):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
