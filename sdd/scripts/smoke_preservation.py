"""Disposable real Compose E2E for multi-risk holds, warehouse isolation and rental."""
from smoke_warehouse_asset import api, reject, wait_asset
from smoke_rental import wait_rental
import uuid
import time

def wait_risk(id,status):
    deadline=time.monotonic()+90
    while time.monotonic()<deadline:
        row=api(8084,f"risk-events/{id}?tenantId=1")
        if row["status"]==status:return row
        time.sleep(2)
    raise AssertionError(f"Risk did not reach {status}: {row}")

def main():
    suffix=uuid.uuid4().hex[:12]
    wh=[]
    for n in (1,2):
        w=api(8082,"warehouses",dict(tenantId=1,warehouseCode=f"PR-{suffix}-{n}",name="Risk CI"))["id"]
        loc=api(8082,f"warehouses/{w}/locations",dict(tenantId=1,locationCode="PR",name="Risk location"))["id"]
        wh.append((w,loc))
    (w1,l1),(w2,l2)=wh
    code="PR-"+suffix
    asset=api(8081,"assets",dict(tenantId=1,batteryCode=code,serialNo=code,modelCode="LFP-52",ownerOrgId=1,soc=80,soh=99))["id"]
    item=dict(batteryId=asset,batteryCode=code,modelCode="LFP-52")
    inbound=dict(tenantId=1,warehouseId=w1,locationId=l1,operatorId=1,items=[item])
    outbound=dict(tenantId=1,warehouseId=w1,operatorId=1,batteryCodes=[code])
    api(8082,"warehouses/inbound",inbound)
    wait_asset(asset,w1,1)
    def new_risk():
        return api(8084,"risk-events",dict(tenantId=1,batteryId=asset,batteryCode=code,riskType="SAFETY",severity="HIGH",source="MANUAL",description="CI safety risk",reportedBy=1))["id"]
    def freeze(id):
        body=dict(tenantId=1,reason="CI hold",operatorId=1)
        api(8084,f"risk-events/{id}/freeze",body)
        wait_risk(id,"FROZEN")
        assert api(8084,f"risk-events/{id}/freeze",body)["status"]=="FROZEN"
    def resolve(id):
        body=dict(tenantId=1,operatorId=1)
        api(8084,f"risk-events/{id}/resolve",body)
        wait_risk(id,"RESOLVED")
        assert api(8084,f"risk-events/{id}/resolve",body)["status"]=="RESOLVED"
    def asset_row():return api(8081,f"assets/{asset}?tenantId=1")
    def inventory():
        return next(x for x in api(8082,"warehouses/inventory?tenantId=1") if x["batteryCode"]==code)
    reservation=api(8082,"warehouses/reservations",outbound)["reservationNo"]
    r1,r2=new_risk(),new_risk()
    freeze(r1);freeze(r2)
    row=asset_row()
    assert row["status"]=="FROZEN" and row["preFreezeStatus"]=="AVAILABLE" and row["version"]==2,row
    assert inventory()["riskHoldCount"]==2
    reject(8082,f"warehouses/reservations/{reservation}/dispatch",dict(tenantId=1,operatorId=1),409)
    api(8082,f"warehouses/reservations/{reservation}/release",dict(tenantId=1,operatorId=1))
    reject(8082,"warehouses/outbound",outbound,409)
    reject(8082,"warehouses/reservations",outbound,409)
    reject(8082,"warehouses/transfer",dict(tenantId=1,fromWarehouseId=w1,toWarehouseId=w2,toLocationId=l2,operatorId=1,batteryCodes=[code]),409)
    reject(8081,f"assets/{asset}/transitions",dict(tenantId=1,toStatus="AVAILABLE",reason="bypass",operatorId=1),409)
    resolve(r1)
    assert asset_row()["status"]=="FROZEN" and inventory()["riskHoldCount"]==1
    reject(8082,"warehouses/outbound",outbound,409)
    resolve(r2)
    wait_asset(asset,w1,3)
    assert inventory()["riskHoldCount"]==0
    api(8082,"warehouses/outbound",outbound)
    wait_asset(asset,None,4)
    ref=api(8086,"rentals",dict(tenantId=1,requestId="PR-create-"+suffix,batteryId=asset,customerId=1,days=30,operatorId=1))["rentalRef"]
    wait_rental(ref,"ACTIVE")
    r3=new_risk();freeze(r3)
    row=asset_row()
    assert row["status"]=="FROZEN" and row["preFreezeStatus"]=="IN_SERVICE" and row["rentalRef"]==ref and row["version"]==6,row
    assert inventory()["status"]=="DISPATCHED" and inventory()["riskHoldCount"]==1
    assert api(8086,f"rentals/{ref}/renewals",dict(tenantId=1,requestId="PR-renew-"+suffix,days=5,operatorId=1))["status"]=="ACTIVE"
    terminate=dict(tenantId=1,requestId="PR-end-"+suffix,warehouseId=w2,locationId=l2,operatorId=1)
    pending=api(8086,f"rentals/{ref}/terminate",terminate)
    assert pending["status"]=="RETURNING",pending
    assert asset_row()["status"]=="FROZEN"
    resolve(r3)
    wait_rental(ref,"TERMINATED")
    wait_asset(asset,w2,9)
    assert asset_row()["rentalRef"] is None and inventory()["riskHoldCount"]==0
    print("PASS preservation multiple holds, blocked dispatch/transfer/reservation, last release, rental freeze and resumed termination",flush=True)
if __name__=="__main__":main()
