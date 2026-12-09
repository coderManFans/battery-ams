<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
type Row=Record<string,any>
const tenant=ref(1),operator=ref(1),day=ref(new Date().toISOString().slice(0,10)),tab=ref('arrears'),rows=ref<Row[]>([]),busy=ref(false),page=ref(1),total=ref(0)
const root='/billing-api/v1/billing/finance'
const labels:Record<string,string>={billId:'账单编号',rentalRef:'租赁编号',customerId:'客户编号',feeSubtype:'费用项目',amountFen:'金额（分）',outstandingFen:'欠费（分）',dueDate:'到期日',request_ref:'退款编号',amount_fen:'金额（分）',reason:'原因',status:'状态',business_ref:'业务流水',direction:'资金方向',internal_fen:'系统金额（分）',channel_fen:'渠道金额（分）',difference_type:'差异类型',resolution:'处理说明',paymentRef:'支付流水',createdAt:'收款时间'}
const cols:Record<string,string[]>={arrears:['billId','rentalRef','customerId','feeSubtype','amountFen','outstandingFen','dueDate'],refunds:['request_ref','amount_fen','reason','status'],differences:['business_ref','direction','internal_fen','channel_fen','difference_type','status','resolution'],'receipt-ledger':['paymentRef','rentalRef','amountFen','createdAt']}
async function request(path:string,body?:Row){const r=await fetch(root+path,body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}:undefined);if(!r.ok)throw new Error('请求失败 HTTP '+r.status);return r.json()}
async function load(){busy.value=true;rows.value=[];try{const j=await request('/'+tab.value+'?tenantId='+tenant.value+'&businessDate='+day.value+'&page='+page.value+'&size=20');rows.value=j.data;total.value=j.total??j.data.length}catch(e){ElMessage.error(String(e))}finally{busy.value=false}}
function switchTab(){page.value=1;load()}
async function action(path:string,body:Row){busy.value=true;try{await request(path,body);ElMessage.success('操作成功');await load()}catch(e){ElMessage.error(String(e))}finally{busy.value=false}}
async function resolve(row:Row){try{const {value}=await ElMessageBox.prompt('请输入差异处理依据','差异处置',{inputPattern:/\S+/,inputErrorMessage:'请输入处理说明'});await action('/differences/'+row.id+'/resolve',{tenantId:tenant.value,operatorId:operator.value,resolution:value})}catch{}}
const dialog=ref(false),form=ref({rentalRef:'',paymentRef:'',requestRef:'',amountFen:1,reason:''})
function newRefund(){form.value={rentalRef:'',paymentRef:'',requestRef:crypto.randomUUID(),amountFen:1,reason:''};dialog.value=true}
async function submitRefund(){await action('/refunds',{...form.value,tenantId:tenant.value,operatorId:operator.value})}
async function refundAction(row:Row,op:string,approve?:boolean){try{await ElMessageBox.confirm('确认执行模拟退款操作？','财务操作');await action('/refunds/'+encodeURIComponent(row.request_ref)+'/'+op,{tenantId:tenant.value,operatorId:operator.value,...(approve===undefined?{}:{approve})})}catch{}}
onMounted(load)
</script>
<template>
<section class="panel">
<el-alert title="演示财务中心：所有款项为模拟记录，金额单位为分。" type="info" :closable="false"/>
<el-form inline style="margin-top:16px"><el-form-item label="租户"><el-input-number v-model="tenant" :min="1"/></el-form-item><el-form-item label="操作人"><el-input-number v-model="operator" :min="1"/></el-form-item><el-form-item label="业务日期"><el-date-picker v-model="day" type="date" value-format="YYYY-MM-DD" :clearable="false"/></el-form-item><el-button @click="switchTab">查询</el-button></el-form>
<el-tabs v-model="tab" @tab-change="switchTab"><el-tab-pane label="欠费管理" name="arrears"/><el-tab-pane label="退款管理" name="refunds"/><el-tab-pane label="对账差异" name="differences"/><el-tab-pane label="收款流水" name="receipt-ledger"/></el-tabs>
<el-button v-if="tab==='differences'" type="primary" :loading="busy" @click="action('/reconciliation-runs',{tenantId:tenant,businessDate:day})">执行对账</el-button>
<el-button v-if="tab==='refunds'" type="primary" @click="newRefund">申请退款</el-button>
<el-table :data="rows" v-loading="busy" stripe><el-table-column v-for="key in cols[tab]" :key="key" :prop="key" :label="labels[key]||key" min-width="110"/>
<el-table-column v-if="tab==='differences'||tab==='refunds'" label="操作" min-width="190"><template #default="{row}"><el-button v-if="tab==='differences'&&row.status==='OPEN'" link type="primary" @click="resolve(row)">处理</el-button><template v-if="tab==='refunds'&&row.status==='REQUESTED'"><el-button link type="primary" @click="refundAction(row,'review',true)">通过</el-button><el-button link type="danger" @click="refundAction(row,'review',false)">驳回</el-button></template><el-button v-if="tab==='refunds'&&row.status==='APPROVED'" link type="primary" @click="refundAction(row,'execute')">执行退款</el-button></template></el-table-column></el-table>
<el-pagination v-if="tab!=='refunds'" v-model:current-page="page" :page-size="20" :total="total" layout="prev,pager,next,total" @current-change="load"/>
<el-dialog v-model="dialog" title="申请模拟退款"><el-form label-width="110px"><el-form-item label="租赁编号"><el-input v-model="form.rentalRef"/></el-form-item><el-form-item label="支付流水"><el-input v-model="form.paymentRef"/></el-form-item><el-form-item label="退款金额（分）"><el-input-number v-model="form.amountFen" :min="1" :precision="0"/></el-form-item><el-form-item label="原因"><el-input v-model="form.reason"/></el-form-item></el-form><template #footer><el-button @click="dialog=false">关闭</el-button><el-button type="primary" :loading="busy" @click="submitRefund">提交申请</el-button></template></el-dialog>
</section>
</template>
