import unittest
from fastapi.testclient import TestClient
import server as s


class Contract(unittest.TestCase):
    def setUp(self):
        self.now = 0
        s.clock = lambda: self.now
        s.sessions.clear()
        s.fixture_events.clear()
        s.attempts.clear()
        self.c = TestClient(s.app, base_url="http://testserver"+s.prefix+"/")

    def login(self, identity="FIRST"):
        return self.c.post("auth/login", json=dict(identity=identity,password="fixture-only")).json()

    def get(self, tokens, path="me"):
        return self.c.get(path, headers={"Authorization":"Bearer "+tokens["access_token"]})

    def test_isolated_card_purchase(self):
        s.checkouts.clear()
        account = self.login()
        other = self.login("SECOND")
        headers = {"Authorization": "Bearer " + account["access_token"]}
        plan = self.c.get("plans").json()["items"][0]
        draft = dict(request_id="purchase-01", plan_id=plan["id"], coupon="TEST10")

        def submit(**changes):
            return self.c.post("checkout", headers=headers, json={**draft, **changes})

        self.assertEqual(submit(amount=1).status_code, 422)
        self.assertEqual(submit(coupon="INVALID").status_code, 422)
        order = submit().json()
        self.assertEqual(order["amount"], plan["amount"] * 9 // 10)
        self.assertEqual(submit().json(), order)
        self.assertEqual(submit(coupon="").status_code, 409)
        path = "checkout/" + order["id"]
        self.assertEqual(self.get(other, path).status_code, 404)
        self.assertNotIn("subscription", self.get(account, path).json())
        for _ in range(2):
            result = self.c.post(path + "/receipt", headers=headers, content=b"fixture-transfer-confirmation")
            self.assertEqual(result.json()["status"], "pending")
        s.approve_test_transfer(order["id"])
        with self.assertRaises(ValueError):
            s.approve_test_transfer(order["id"])
        issued = self.get(account, path).json()
        events = self.get(account, "orders/events").json()["items"]
        self.assertEqual([e["status"] for e in events], ["awaiting_receipt", "pending", "issued"])
        self.assertEqual(self.get(account, "orders/events?after=2").json()["items"], [events[-1]])
        self.assertEqual(events[-1]["kind"], "order.ready")
        self.assertNotIn("subscription", events[-1])
        self.assertEqual(self.get(other, "orders/events").json()["items"], [])
        self.assertTrue(issued["subscription"].startswith("https://fixture.invalid/sub/"))
        second_order = submit(request_id="purchase-02").json()
        self.assertNotEqual(second_order["id"], order["id"])
        self.assertEqual(len(s.checkouts), 2)

    def test_wallet_and_independent_repurchase(self):
        s.checkouts.clear()
        s.fixture_balances.clear()
        self.addCleanup(s.fixture_balances.clear)
        self.addCleanup(s.checkouts.clear)
        first, second = self.login(), self.login("SECOND")
        plan = self.c.get("plans").json()["items"][0]
        price = plan["amount"] * 9 // 10

        def pay(account=first, **changes):
            data = dict(request_id="wallet-001", payment="wallet", coupon="TEST10", plan_id=plan["id"])
            return self.c.post("checkout", headers={"Authorization": "Bearer " + account["access_token"]},
                               json={**data, **changes})

        self.assertEqual(pay().status_code, 409)
        self.assertFalse(s.checkouts)
        s.fixture_balances["FIRST"] = price * 2
        order = pay().json()
        self.assertEqual(order["remaining"], price)
        self.assertEqual(order["status"], "issued")
        self.assertEqual(pay().json(), order)
        self.assertEqual(pay(payment="card").status_code, 409)
        self.assertEqual(pay(second).status_code, 409)
        self.assertEqual(self.c.post("checkout/" + order["id"] + "/receipt",
            headers={"Authorization": "Bearer " + first["access_token"]},
            content=b"fixture-transfer-confirmation").status_code, 409)
        next_order = pay(request_id="wallet-002").json()
        self.assertNotEqual(next_order["id"], order["id"])
        self.assertEqual(next_order["remaining"], 0)
        self.assertEqual(pay(request_id="wallet-003").status_code, 409)
        self.assertEqual(s.fixture_balances["FIRST"], 0)

        ledger = self.get(first, "wallet").json()
        self.assertEqual(ledger["balance"], 0)
        self.assertEqual([row["remaining"] for row in ledger["entries"]], [0, price])
        self.assertEqual(self.get(second, "wallet").json()["entries"], [])

    def test_private_feeds(self):
        for path in ("orders/events", "wallet"):
            self.assertEqual(self.c.get(path).status_code, 401)
        self.assertEqual(self.get(self.login(), "orders/events?after=-1").status_code, 422)

    def test_public(self):
        for path in ["plans","plan-categories","banners","announcements"]:
            self.assertTrue(self.c.get(path).json()["items"])
        self.assertEqual(self.c.get("plans?limit=1").json()["next_cursor"],1)
        self.assertEqual(self.c.get("plans?limit=0").status_code,422)
        self.assertNotIn("token",self.c.get("bootstrap").text)
        self.assertNotEqual(self.c.post("orders").status_code,200)

    def test_private(self):
        a,b = self.login(),self.login("SECOND")
        for path in ["me","tickets","subscription"]:
            self.assertEqual(self.c.get(path).status_code,401)
            self.assertNotEqual(self.get(a,path).json(),self.get(b,path).json())
            self.assertEqual(self.get(a,path).headers["cache-control"],"no-store")
        self.assertEqual(self.get(b,"tickets?user=FIRST").json()["items"][0]["id"],"T3")

    def test_rotation(self):
        a = self.login()
        self.now = 91
        self.assertEqual(self.get(a).status_code,401)
        body = dict(refresh_token=a["refresh_token"])
        b = self.c.post("auth/refresh",json=body).json()
        self.assertEqual(self.get(b).status_code,200)
        self.assertEqual(self.c.post("auth/refresh",json=body).status_code,401)
        self.assertEqual(self.get(b).status_code,401)

    def test_expiry(self):
        a = self.login()
        self.now = 601
        self.assertEqual(self.c.post("auth/refresh",json=dict(refresh_token=a["refresh_token"])).status_code,401)

    def test_logout(self):
        a = self.login()
        for _ in range(2):
            self.assertEqual(self.c.post("auth/logout",json=dict(refresh_token=a["refresh_token"])).status_code,204)
        self.assertEqual(self.get(a).status_code,401)

    def test_throttle(self):
        for _ in range(10):
            self.assertEqual(self.c.post("auth/login",json=dict(identity="FIRST",password="wrong")).status_code,401)
        self.assertEqual(self.login()["code"],"rate_limited")
