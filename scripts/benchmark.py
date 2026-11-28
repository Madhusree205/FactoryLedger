#!/usr/bin/env python3
"""Runs the section 5 benchmark end to end against a running server, through the real HTTP API and real logins.

    python3 scripts/benchmark.py [http://localhost:8080]

It resets the database to the benchmark master data first, then performs steps 1-9 and checks every expected result.
Needs only the Python standard library.
"""
import json
import sys
import urllib.error
import urllib.request
from datetime import date

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8082").rstrip("/") + "/api"
passed = failed = 0


def call(method, path, body=None, token=None, expect=None):
    req = urllib.request.Request(BASE + path, method=method, data=None if body is None else json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json", **({"Authorization": "Bearer " + token} if token else {})})
    try:
        with urllib.request.urlopen(req) as r:
            raw = r.read()
            status = r.status
    except urllib.error.HTTPError as e:
        raw, status = e.read(), e.code
    data = json.loads(raw) if raw and raw[:1] in b"[{" else raw
    if expect is not None and status != expect:
        raise SystemExit(f"{method} {path} returned {status}, expected {expect}: {data}")
    return status, data


def login(user, pw):
    return call("POST", "/auth/login", {"username": user, "password": pw}, expect=200)[1]["token"]


def check(name, expected, actual):
    global passed, failed
    try:
        ok = abs(float(expected) - float(actual)) < 0.0005
    except (TypeError, ValueError):
        ok = str(expected) == str(actual)
    passed, failed = (passed + 1, failed) if ok else (passed, failed + 1)
    print(f"  {'PASS' if ok else 'FAIL'}  {name}: {actual}" + ("" if ok else f"   (expected {expected})"))


admin = login("admin", "admin123")
call("POST", "/admin/reset", token=admin, expect=200)
admin, prod = login("admin", "admin123"), login("prod", "prod123")
sa, sb = login("salesA", "sales123"), login("salesB", "sales123")
acc, owner = login("accountant", "acc123"), login("owner", "owner123")

items = {i["code"]: i for i in call("GET", "/masters/items", token=admin)[1]}
fid = lambda code: items[code]["id"]
bal = lambda code: next(b["qty"] for b in call("GET", "/stock/balances", token=prod)[1] if b["code"] == code)
customers = {c["name"]: c["id"] for c in call("GET", "/masters/customers", token=admin)[1]}

print("Role checks")
check("salesman cannot approve orders", 403, call("POST", "/orders/1/approve", token=sa)[0])
check("production cannot raise invoices", 403, call("POST", "/orders/1/invoice", token=prod)[0])
check("accountant cannot record production", 403, call("POST", "/production/runs", {"productId": 1}, token=acc)[0])
check("no token is refused", 401, call("GET", "/orders")[0])

print("1. Purchase 60 kg flour at 45")
suppliers = call("GET", "/masters/suppliers", token=prod)[1]
call("POST", "/purchases", {"supplierId": suppliers[0]["id"], "supplierInvoiceNo": "SLM-101", "lines": [{"itemId": fid("RM-FLOUR"), "qty": 60, "unit": "KG", "rate": 45, "gstRate": 0}]}, prod, 200)

print("2. Start run: 40 kg flour, 10.5 L oil, 1.2 kg spice mix")
run = call("POST", "/production/runs", {"productId": fid("FG-MURUKKU200"), "batches": 1, "issues": [
    {"itemId": fid("RM-FLOUR"), "qty": 40, "unit": "KG"}, {"itemId": fid("RM-OIL"), "qty": 10.5, "unit": "L"}, {"itemId": fid("RM-SPICE"), "qty": 1.2, "unit": "KG"}]}, prod, 200)[1]
oil = next(l for l in run["lines"] if l["item_name"] == "Cooking oil")
check("expected output", 200, run["expected_output"])
check("oil consumption variance %", 5, oil["variance_pct"])
check("oil flagged", True, oil["flagged"])

print("3. Complete: 188 good packets, 6 pouches damaged, 9 cartons")
run = call("POST", f"/production/runs/{run['id']}/complete", {"goodPackets": 188, "damagedPouches": 6, "packaging": [{"itemId": fid("PK-CARTON20"), "qty": 9, "unit": "PCS"}]}, prod, 200)[1]
check("flour closing balance", 120, bal("RM-FLOUR"))
check("oil closing balance", 19.5, bal("RM-OIL"))
check("pouches closing balance", 306, bal("PK-POUCH200"))
check("finished goods after run", 238, bal("FG-MURUKKU200"))
check("yield variance %", -6, run["yield_variance_pct"])
check("yield flagged", True, run["yield_flagged"])

print("4-5. Salesman A orders 150 for Retailer A; admin approves, invoices, dispatches")
order = call("POST", "/orders", {"clientUuid": "bench-A", "customerId": customers["Retailer A"], "lines": [{"itemId": fid("FG-MURUKKU200"), "qty": 150}]}, sa, 200)[1]
call("POST", f"/orders/{order['id']}/approve", token=admin, expect=200)
inv = call("POST", f"/orders/{order['id']}/invoice", token=admin, expect=200)[1]
check("invoice taxable value", 7500, inv["taxable_value"])
check("invoice CGST", 187.5, inv["cgst"])
check("invoice SGST", 187.5, inv["sgst"])
check("invoice total", 7875, inv["total"])
call("POST", f"/invoices/{inv['id']}/dispatch", token=admin, expect=200)
check("finished goods after Retailer A dispatch", 88, bal("FG-MURUKKU200"))
status, pdf = call("GET", f"/invoices/{inv['id']}/pdf", token=admin)
check("invoice PDF is served", 200, status)

print("6. Salesman B orders 120 for Distributor B (Karnataka): stock is short")
order_b = call("POST", "/orders", {"clientUuid": "bench-B", "customerId": customers["Distributor B"], "lines": [{"itemId": fid("FG-MURUKKU200"), "qty": 120}]}, sb, 200)[1]
check("shortage shown on the order", 32, order_b["shortages"][0]["shortage"])
status, body = call("POST", f"/orders/{order_b['id']}/approve", token=admin)
check("approval is blocked while stock is short", 409, status)
check("shortage reported in the refusal", 32, body["details"]["shortages"][0]["shortage"])
call("POST", f"/orders/{order_b['id']}/approve?allowShortage=true", token=admin, expect=200)
inv_b = call("POST", f"/orders/{order_b['id']}/invoice", token=admin, expect=200)[1]
check("inter-state invoice uses IGST", 300, inv_b["igst"])
check("inter-state invoice has no CGST", 0, inv_b["cgst"])
check("dispatch is blocked while stock is short", 409, call("POST", f"/invoices/{inv_b['id']}/dispatch", token=admin)[0])
check("finished goods untouched by the blocked dispatch", 88, bal("FG-MURUKKU200"))

print("7. Payment of 4000 from Retailer A")
pay = call("POST", "/payments", {"invoiceId": inv["id"], "amount": 4000, "mode": "UPI", "reference": "UPI-4000"}, admin, 200)[1]
check("Retailer A outstanding", 3875, pay["customer_outstanding"])

print("8. Labour 1200 and gas/power 600, then cost per packet")
run = call("PUT", f"/production/runs/{run['id']}/overheads", {"labour": 1200, "power": 600}, prod, 200)[1]
check("material cost (weighted average)", 4055, run["material_cost"])
check("total cost", 5855, run["total_cost"])
check("cost per packet (5855 / 188 = 31.1436)", 31.1436, run["cost_per_packet"])
check("margin per packet", 18.86, run["margin_per_packet"])

print("9. Month reports")
for name in call("GET", "/reports", token=acc, expect=200)[1]:
    status, data = call("GET", f"/reports/{name}", token=acc)
    check(f"report {name} ({len(data['rows'])} rows)", 200, status)
    for fmt in ("csv", "xlsx", "pdf"):
        check(f"  export {name} as {fmt}", 200, call("GET", f"/reports/{name}?format={fmt}", token=acc)[0])
check("ledger reconciles with balances", True, call("GET", "/admin/reconcile", token=admin)[1]["ok"])
dash = call("GET", "/dashboard", token=owner, expect=200)[1]
check("owner dashboard outstanding", 3875, dash["outstanding_total"])

print(f"\n{passed} passed, {failed} failed")
sys.exit(1 if failed else 0)
