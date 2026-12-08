"""Disposable seven-service demo E2E; no real payments."""
from smoke_warehouse_asset import api,reject,wait_asset
from smoke_rental import wait_rental
import time,uuid

def main():
    suffix=uuid.uuid4().hex[:12];code="BIL-"+suffix
    w=api(8082,"warehouses",dict(tenantId=1,warehouseCode=code,name="Billing CI"))["id"]
    loc=api(8082,f"warehouses/{w}/locations",dict(tenantId=1,locationCode="BIL",name="Billing location"))["id"]
    battery=api(8081,"assets",dict(tenantId=1,batteryCode=code,serialNo=code,modelCode="LFP-52",ownerOrgId=1,soc=80,soh=99))["id"]
    item=dict(batteryId=battery,batteryCode=code,modelCode="LFP-52")
    api(8082,"warehouses/inbound",dict(tenantId=1,warehouseId=w,locationId=loc,operatorId=1,items=[item]));wait_asset(battery,w,1)
    api(8082,"warehouses/outbound",dict(tenantId=1,warehouseId=w,operatorId=1,batteryCodes=[code]));wait_asset(battery,None,2)
    ref=api(8086,"rentals",dict(tenantId=1,requestId="bill-"+suffix,batteryId=battery,customerId=1,days=3,operatorId=1))["rentalRef"]
    wait_rental(ref,"ACTIVE")
    base=f"billing/rentals/{ref}"
    def statement():return api(8087,base+"?tenantId=1")
    def wait_charge(amount):
        deadline=time.monotonic()+90
        while time.monotonic()<deadline:
            try:
                row=statement()
                if row["totalChargeFen"]==amount:return row
            except RuntimeError as e:
                if "HTTP 404" not in str(e):raise
            time.sleep(2)
        raise AssertionError(f"Billing charge timeout {amount}")
    initial=wait_charge(24000)
    assert len(api(8087,"billing/fee-types"))==17
    batch=api(8087,"billing/batches",dict(tenantId=1,afterId=0,size=10,operatorId=1))
    assert batch["status"]=="SUCCESS" and batch["scanned"]>=1,batch
    runs=api(8087,"billing/job-runs?tenantId=1")
    assert any(x["triggerType"]=="MANUAL_BATCH" and x["runNo"]==batch["runNo"] for x in runs)
    assert any(x["triggerType"]=="SCHEDULED" and x["status"]=="SUCCESS" for x in runs)
    assert initial["depositChargeFen"]==20000 and initial["revenueChargeFen"]==4000
    assert all(b["origin"]=="SCHEDULED" for b in initial["bills"])
    renew=dict(tenantId=1,requestId="renew-"+suffix,days=2,operatorId=1)
    api(8086,f"rentals/{ref}/renewals",renew);api(8086,f"rentals/{ref}/renewals",renew)
    renewed=api(8087,base+"/sync",dict(tenantId=1));assert renewed["totalChargeFen"]==26000
    assert sum(b["feeSubtype"]=="RENEWAL_RENT" for b in renewed["bills"])==1
    manual=dict(tenantId=1,requestId="transport",feeSubtype="TRANSPORT",amountFen=1200,reason="Simulated transport",operatorId=1)
    charged=api(8087,base+"/fees",manual);api(8087,base+"/fees",manual)
    assert charged["totalChargeFen"]==27200
    reject(8087,base+"/fees",dict(manual,amountFen=1201),409)
    transport=next(b for b in charged["bills"] if b["feeSubtype"]=="TRANSPORT")
    credit=dict(tenantId=1,requestId="disc",billId=transport["id"],feeSubtype="DISCOUNT",amountFen=200,reason="Demo discount",operatorId=2)
    credited=api(8087,base+"/credits",credit);api(8087,base+"/credits",credit)
    assert credited["outstandingFen"]==27000
    failed=dict(tenantId=1,paymentRef="failed-"+suffix,amountFen=27000,status="FAILED",operatorId=1)
    assert api(8087,base+"/order-payments",failed)["paidFen"]==0
    receipt=dict(tenantId=1,paymentRef="receipt-"+suffix,amountFen=500,status="SUCCESS",operatorId=1)
    api(8087,base+f"/bills/{transport['id']}/receipts",receipt);api(8087,base+f"/bills/{transport['id']}/receipts",receipt)
    assert statement()["paidFen"]==500
    payment=dict(tenantId=1,paymentRef="pay-"+suffix,amountFen=26500,status="SUCCESS",operatorId=1)
    reject(8087,base+"/order-payments",dict(payment,amountFen=26501),409)
    paid=api(8087,base+"/order-payments",payment);api(8087,base+"/order-payments",payment)
    assert paid["outstandingFen"]==0 and paid["paidFen"]==27000 and paid["depositLiabilityFen"]==20000
    settlement=dict(tenantId=1,settlementRef="settle-"+suffix,operatorId=3)
    reject(8087,base+"/settlements",settlement,409)
    api(8086,f"rentals/{ref}/terminate",dict(tenantId=1,requestId="end-"+suffix,warehouseId=w,locationId=loc,operatorId=1))
    wait_rental(ref,"TERMINATED");wait_asset(battery,w,5)
    settled=api(8087,base+"/settlements",settlement)
    assert settled["status"]=="SETTLED" and settled["refundedFen"]==20000 and settled["depositLiabilityFen"]==0 and settled["netReceivedFen"]==7000
    assert len(api(8087,base+"/settlements",settlement)["refunds"])==1
    assert settled["totalChargeFen"]==settled["paidFen"]+settled["creditFen"]+settled["outstandingFen"]
    assert settled["revenuePaidFen"]==settled["netRevenueReceivableFen"]==7000
    reject(8087,base+"/fees",dict(manual,requestId="new"),409)
    print("PASS scheduled initial billing, renewal/manual sync, manual fee/credit, failed and partial payment, simulated order payment replay, overpayment guard, return settlement and deposit refund",flush=True)
if __name__=="__main__":main()
