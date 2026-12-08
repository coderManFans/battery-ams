"""CI-only synthetic expired contract in disposable Compose DB, no actual historical migration."""
import os,subprocess,time,uuid
from smoke_warehouse_asset import api,reject

def main():
    if os.environ.get("CI_DISPOSABLE_BILLING_FIXTURE")!="1":
        raise SystemExit("Refusing fixture outside disposable CI")
    ref="CI-OVERDUE-"+uuid.uuid4().hex
    tenant=987661
    # A deliberately synthetic already-returned contract, not an actual asset or customer.
    # start = today-8; end = today-5; confirmed return = today-2 => exactly 3 completed overdue days.
    sql=f"""INSERT INTO rental_db.rental_order(tenant_id,rental_ref,request_id,battery_id,active_battery_id,battery_code,model_code,customer_id,initial_days,operator_id,status,start_date,end_date,billing_revision,terminated_date)
    VALUES({tenant},'{ref}','{ref}',999999,NULL,'CI-SYNTHETIC','LFP-52',1,3,1,'TERMINATED',UTC_DATE()-INTERVAL 8 DAY,UTC_DATE()-INTERVAL 5 DAY,3,UTC_DATE()-INTERVAL 2 DAY);"""
    subprocess.run(["docker","compose","exec","-T","mysql","mysql","-uroot","-pbattery_demo","-e",sql],check=True)
    base=f"billing/rentals/{ref}"
    deadline=time.monotonic()+90
    while time.monotonic()<deadline:
        try:
            row=api(8087,base+f"?tenantId={tenant}")
            if row["totalChargeFen"]==28500:break
        except RuntimeError as e:
            if "HTTP 404" not in str(e):raise
        time.sleep(2)
    else:raise AssertionError("Scheduled overdue fixture not billed")
    overdue=[b for b in row["bills"] if b["feeSubtype"]=="OVERDUE_RENT"]
    assert len(overdue)==3 and all(b["amountFen"]==1500 and b["origin"]=="SCHEDULED" for b in overdue),overdue
    assert len({b["periodStart"] for b in overdue})==3
    assert api(8087,base+"/sync",dict(tenantId=tenant))["totalChargeFen"]==28500
    settlement=dict(tenantId=tenant,settlementRef=ref,operatorId=1)
    reject(8087,base+"/settlements",settlement,409)
    paid=api(8087,base+"/order-payments",dict(tenantId=tenant,paymentRef=ref,amountFen=28500,status="SUCCESS",operatorId=1))
    assert paid["outstandingFen"]==0 and paid["depositLiabilityFen"]==20000
    done=api(8087,base+"/settlements",settlement)
    assert done["netReceivedFen"]==8500 and done["refundedFen"]==20000
    print("PASS scheduled three overdue days using synthetic terminated snapshot, cutoff, replay and final settlement",flush=True)
if __name__=="__main__":main()
