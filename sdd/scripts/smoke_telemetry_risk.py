"""Real Compose telemetry -> preservation -> warehouse/asset acceptance."""
from smoke_warehouse_asset import api, reject, wait_asset
from smoke_preservation import wait_risk
import uuid
import time
from datetime import datetime,timedelta

def main():
    suffix=uuid.uuid4().hex[:12];code="TEL-"+suffix
    w=api(8082,"warehouses",dict(tenantId=1,warehouseCode="TEL-"+suffix,name="Telemetry CI"))["id"]
    loc=api(8082,f"warehouses/{w}/locations",dict(tenantId=1,locationCode="TEL",name="Telemetry location"))["id"]
    now=datetime.utcnow().replace(microsecond=0)
    def read(minute,temp=30,soc=80,soh=95,voltage=48):
        return api(8085,"readings",dict(tenantId=1,batteryCode=code,reportedAt=(now+timedelta(minutes=minute)).isoformat(),temperatureC=temp,soc=soc,soh=soh,voltage=voltage,source="SIMULATOR"))
    def alarms():
        return [a for a in api(8085,"alarms?tenantId=1&size=200") if a["batteryCode"]==code]
    def wait_link(id):
        deadline=time.monotonic()+90
        while time.monotonic()<deadline:
            row=api(8085,f"alarms/{id}?tenantId=1")
            if row["riskLinkStatus"]=="LINKED":return row
            time.sleep(2)
        raise AssertionError(f"Risk link timeout: {row}")
    read(1,55,5,69,39);read(1,55,5,69,39);read(0,60,0,50,30)
    rows=alarms();assert len(rows)==4,rows
    by={a["alarmType"]:a for a in rows}
    hot=by["HIGH_TEMPERATURE"];assert by["LOW_SOC"]["riskLinkStatus"]=="NONE"
    assert api(8085,f"alarms/{hot['id']}/risk-retry",dict(tenantId=1,operatorId=1))["riskLinkStatus"]=="PENDING"
    asset=api(8081,"assets",dict(tenantId=1,batteryCode=code,serialNo=code,modelCode="LFP-52",ownerOrgId=1,soc=80,soh=99))["id"]
    item=dict(batteryId=asset,batteryCode=code,modelCode="LFP-52")
    api(8082,"warehouses/inbound",dict(tenantId=1,warehouseId=w,locationId=loc,operatorId=1,items=[item]))
    # Critical preflight may see REGISTERED before inbound projection. It retries until AVAILABLE.
    linked=wait_link(hot["id"]);risk=linked["riskId"]
    assert linked["riskStatusSnapshot"]=="FROZEN"
    high=[wait_link(by[t]["id"]) for t in ("LOW_SOH","LOW_VOLTAGE")]
    assert all(x["riskStatusSnapshot"]=="OPEN" for x in high)
    assert len({risk,*(x["riskId"] for x in high)})==3
    row=api(8081,f"assets/{asset}?tenantId=1");assert row["status"]=="FROZEN" and row["locationId"]==w,row
    out=dict(tenantId=1,warehouseId=w,operatorId=1,batteryCodes=[code])
    reject(8082,"warehouses/outbound",out,409)
    read(2,56,4,68,38);assert len(alarms())==4
    read(3)
    assert api(8081,f"assets/{asset}?tenantId=1")["status"]=="FROZEN"
    action=dict(tenantId=1,operatorId=1)
    reject(8085,f"alarms/{hot['id']}/resolve",action,409)
    api(8085,f"alarms/{hot['id']}/acknowledge",action);api(8085,f"alarms/{hot['id']}/resolve",action)
    assert api(8084,f"risk-events/{risk}?tenantId=1")["status"]=="FROZEN"
    read(2,60);assert len(alarms())==4
    read(4,55);rows=alarms();assert len(rows)==5,rows
    second=next(a for a in rows if a["alarmType"]=="HIGH_TEMPERATURE" and a["id"]!=hot["id"])
    second=wait_link(second["id"]);assert second["riskId"]!=risk
    api(8084,f"risk-events/{risk}/resolve",action);wait_risk(risk,"RESOLVED")
    assert api(8081,f"assets/{asset}?tenantId=1")["status"]=="FROZEN"
    api(8084,f"risk-events/{second['riskId']}/resolve",action);wait_risk(second["riskId"],"RESOLVED")
    wait_asset(asset,w,3)
    api(8082,"warehouses/outbound",out);wait_asset(asset,None,4)
    print("PASS telemetry thresholds, alarm episode dedup, late reading isolation, pending unknown asset recovery, high risk, critical freeze and explicit last-risk release",flush=True)
if __name__=="__main__":main()
