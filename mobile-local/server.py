"""Single-process loopback fixture. No integrations or durable accounts."""
import hashlib
import secrets
import time
from collections import deque
from typing import Literal, Generic, TypeVar

from fastapi import FastAPI, Request, Response, HTTPException, Depends, Query
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from fastapi.security import HTTPBearer
from pydantic import BaseModel, ConfigDict, SecretStr
from starlette.exceptions import HTTPException as HTTPError

prefix = "/api/mobile/v1"
app = FastAPI(title="Barani Mobile Fixture", version="1.0", docs_url=None, redoc_url=None)
sessions = {}
attempts = deque()
clock = time.monotonic
bearer = HTTPBearer(auto_error=False)


class Login(BaseModel):
    model_config = ConfigDict(extra="forbid")
    identity: Literal["FIRST", "SECOND"]
    password: SecretStr


class Refresh(BaseModel):
    model_config = ConfigDict(extra="forbid")
    refresh_token: SecretStr


class Tokens(BaseModel):
    access_token: str
    refresh_token: str
    expires_in: int
    refresh_expires_in: int


class Plan(BaseModel):
    id: str
    category: Literal["EVERYDAY", "EXTENDED"]
    bytes: int
    amount: int
    currency: Literal["IRR"] = "IRR"


class Notice(BaseModel):
    id: str
    text: str


class Bootstrap(BaseModel):
    plans: list[Plan]
    banners: list[Notice]
    announcements: list[Notice]


class Account(BaseModel):
    id: str


class Subscription(BaseModel):
    remaining_bytes: int
    expires_at: str


class Ticket(BaseModel):
    id: str
    topic: Literal["CONNECTION", "APP_SETTINGS", "PLAN_DETAILS"]
    status: Literal["OPEN", "CLOSED"]


content = Bootstrap(plans=[
    Plan(id=str(i), category=c, bytes=g*10**9, amount=a)
    for i, (c, g, a) in enumerate([("EVERYDAY",5,550000), ("EVERYDAY",20,1250000),
                                  ("EXTENDED",50,2500000)], 1)],
    banners=[Notice(id="demo", text="Demo")],
    announcements=[Notice(id="local", text="Local fixture")])


@app.middleware("http")
async def local(request: Request, call_next):
    if request.client.host not in ("127.0.0.1", "::1", "testclient"):
        return Response(status_code=403)
    response = await call_next(request)
    response.headers["Cache-Control"] = "no-store"
    return response


@app.exception_handler(HTTPError)
@app.exception_handler(RequestValidationError)
async def error(request, exc):
    status = getattr(exc, "status_code", 422)
    code = {401:"unauthorized", 429:"rate_limited", 422:"invalid_input"}.get(status,"unavailable")
    return JSONResponse(dict(code=code, message="Request rejected", request_id=secrets.token_hex(8)), status)


def digest(value):
    return hashlib.sha256(value.encode()).digest()


def issue(identity, end, used):
    access, refresh = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    now = clock()
    ttl = min(90, int(end-now))
    if ttl < 1:
        raise HTTPException(401)
    sessions[digest(refresh)] = (identity, digest(access), now+ttl, end, used)
    return Tokens(access_token=access, refresh_token=refresh, expires_in=ttl,
                  refresh_expires_in=int(end-now))


def purge():
    for key, row in list(sessions.items()):
        if clock() >= row[3]:
            del sessions[key]


@app.post(prefix+"/auth/login")
async def login(data: Login) -> Tokens:
    purge()
    while attempts and attempts[0] <= clock()-60:
        attempts.popleft()
    if len(attempts) >= 10:
        raise HTTPException(429)
    attempts.append(clock())
    if not secrets.compare_digest(data.password.get_secret_value().encode(), b"fixture-only"):
        raise HTTPException(401)
    return issue(data.identity, clock()+600, set())


@app.post(prefix+"/auth/refresh")
async def refresh(data: Refresh) -> Tokens:
    purge()
    key = digest(data.refresh_token.get_secret_value())
    row = sessions.pop(key, None)
    if not row:
        for active, session in list(sessions.items()):
            if key in session[4]:
                del sessions[active]
        raise HTTPException(401)
    if len(row[4]) >= 32:
        raise HTTPException(401)
    return issue(row[0], row[3], row[4] | {key})


@app.post(prefix+"/auth/logout", status_code=204)
async def logout(data: Refresh):
    sessions.pop(digest(data.refresh_token.get_secret_value()), None)
    return Response(status_code=204)


async def owner(auth=Depends(bearer)):
    purge()
    if auth:
        for identity, key, until, _, _ in sessions.values():
            if secrets.compare_digest(key, digest(auth.credentials)) and clock() < until:
                return identity
    raise HTTPException(401)


@app.get(prefix+"/bootstrap")
async def bootstrap() -> Bootstrap:
    return content


@app.get(prefix+"/me")
async def me(user=Depends(owner)) -> Account:
    return Account(id="DEMO-001" if user=="FIRST" else "DEMO-002")


@app.get(prefix+"/subscription")
async def subscription(user=Depends(owner)) -> Subscription:
    return Subscription(remaining_bytes=(12 if user=="FIRST" else 31)*10**9,
                        expires_at="2030-01-01T00:00:00Z")


T = TypeVar("T")


class Page(BaseModel, Generic[T]):
    items: list[T]
    next_cursor: int | None


def page(items, cursor: int = 0, limit: int = 20):
    end = cursor+limit
    return dict(items=items[cursor:end], next_cursor=end if end<len(items) else None)


def paging(cursor: int=Query(0,ge=0), limit: int=Query(20,ge=1,le=50)):
    return dict(cursor=cursor, limit=limit)


@app.get(prefix+"/tickets")
async def tickets(user=Depends(owner), args=Depends(paging)) -> Page[Ticket]:
    rows = ([Ticket(id="T1", topic="CONNECTION", status="OPEN"),
             Ticket(id="T2", topic="APP_SETTINGS", status="CLOSED")] if user=="FIRST"
            else [Ticket(id="T3", topic="PLAN_DETAILS", status="OPEN")])
    return page(rows, **args)


@app.get(prefix+"/plans")
async def plans(args=Depends(paging)) -> Page[Plan]:
    return page(content.plans, **args)


@app.get(prefix+"/plan-categories")
async def plan_categories(args=Depends(paging)) -> Page[str]:
    return page(["EVERYDAY","EXTENDED"], **args)


@app.get(prefix+"/banners")
async def banners(args=Depends(paging)) -> Page[Notice]:
    return page(content.banners, **args)


@app.get(prefix+"/announcements")
async def announcements(args=Depends(paging)) -> Page[Notice]:
    return page(content.announcements, **args)


# Synthetic checkout only. Approval is an in-process test operation.
class Checkout(BaseModel):
    model_config = ConfigDict(extra="forbid")
    request_id: str
    plan_id: str
    coupon: Literal["", "TEST10"] = ""
    renewal: str | None = None
    payment: Literal["card", "wallet"] = "card"


checkouts = {}
fixture_balances = {}
fixture_events = {}


def record_change(user, order):
    events = fixture_events.setdefault(user, [])
    events.append(dict(cursor=len(events) + 1, order_id=order["id"], status=order["status"],
                       kind="order.ready" if order["status"] == "issued" else "orders.changed"))


@app.get(prefix + "/orders/events")
async def order_events(after: int = Query(0, ge=0), user=Depends(owner)):
    events = fixture_events.get(user, [])
    return dict(items=events[after:after + 50])


@app.get(prefix + "/wallet")
async def wallet(user=Depends(owner)):
    entries = [dict(order_id=oid, debit=row["order"]["amount"], remaining=row["order"]["remaining"])
               for oid, row in reversed(checkouts.items())
               if row["owner"] == user and row["input"].payment == "wallet"]
    return dict(balance=fixture_balances.get(user, 0), entries=entries)


def owned_order(user, order_id):
    row = checkouts.get(order_id)
    if not row or row["owner"] != user:
        raise HTTPException(404)
    return row


@app.post(prefix + "/checkout")
async def checkout(data: Checkout, user=Depends(owner)):
    if not 8 <= len(data.request_id) <= 64:
        raise HTTPException(422)
    key = hashlib.sha256(f"{user}:{data.request_id}".encode()).hexdigest()
    if key in checkouts:
        if checkouts[key]["input"] != data:
            raise HTTPException(409)
        return checkouts[key]["order"]
    plan = next((p for p in content.plans if p.id == data.plan_id), None)
    if not plan:
        raise HTTPException(422)
    if data.renewal is not None and owned_order(user, data.renewal)["order"]["status"] != "issued":
        raise HTTPException(409)
    amount = plan.amount * (90 if data.coupon else 100) // 100
    order = dict(id=key, amount=amount, status="awaiting_receipt")
    # No await between balance check, debit and idempotency record.
    if data.payment == "wallet":
        balance = fixture_balances.get(user, 0)
        if amount <= 0 or balance < amount:
            raise HTTPException(409)
        fixture_balances[user] = balance - amount
        order.update(status="issued", subscription="https://fixture.invalid/sub/" + key,
                     remaining=balance - amount)
    checkouts[key] = dict(owner=user, input=data, order=order)
    record_change(user, order)
    return order


@app.post(prefix + "/checkout/{oid}/receipt")
async def submit_receipt(oid: str, request: Request, user=Depends(owner)):
    data = await request.body()
    if data != b"fixture-transfer-confirmation":
        raise HTTPException(422)
    row = owned_order(user, oid)
    if row["input"].payment != "card":
        raise HTTPException(409)
    order = row["order"]
    if order["status"] == "awaiting_receipt":
        order["status"] = "pending"
        record_change(user, order)
    return order


def approve_test_transfer(oid):
    order = checkouts[oid]["order"]
    if order["status"] != "pending":
        raise ValueError("Missing pending transfer")
    order.update(status="issued", subscription="https://fixture.invalid/sub/" + oid)
    record_change(checkouts[oid]["owner"], order)


@app.get(prefix + "/checkout/{oid}")
async def checkout_status(oid: str, user=Depends(owner)):
    return owned_order(user, oid)["order"]


if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="127.0.0.1", port=18331, access_log=False)
