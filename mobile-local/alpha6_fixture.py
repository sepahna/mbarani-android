"""Loopback-only fake for the Android alpha6 account contract; no site integrations."""
from datetime import datetime, timezone
import base64
import hashlib
import os
import secrets
from typing import Annotated

from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import PlainTextResponse, Response

app = FastAPI(title="Synthetic alpha6 Android fixture", docs_url=None, redoc_url=None)
USERS = {
    "09120000001": {"id": 71001, "password": "synthetic-only-1", "name": "Alpha Tester One", "wallet": 5_000_000},
    "09120000002": {"id": 71002, "password": "synthetic-only-2", "name": "Alpha Tester Two", "wallet": 1_000_000},
}
PLANS = {1: {"id": 1, "name": "Synthetic 10 GB", "amount": 500_000, "volume_gb": 10.0}}
SESSIONS = {}
ORDERS = {}
IDEMPOTENCY = {}
RENEWALS = {}
CHARGES = {uid: [] for uid in (71001, 71002)}
NEXT_ORDER = 900001
AUTO_APPROVE = os.environ.get("BARANI_ALPHA6_FIXTURE_AUTO_APPROVE") == "1"


def reset_fixture(auto_approve=False):
    global NEXT_ORDER, AUTO_APPROVE
    SESSIONS.clear(); ORDERS.clear(); IDEMPOTENCY.clear(); RENEWALS.clear()
    for user in USERS.values():
        user["wallet"] = 5_000_000 if user["id"] == 71001 else 1_000_000
    for rows in CHARGES.values(): rows.clear()
    NEXT_ORDER = 900001
    AUTO_APPROVE = auto_approve


def token():
    return secrets.token_urlsafe(36)


def owner(request: Request):
    auth = request.headers.get("authorization", "")
    value = auth.removeprefix("Bearer ")
    row = SESSIONS.get(value)
    if not row:
        raise HTTPException(401)
    return row


def order_row(order):
    return {"id": str(order["id"]), "user_id": str(order["user_id"]),
            "plan_name": order["plan_name"], "created_at": order["created_at"],
            "amount": str(order["amount"]), "status": order["status"],
            "provision_status": "issued" if order["issued"] else order["status"],
            "config_disabled": "0", "issued": "true" if order["issued"] else "false",
            "provision_client": "fixture-client" if order["issued"] else "",
            "volume_gb": str(order["volume_gb"])}


def owned(order_id, uid):
    order = ORDERS.get(order_id)
    if order is None or order["user_id"] != uid:
        raise HTTPException(404)
    return order


@app.middleware("http")
async def loopback_only(request: Request, call_next):
    if request.client is None or request.client.host not in {"127.0.0.1", "::1", "testclient"}:
        return Response(status_code=403)
    response = await call_next(request)
    response.headers["Cache-Control"] = "no-store"
    return response


@app.get("/api/alpha6/features")
async def features():
    return {"register": False, "reset": False, "commerce": True, "checkout": True, "renewal": True}


@app.get("/api/alpha61/features")
async def features61():
    return {"email": False, "sms": False}


@app.post("/api/alpha6/login")
async def login(request: Request):
    data = await request.json()
    mobile = data.get("mobile", "")
    user = USERS.get(mobile)
    if not user or data.get("password") != user["password"]:
        raise HTTPException(401)
    access, refresh = token(), token()
    SESSIONS[access] = {"uid": user["id"], "refresh": refresh}
    SESSIONS[refresh] = {"uid": user["id"], "refresh": refresh, "refresh_only": True}
    return {"access_token": access, "refresh_token": refresh, "expires_in": 180}


@app.post("/api/alpha6/refresh")
async def refresh(request: Request):
    data = await request.json()
    old = SESSIONS.pop(data.get("refresh_token", ""), None)
    if not old or not old.get("refresh_only"):
        raise HTTPException(401)
    access, new_refresh = token(), token()
    SESSIONS[access] = {"uid": old["uid"], "refresh": new_refresh}
    SESSIONS[new_refresh] = {"uid": old["uid"], "refresh": new_refresh, "refresh_only": True}
    return {"access_token": access, "refresh_token": new_refresh, "expires_in": 180}


@app.post("/api/alpha6/logout")
async def logout(request: Request):
    data = await request.json()
    refresh_value = data.get("refresh_token", "")
    for key, row in list(SESSIONS.items()):
        if row.get("refresh") == refresh_value:
            SESSIONS.pop(key, None)
    return {"ok": True}


@app.get("/api/alpha6/me")
async def me(request: Request):
    session = owner(request)
    user = next(x for x in USERS.values() if x["id"] == session["uid"])
    return {"id": user["id"], "role": "user", "name": user["name"],
            "mobile": next(k for k, v in USERS.items() if v is user), "wallet_balance": user["wallet"]}


@app.get("/api/alpha6/orders")
async def orders(request: Request):
    uid = owner(request)["uid"]
    return [order_row(x) for x in ORDERS.values() if x["user_id"] == uid]


@app.get("/api/alpha6/tickets")
async def tickets(request: Request):
    owner(request)
    return []


@app.get("/api/alpha61/profile/email")
async def profile_email(request: Request):
    owner(request)
    return {"mobile_verified": True, "email": "", "verified": False}


@app.get("/api/alpha6/wallet")
async def wallet(request: Request):
    uid = owner(request)["uid"]
    user = next(x for x in USERS.values() if x["id"] == uid)
    return {"balance": user["wallet"], "charges": CHARGES[uid]}


@app.post("/api/alpha6/coupons/check")
async def coupon_quote(request: Request):
    owner(request)
    data = await request.json()
    plan = PLANS.get(int(data.get("plan_id", 0)))
    if not plan or data.get("code") != "TEST10":
        raise HTTPException(422)
    return {"price_after": plan["amount"] * 90 // 100}


@app.post("/api/alpha6/checkout")
async def checkout(request: Request,
                   request_id: Annotated[str, Form()], plan_id: Annotated[int, Form()],
                   payment_method: Annotated[str, Form()], coupon_code: Annotated[str, Form()] = "",
                   receipt_note: Annotated[str, Form()] = "",
                   receipt: Annotated[UploadFile | None, File()] = None):
    global NEXT_ORDER
    uid = owner(request)["uid"]
    if len(request_id) < 8 or payment_method not in {"card", "wallet"}:
        raise HTTPException(422)
    plan = PLANS.get(plan_id)
    if not plan or coupon_code not in {"", "TEST10"}:
        raise HTTPException(422)
    idem = (uid, request_id)
    raw_receipt = b""
    if receipt is not None:
        if receipt.content_type not in {"image/png", "image/jpeg"}:
            raise HTTPException(415)
        raw_receipt = await receipt.read(5 * 1024 * 1024 + 1)
        if not raw_receipt or len(raw_receipt) > 5 * 1024 * 1024:
            raise HTTPException(413)
    amount = plan["amount"] * (90 if coupon_code else 100) // 100
    signature = hashlib.sha256(f"{plan_id}|{payment_method}|{coupon_code}|{receipt_note}|{hashlib.sha256(raw_receipt).hexdigest()}".encode()).hexdigest()
    if idem in IDEMPOTENCY:
        previous_sig, order_id = IDEMPOTENCY[idem]
        if previous_sig != signature:
            raise HTTPException(409)
        return {"id": order_id}
    user = next(x for x in USERS.values() if x["id"] == uid)
    if payment_method == "wallet":
        if user["wallet"] < amount:
            raise HTTPException(409)
        user["wallet"] -= amount
    now = datetime.now(timezone.utc).isoformat()
    order = {"id": NEXT_ORDER, "user_id": uid, "plan_name": plan["name"], "created_at": now,
             "amount": amount, "volume_gb": plan["volume_gb"], "status": "pending",
             "issued": False, "receipt": bool(raw_receipt or receipt_note), "usage": None}
    NEXT_ORDER += 1
    if payment_method == "wallet" or (AUTO_APPROVE and order["receipt"]):
        order.update(status="approved", issued=True,
                     usage={"order_id": str(order["id"]), "live": "true", "used_bytes": "0",
                            "remaining_bytes": str(int(plan["volume_gb"] * 1_000_000_000)),
                            "limit_bytes": str(int(plan["volume_gb"] * 1_000_000_000)),
                            "expires_at": "2030-01-01", "enable": "true"})
    ORDERS[order["id"]] = order
    IDEMPOTENCY[idem] = (signature, order["id"])
    return {"id": order["id"]}


@app.post("/__test__/approve/{order_id}")
async def approve_for_test(order_id: int, request: Request):
    if not AUTO_APPROVE:
        raise HTTPException(404)
    order = ORDERS.get(order_id)
    if not order or not order["receipt"] or order["issued"]:
        raise HTTPException(409)
    order.update(status="approved", issued=True,
                 usage={"order_id": str(order_id), "live": "true", "used_bytes": "0",
                        "remaining_bytes": str(int(order["volume_gb"] * 1_000_000_000)),
                        "limit_bytes": str(int(order["volume_gb"] * 1_000_000_000)),
                        "expires_at": "2030-01-01", "enable": "true"})
    return {"status": "approved", "id": order_id}


@app.get("/api/alpha6/orders/{order_id}/usage")
async def usage(order_id: int, request: Request):
    row = owned(order_id, owner(request)["uid"])
    if not row["issued"] or not row["usage"]:
        raise HTTPException(409)
    return row["usage"]


@app.get("/api/alpha6/orders/{order_id}/delivery")
async def delivery(order_id: int, request: Request):
    row = owned(order_id, owner(request)["uid"])
    if not row["issued"]:
        raise HTTPException(409)
    return {"id": order_id, "url": f"http://127.0.0.1:18332/sub/{order_id}"}


@app.get("/sub/{order_id}", response_class=PlainTextResponse)
async def subscription(order_id: int):
    row = ORDERS.get(order_id)
    if not row or not row["issued"]:
        raise HTTPException(404)
    config = f"vless://fixture-{order_id}@127.0.0.1:443?security=none&type=tcp#synthetic-alpha6-{order_id}"
    return base64.b64encode(config.encode()).decode()


@app.post("/api/alpha6/orders/{order_id}/renew")
async def renew(order_id: int, request: Request,
                request_id: Annotated[str, Form()], payment_method: Annotated[str, Form()],
                coupon_code: Annotated[str, Form()] = "", receipt_note: Annotated[str, Form()] = "",
                receipt: Annotated[UploadFile | None, File()] = None):
    uid = owner(request)["uid"]
    row = owned(order_id, uid)
    if not row["issued"] or payment_method not in {"card", "wallet"}:
        raise HTTPException(409)
    raw_receipt = b""
    if receipt is not None:
        if receipt.content_type not in {"image/png", "image/jpeg"}:
            raise HTTPException(415)
        raw_receipt = await receipt.read(5 * 1024 * 1024 + 1)
        if not raw_receipt or len(raw_receipt) > 5 * 1024 * 1024:
            raise HTTPException(413)
    if payment_method == "card" and not (raw_receipt or len(receipt_note) >= 4):
        raise HTTPException(422)
    # Synthetic renewal modifies the existing order record; it never creates another order.
    idem = (uid, "renew:" + request_id)
    if idem in IDEMPOTENCY:
        if IDEMPOTENCY[idem] != (str(order_id), order_id):
            raise HTTPException(409)
        return {"id": order_id, "status": RENEWALS[idem]["status"]}
    user = next(x for x in USERS.values() if x["id"] == uid)
    amount = row["amount"]
    if payment_method == "wallet":
        if user["wallet"] < amount:
            raise HTTPException(409)
        user["wallet"] -= amount
    approved = payment_method == "wallet" or AUTO_APPROVE
    RENEWALS[idem] = {"request_id": request_id, "order_id": order_id, "user_id": uid,
                      "status": "approved" if approved else "pending",
                      "amount": amount, "receipt": bool(raw_receipt or receipt_note)}
    if approved:
        row["renewal_count"] = row.get("renewal_count", 0) + 1
        row["renewed_at"] = datetime.now(timezone.utc).isoformat()
        if row.get("usage"):
            row["usage"]["expires_at"] = "2030-02-01"
    IDEMPOTENCY[idem] = (str(order_id), order_id)
    return {"id": order_id, "status": "approved" if approved else "pending"}


@app.post("/__test__/approve-renewal/{request_id}")
async def approve_renewal_for_test(request_id: str):
    if not AUTO_APPROVE:
        raise HTTPException(404)
    match = next(((key, renewal) for key, renewal in RENEWALS.items()
                  if renewal["request_id"] == request_id), None)
    if not match or match[1]["status"] != "pending":
        raise HTTPException(409)
    _, renewal = match
    renewal["status"] = "approved"
    row = ORDERS[renewal["order_id"]]
    row["renewal_count"] = row.get("renewal_count", 0) + 1
    row["renewed_at"] = datetime.now(timezone.utc).isoformat()
    if row.get("usage"):
        row["usage"]["expires_at"] = "2030-02-01"
    return {"id": renewal["order_id"], "status": "approved"}


if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="127.0.0.1", port=18332, access_log=False)
