"""Runs the demo scenario for the defence through the REST API: one bag of flour, four families, one combined order.

Start the backend with the demo profile, then:  python scripts/demo.py [http://localhost:8080]
Needs only Python 3.9+. Can be repeated: every run opens a new pool.
"""
import json
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080").rstrip("/")
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")


def call(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json", "Accept-Language": "ru"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if body is None else json.dumps(body).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(BASE + path, data, headers, method=method)) as r:
            raw = r.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        sys.exit(f"{method} {path}: {e.code} {e.read().decode()}")


def portal(email):
    return call("POST", "/api/auth/login", {"email": email, "password": "demo12345"})["token"]


def phone(number):
    code = call("POST", "/api/auth/otp/request", {"phone": number})["devCode"]
    return call("POST", "/api/auth/otp/verify", {"phone": number, "code": code})["token"]


def step(text):
    print("\n>", text)


supplier = portal("supplier@demo.kz")
families = [phone(f"+7700000000{i}") for i in range(1, 5)]
organiser = families[0]

step("The organiser opens a pool: flour, 50 kg")
deadline = datetime.now(timezone.utc) + timedelta(days=2)
pool = call("POST", "/api/pools", {"items": [{"productId": 1, "qty": 50}], "pickupPointId": 1, "deadline": deadline.isoformat(),
                                   "expectedDeliveryDate": (deadline + timedelta(days=3)).date().isoformat()}, organiser)
item = pool["items"][0]
print(f"  pool #{pool['id']}: {item['unitPrice']} KZT/kg, shop price {item['retailPrice']} KZT, saving {item['savingPct']} %")

step("Four families join and get personal QR codes")
joins = []
for n, (token, kg) in enumerate(zip(families, (20, 15, 10, 5)), 1):
    j = call("POST", f"/api/pools/{pool['id']}/join", {"items": [{"productId": 1, "qty": kg}]}, token)
    joins.append(j)
    print(f"  family {n}: {kg} kg, share {j['shareAmount']} KZT, social discount {j['items'][0]['discountAmount']} KZT")

step("Families pay (Kaspi sandbox); every payment is reported twice")
for n, (token, j) in enumerate(zip(families, joins), 1):
    url = f"/api/payments/{j['payment']['providerRef']}/sandbox-pay"
    first, second = call("POST", url, {}, token), call("POST", url, {}, token)
    p = call("GET", f"/api/pools/{pool['id']}", token=token)
    print(f"  family {n}: {first['result']}, repeat: {second['result']}; collected {p['progressPct']} %, status {p['status']}")

step("The supplier sees one combined order")
order = next(o for o in call("GET", "/api/supplier/orders", token=supplier) if o["poolId"] == pool["id"])
print(f"  order #{order['id']}: {order['items'][0]['qty']} kg, total {order['total']} KZT; sum of shares {sum(j['shareAmount'] for j in joins)} KZT")
call("POST", f"/api/supplier/orders/{order['id']}/confirm", {}, supplier)
call("POST", f"/api/supplier/orders/{order['id']}/deliver", {}, supplier)
print("  confirmed and delivered")

step("The organiser scans the families' QR codes")
for n, token in enumerate(families, 1):
    mine = next(p for p in call("GET", "/api/me/participations", token=token) if p["pool"]["id"] == pool["id"])
    print(f"  family {n}: {call('POST', '/api/pools/handover', {'pickupToken': mine['pickupToken']}, organiser)['status']}")

step("Notifications of family 2 (the app speaks Russian and Kazakh)")
for note in reversed(call("GET", "/api/me/notifications", token=families[1])[:2]):
    print("   ru:", note["textRu"])
    print("   kk:", note["textKk"])