"""Disposable six-service Compose smoke: work order results, review, independent holds."""
from smoke_warehouse_asset import api,reject,wait_asset
from smoke_preservation import wait_risk
import time,uuid

def main():
    suffix=uuid.uuid4().hex[:12];code="WO-"+suffix
    w=api(8082,"warehouses",dict(tenantId=1,warehouseCode=code,name="Workorder CI"))["id"]
    loc=api(8082,f"warehouses/{w}/locations",dict(tenantId=1,locationCode="WO",name="WO location"))["id"]
    battery=api(8081,"assets",dict(tenantId=1,batteryCode=code,serialNo=code,modelCode="LFP-52",ownerOrgId=1,soc=80,soh=99))["id"]
    item=dict(batteryId=battery,batteryCode=code,modelCode="LFP-52")
    api(8082,"warehouses/inbound",dict(tenantId=1,warehouseId=w,locationId=loc,operatorId=1,items=[item]))
    wait_asset(battery,w,1)
    risk=api(8084,"risk-events",dict(tenantId=1,batteryId=battery,batteryCode=code,riskType="SAFETY",severity="HIGH",source="MANUAL",description="Independent risk",reportedBy=1))["id"]
    api(8084,f"risk-events/{risk}/freeze",dict(tenantId=1,reason="Independent hold",operatorId=1))
    wait_risk(risk,"FROZEN")
    out=dict(tenantId=1,warehouseId=w,operatorId=1,batteryCodes=[code])
    def asset():return api(8081,f"assets/{battery}?tenantId=1")
    def detail(id):return api(8083,f"work-orders/{id}?tenantId=1")
    def wait(id,status):
        deadline=time.monotonic()+90
        while time.monotonic()<deadline:
            row=detail(id)
            if row["status"]==status:return row
            time.sleep(2)
        raise AssertionError(f"Work order {id} not {status}: {row}")
    def create(kind,key,linked=None):
        req=dict(tenantId=1,type=kind,batteryId=battery,batteryCode=code,title=kind+" CI",description="Demo",priority="NORMAL",reporterId=1,requestId=suffix+key)
        if linked:req["linkedRiskId"]=linked
        row=api(8083,"work-orders",req);assert api(8083,"work-orders",req)["id"]==row["id"]
        reject(8083,"work-orders",dict(req,title="Different"),409)
        return row["id"]
    def transition(id,to,actor,result=None):
        body=dict(tenantId=1,toStatus=to,operatorId=actor,comment="CI review/action")
        if result is not None:body["resultId"]=result
        return api(8083,f"work-orders/{id}/transitions",body)
    def bad_transition(id,to,actor,result=None):
        body=dict(tenantId=1,toStatus=to,operatorId=actor,comment="CI review/action")
        if result is not None:body["resultId"]=result
        reject(8083,f"work-orders/{id}/transitions",body,409)
    def assign(id):
        api(8083,f"work-orders/{id}/assign",dict(tenantId=1,assigneeId=2,operatorId=1,comment="Assign"))
        bad_transition(id,"ACCEPTED",3)
        transition(id,"ACCEPTED",2)
    def start(id):
        assign(id);transition(id,"IN_PROGRESS",2)
        row=wait(id,"IN_PROGRESS")
        assert row["holdRiskId"] and asset()["status"]=="FROZEN"
        reject(8084,f"risk-events/{row['holdRiskId']}/resolve",dict(tenantId=1,operatorId=1),409)
        reject(8082,"warehouses/outbound",out,409)
        bad_transition(id,"CANCELLED",2)
        return row["holdRiskId"]
    def submit(id,key,result):
        body=dict(tenantId=1,requestId=key,result=result,findings="CI findings",workPerformed="CI executed",operatorId=2)
        rid=api(8083,f"work-orders/{id}/results",body)["resultId"]
        assert api(8083,f"work-orders/{id}/results",body)["resultId"]==rid
        return rid
    repair=create("REPAIR","repair",risk);owned=start(repair)
    assert owned!=risk
    result=submit(repair,"repair-pass","PASS")
    bad_transition(repair,"COMPLETED",2,result)
    transition(repair,"COMPLETED",3,result);wait(repair,"COMPLETED")
    wait_risk(owned,"RESOLVED")
    assert asset()["status"]=="FROZEN" and api(8084,f"risk-events/{risk}?tenantId=1")["status"]=="FROZEN"
    api(8084,f"risk-events/{risk}/resolve",dict(tenantId=1,operatorId=1));wait_risk(risk,"RESOLVED")
    wait_asset(battery,w,3)
    inspection=create("INSPECTION","inspect");start(inspection)
    fail=submit(inspection,"fail","FAIL");bad_transition(inspection,"COMPLETED",3,fail)
    transition(inspection,"IN_PROGRESS",3,fail);assert asset()["status"]=="FROZEN"
    passed=submit(inspection,"pass","PASS")
    bad_transition(inspection,"COMPLETED",3,fail)
    transition(inspection,"COMPLETED",3,passed);wait(inspection,"COMPLETED");wait_asset(battery,w,5)
    maintenance=create("MAINTENANCE","maintenance");start(maintenance)
    passed=submit(maintenance,"pass","PASS");transition(maintenance,"COMPLETED",3,passed)
    wait(maintenance,"COMPLETED");wait_asset(battery,w,7)
    cancelled=create("MAINTENANCE","cancel");assign(cancelled);transition(cancelled,"CANCELLED",1)
    assert detail(cancelled)["holdRiskId"] is None
    api(8082,"warehouses/outbound",out);wait_asset(battery,None,8)
    print("PASS repair/inspection/maintenance, independent risk hold, rework, stale review rejection, cancellation and warehouse resume",flush=True)
if __name__=="__main__":main()
