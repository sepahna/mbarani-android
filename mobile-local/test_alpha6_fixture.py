import base64
import unittest
from fastapi.testclient import TestClient
import alpha6_fixture as fixture


class Alpha6Contract(unittest.TestCase):
    def setUp(self):
        fixture.reset_fixture()
        self.client = TestClient(fixture.app, base_url="http://testserver/")

    def login(self, mobile="09120000001", password="synthetic-only-1"):
        response = self.client.post("api/alpha6/login", json={"mobile": mobile, "password": password})
        self.assertEqual(response.status_code, 200)
        data = response.json()
        return {"Authorization": "Bearer " + data["access_token"]}, data

    def test_alpha6_card_checkout_coupon_receipt_approval_delivery(self):
        headers, _ = self.login()
        self.assertEqual(self.client.get("api/alpha6/features").json()["checkout"], True)
        self.assertEqual(self.client.get("api/alpha61/features").status_code, 200)
        quote = self.client.post("api/alpha6/coupons/check", headers=headers,
                                 json={"plan_id": 1, "code": "TEST10"})
        self.assertEqual(quote.json(), {"price_after": 450_000})
        self.assertEqual(self.client.post("api/alpha6/coupons/check", headers=headers,
            json={"plan_id": 1, "code": "NOTREAL"}).status_code, 422)
        form = {"request_id": "purchase-alpha8-001", "plan_id": "1", "payment_method": "card",
                "coupon_code": "TEST10", "receipt_note": "synthetic transfer"}
        order_id = self.client.post("api/alpha6/checkout", headers=headers, data=form,
                                    files={"receipt": ("receipt.png", b"synthetic-png", "image/png")}).json()["id"]
        retry = self.client.post("api/alpha6/checkout", headers=headers, data=form,
                                 files={"receipt": ("receipt.png", b"synthetic-png", "image/png")})
        self.assertEqual(retry.json()["id"], order_id)
        self.assertEqual(self.client.get("api/alpha6/orders", headers=headers).json()[0]["status"], "pending")
        self.assertEqual(self.client.post(f"api/alpha6/checkout", headers=headers,
            data={**form, "coupon_code": ""}).status_code, 409)
        fixture.AUTO_APPROVE = True
        self.assertEqual(self.client.post(f"__test__/approve/{order_id}").json()["status"], "approved")
        order = self.client.get("api/alpha6/orders", headers=headers).json()[0]
        self.assertEqual(order["issued"], "true")
        self.assertTrue(self.client.get(f"api/alpha6/orders/{order_id}/usage", headers=headers).json()["live"])
        delivered = self.client.get(f"api/alpha6/orders/{order_id}/delivery", headers=headers).json()
        self.assertEqual(delivered["url"], f"http://127.0.0.1:18332/sub/{order_id}")
        encoded = self.client.get(f"sub/{order_id}").text
        self.assertIn(f"synthetic-alpha6-{order_id}", base64.b64decode(encoded).decode())

    def test_wallet_and_owner_scope(self):
        first, _ = self.login()
        second, _ = self.login("09120000002", "synthetic-only-2")
        wallet = self.client.post("api/alpha6/checkout", headers=first, data={
            "request_id": "wallet-alpha8-001", "plan_id": "1", "payment_method": "wallet", "coupon_code": ""})
        self.assertEqual(wallet.status_code, 200)
        order_id = wallet.json()["id"]
        self.assertEqual(len(fixture.ORDERS), 1)
        self.assertEqual(self.client.get("api/alpha6/orders", headers=second).json(), [])
        self.assertEqual(self.client.get(f"api/alpha6/orders/{order_id}/delivery", headers=second).status_code, 404)
        self.assertEqual(self.client.get("api/alpha6/orders/{}/delivery".format(order_id), headers=first).status_code, 200)

    def test_renewal_updates_owned_order_without_new_order(self):
        first, _ = self.login()
        order_id = self.client.post("api/alpha6/checkout", headers=first, data={
            "request_id": "wallet-alpha8-002", "plan_id": "1", "payment_method": "wallet", "coupon_code": ""}).json()["id"]
        before = len(fixture.ORDERS)
        response = self.client.post(f"api/alpha6/orders/{order_id}/renew", headers=first, data={
            "request_id": "renew-alpha8-001", "payment_method": "wallet", "coupon_code": ""})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["id"], order_id)
        self.assertEqual(len(fixture.ORDERS), before)
        self.assertEqual(self.client.get("api/alpha6/orders", headers=first).json()[0]["id"], str(order_id))
        card_renewal = self.client.post(f"api/alpha6/orders/{order_id}/renew", headers=first, data={
            "request_id": "renew-alpha8-card-001", "payment_method": "card",
            "receipt_note": "synthetic transfer"})
        self.assertEqual(card_renewal.json(), {"id": order_id, "status": "pending"})
        current = self.client.get("api/alpha6/orders", headers=first).json()
        self.assertEqual(len(current), before)
        self.assertEqual(current[0]["id"], str(order_id))
        self.assertEqual(current[0]["status"], "approved")
        self.assertEqual(current[0]["issued"], "true")
        fixture.AUTO_APPROVE = True
        approved = self.client.post("__test__/approve-renewal/renew-alpha8-card-001")
        self.assertEqual(approved.json(), {"id": order_id, "status": "approved"})
        self.assertEqual(len(self.client.get("api/alpha6/orders", headers=first).json()), before)
        second, _ = self.login("09120000002", "synthetic-only-2")
        self.assertEqual(self.client.post(f"api/alpha6/orders/{order_id}/renew", headers=second, data={
            "request_id": "renew-alpha8-foreign", "payment_method": "wallet"}).status_code, 404)

    def test_fail_closed_and_approval_is_test_only(self):
        self.assertEqual(self.client.get("api/alpha6/orders").status_code, 401)
        self.assertEqual(self.client.post("__test__/approve/900001").status_code, 404)
        self.assertEqual(self.client.post("api/alpha6/login", json={"mobile": "09120000001", "password": "wrong"}).status_code, 401)


if __name__ == "__main__":
    unittest.main()
