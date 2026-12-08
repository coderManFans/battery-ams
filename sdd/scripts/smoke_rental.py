"""Disposable Compose E2E: real rental/asset/warehouse APIs and RocketMQ."""
from smoke_warehouse_asset import api, reject, wait_asset
import time
import uuid
from datetime import date, timedelta
from urllib.request import Request, urlopen
from urllib.error import HTTPError

def wait_rental(ref,status):
    deadline=time.monotonic()+90
    while time.monotonic()<deadline:
        row=api(8086,f"rentals/{ref}?tenantId=1")
        if row["status"]==status:
            return row
        time.sleep(2)
    raise AssertionError(f"Rental did not reach {status}: {row}")

def main():
    suffix=uuid.uuid4().hex[:12]
    warehouses=[]
    for n in (1,2):
        w=api(8082,"warehouses",dict(tenantId=1,warehouseCode=f"RE-{suffix}-{n}",name="Rental CI"))["id"]
        loc=api(8082,f"warehouses/{w}/locations",dict(tenantId=1,locationCode="RE",name="Rental location"))["id"]
        warehouses.append((w,loc))
    (w1,l1),(w2,l2)=warehouses
    code="RE-"+suffix
    asset=api(8081,"assets",dict(tenantId=1,batteryCode=code,serialNo=code,modelCode="LFP-52",ownerOrgId=1,soc=80,soh=99))["id"]
    item=dict(batteryId=asset,batteryCode=code,modelCode="LFP-52")
    req=dict(tenantId=1,requestId="create-"+suffix,batteryId=asset,customerId=1,days=30,operatorId=1)
    api(8082,"warehouses/inbound",dict(tenantId=1,warehouseId=w1,locationId=l1,operatorId=1,items=[item]))
    wait_asset(asset,w1,1)
    reject(8086,"rentals",req,409)
    api(8082,"warehouses/outbound",dict(tenantId=1,warehouseId=w1,operatorId=1,batteryCodes=[code]))
    wait_asset(asset,None,2)
    ref=api(8086,"rentals",req)["rentalRef"]
    active=wait_rental(ref,"ACTIVE")
    assert api(8086,"rentals",req)["rentalRef"]==ref
    reject(8086,"rentals",dict(req,days=31),409)
    reject(8086,"rentals",dict(req,requestId="other-"+suffix),409)
    a=api(8081,f"assets/{asset}?tenantId=1")
    assert a["status"]=="IN_SERVICE" and a["rentalRef"]==ref and a["version"]==3,a
    ret=dict(tenantId=1,warehouseId=w2,locationId=l2,operatorId=1,items=[item])
    reject(8082,"warehouses/returns",ret,409)
    reject(8081,f"assets/{asset}/transitions",dict(tenantId=1,toStatus="FROZEN",reason="test bypass",operatorId=1),409)
    old=date.fromisoformat(active["endDate"][:10])
    renew=dict(tenantId=1,requestId="renew-"+suffix,days=7,operatorId=1)
    renewed=api(8086,f"rentals/{ref}/renewals",renew)
    assert date.fromisoformat(renewed["endDate"][:10])==old+timedelta(days=7),renewed
    assert api(8086,f"rentals/{ref}/renewals",renew)["endDate"]==renewed["endDate"]
    reject(8086,f"rentals/{ref}/renewals",dict(renew,days=8),409)
    terminate=dict(tenantId=1,requestId="end-"+suffix,warehouseId=w2,locationId=l2,operatorId=1)
    reject(8086,f"rentals/{ref}/terminate",dict(terminate,locationId=-1),400)
    api(8086,f"rentals/{ref}/terminate",terminate)
    done=wait_rental(ref,"TERMINATED")
    assert done["returnOrderNo"],done
    assert api(8086,f"rentals/{ref}/terminate",terminate)["returnOrderNo"]==done["returnOrderNo"]
    wait_asset(asset,w2,5)
    a=api(8081,f"assets/{asset}?tenantId=1")
    assert a["rentalRef"] is None,a
    rows=api(8082,f"warehouses/inventory?tenantId=1&warehouseId={w2}")
    assert any(x["batteryCode"]==code and x["status"]=="AVAILABLE" for x in rows),rows
    reject(8086,f"rentals/{ref}/renewals",dict(renew,requestId="late-"+suffix),409)
    api(8082,"warehouses/outbound",dict(tenantId=1,warehouseId=w2,operatorId=1,batteryCodes=[code]))
    wait_asset(asset,None,6)
    again=api(8086,"rentals",dict(req,requestId="again-"+suffix))["rentalRef"]
    assert again!=ref
    wait_rental(again,"ACTIVE")
    api(8086,f"rentals/{again}/terminate",dict(terminate,requestId="end-again-"+suffix))
    wait_rental(again,"TERMINATED")
    wait_asset(asset,w2,9)
    print("PASS rental activation, renewal, termination, idempotency, bypass guards and repeated rental",flush=True)
if __name__=="__main__":
    main()
