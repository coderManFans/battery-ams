"""Run only against a disposable local Compose demo (tenant 1 seeded model)."""
import json
import time
import uuid
from urllib.request import Request, urlopen
from urllib.error import HTTPError

def api(port, path, body=None):
    request = Request(f"http://127.0.0.1:{port}/api/v1/{path}",
                      data=None if body is None else json.dumps(body).encode(),
                      headers={"Content-Type": "application/json"})
    try:
        with urlopen(request, timeout=10) as response:
            return json.load(response)["data"]
    except HTTPError as exc:
        raise RuntimeError(f"{request.method} {request.full_url}: HTTP {exc.code}: {exc.read().decode(errors='replace')}") from exc

def wait_asset(asset, location, version):
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        row = api(8081, f"assets/{asset}?tenantId=1")
        if (row["status"] == "AVAILABLE" and row.get("locationId") == location
                and row["version"] == version
                and row.get("locationType") == ("WAREHOUSE" if location else None)):
            return
        time.sleep(2)
    raise AssertionError(f"Asset projection timeout: {row}")

def main():
    suffix = uuid.uuid4().hex[:12]
    warehouses = []
    for n in (1, 2):
        w = api(8082, "warehouses", dict(tenantId=1, warehouseCode=f"IT-{suffix}-{n}", name="CI warehouse"))["id"]
        loc = api(8082, f"warehouses/{w}/locations", dict(tenantId=1, locationCode="IT", name="CI location"))["id"]
        warehouses.append((w, loc))
    (w1,l1),(w2,l2)=warehouses
    for reserved in (False, True):
        code = f"IT-{suffix}-{int(reserved)}"
        asset = api(8081, "assets", dict(tenantId=1,batteryCode=code,serialNo=code,modelCode="LFP-52",ownerOrgId=1,soc=80,soh=99))["id"]
        api(8082,"warehouses/inbound",dict(tenantId=1,warehouseId=w1,locationId=l1,operatorId=1,items=[dict(batteryId=asset,batteryCode=code,modelCode="LFP-52")]))
        wait_asset(asset,w1,1)
        api(8082,"warehouses/transfer",dict(tenantId=1,fromWarehouseId=w1,toWarehouseId=w2,toLocationId=l2,operatorId=1,batteryCodes=[code]))
        wait_asset(asset,w2,2)
        body=dict(tenantId=1,warehouseId=w2,operatorId=1,batteryCodes=[code])
        if reserved:
            reservation=api(8082,"warehouses/reservations",body)["reservationNo"]
            api(8082,f"warehouses/reservations/{reservation}/dispatch",dict(tenantId=1,operatorId=1))
        else:
            api(8082,"warehouses/outbound",body)
        wait_asset(asset,None,3)
        rows=api(8082,f"warehouses/inventory?tenantId=1&warehouseId={w2}")
        assert any(row["batteryCode"]==code and row["status"]=="DISPATCHED" for row in rows), rows
        print("PASS",code,"reserved dispatch" if reserved else "direct dispatch",flush=True)

if __name__ == "__main__":
    main()
