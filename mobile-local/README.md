# Alpha 3.1 local contract

Use Python 3.13 in a virtual environment. Install with python -m pip install -r requirements.txt.
Run python -B -m unittest here. Run python -B server.py for loopback on port 18331.
Set BARANI_LOCAL_API=1 for the Android JVM round trip. Use a fresh process for each suite.
The fixture accepts FIRST or SECOND and the public dummy string fixture-only. Never use real credentials.

OpenAPI describes the twelve operations under /api/mobile/v1. The gateway isolates mobile DTOs
from web authentication, orders, admin fields and config URLs. Public bootstrap aggregates
plans and display-only notices. Prices use integer IRR, volume uses decimal bytes, timestamps UTC.
Cursor is an offset in stable fixture order. Errors use code, message and request_id.
All routes return no-store. Only bearer identity selects private data.

Mock is the default. In Debug run adb reverse tcp:18331 tcp:18331 with the local fixture
running, then select Local test API in Services or Account. Use only synthetic credentials.
MainViewModel exposes BridgeResult. Only public content may survive offline. Never supply an origin from user data.
No Android cleartext exception is included. Before real staging, bind a reviewed HTTPS origin
in a separate build, replace demo login with the approved identity provider, use per-device
session families with atomic rotation in shared storage and per-account and IP rate limits.
Access expires after 90 seconds, refresh within 600 seconds absolute, with replay revocation.
Access stays in memory. Refresh is sealed with an Android Keystore AES-GCM key outside backups.
Logout clears local credentials before contacting the fixture. Offline logout leaves server
credentials valid until expiry. No financial, provisioning or tunnel operations are exposed.
