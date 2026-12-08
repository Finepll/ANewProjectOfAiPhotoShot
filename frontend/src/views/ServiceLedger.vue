<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ChartBox from '../components/ChartBox.vue'
import { getServiceLedgerOverview } from '../api/admin'
import { PALETTE, C_SUB, tooltip, legendBase, gridBase, catAxis, valAxis, areaGradient } from '../utils/chartTheme'

const stateMachine = [
  { key: 'CREATED', title: '下单', desc: '小程序发起，生成预付单', from: null },
  { key: 'PAYING', title: '支付中', desc: '调起微信支付，等待回调', from: 'CREATED' },
  { key: 'PAID', title: '已支付', desc: '回调验签通过，写渠道流水', from: 'PAYING' },
  { key: 'GRANTED', title: '权益入账', desc: '发放额度 / 会员有效期', from: 'PAID' },
  { key: 'CLOSED', title: '已关闭', desc: '超时未支付或用户取消，未产生支付流水', from: 'PAYING', branch: true }
]

const list = ref([])
const stateDist = ref([])
const grantTrend = ref({ days: [], grants: [], recycles: [] })
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const data = await getServiceLedgerOverview()
    list.value = data.ledgerFlows || []
    stateDist.value = data.stateDist || []
    grantTrend.value = data.grantTrend || { days: [], grants: [], recycles: [] }
  } catch (err) {
    ElMessage.error(err.message || '权益流水加载失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)
const typeFilter = ref('全部')

/* 状态机按 from（真实前驱）拆成主链与分支：
   branch: true 的节点不接在链尾，否则箭头会读成「权益入账 → 已关闭」 */
const mainPath = computed(() => stateMachine.filter((step) => !step.branch))
const branchPath = computed(() => stateMachine.filter((step) => step.branch))

const typeOptions = computed(() => ['全部', ...new Set(list.value.map((item) => item.type).filter(Boolean))])

const filtered = computed(() =>
  list.value.filter((item) => typeFilter.value === '全部' || item.type === typeFilter.value)
)

const stateDistOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'item', formatter: '{b}<br/>{c} 单（{d}%）' },
  legend: { ...legendBase, orient: 'vertical', right: 6, top: 'center', itemGap: 12 },
  series: [
    {
      type: 'pie',
      radius: ['52%', '76%'],
      center: ['36%', '50%'],
      itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 0 },
      label: { show: false },
      emphasis: { scale: true, label: { show: true, formatter: '{b}\n{d}%', fontSize: 12, color: '#2F3E3D' } },
      data: stateDist.value
    }
  ]
}))

const grantOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'axis' },
  legend: { ...legendBase, top: 0, right: 8, data: ['权益入账', '权益回收'] },
  grid: { ...gridBase, top: 42 },
  xAxis: { ...catAxis, data: grantTrend.value.days, boundaryGap: false },
  yAxis: { ...valAxis, name: '笔', nameTextStyle: { color: C_SUB, fontSize: 11 } },
  series: [
    {
      name: '权益入账',
      type: 'line',
      smooth: true,
      showSymbol: false,
      lineStyle: { width: 2.6 },
      areaStyle: { color: areaGradient('#99B6B4') },
      data: grantTrend.value.grants
    },
    {
      name: '权益回收',
      type: 'line',
      smooth: true,
      showSymbol: false,
      lineStyle: { width: 2.2, color: PALETTE[1] },
      areaStyle: { color: areaGradient('#D48982', 0.2, 0.01) },
      data: grantTrend.value.recycles
    }
  ]
}))

function statusType(status) {
  if (status === '成功') return 'soft-tag--success'
  if (status === '处理中') return 'soft-tag--primary'
  return 'soft-tag--mute'
}
</script>

<template>
  <div v-loading="loading" class="ap-page">
    <PageHeader
      title="支付与权益流水"
      feature="F-SRV-04 / 05"
      desc="服务端订单状态机与权益入账账单的只读视图，用于运营核对；写入逻辑由服务端负责，后台不提供直接修改入口。"
      :tags="['只读视图', '状态机', '权益账单']"
    >
      <template #actions>
        <el-button @click="ElMessage.info('数据来自 app_order / app_quota_flow，只读展示')">
          <el-icon><InfoFilled /></el-icon>
          <span style="margin-left: 6px">口径说明</span>
        </el-button>
      </template>
    </PageHeader>

    <el-alert
      type="info"
      show-icon
      :closable="false"
      title="只读提示"
      description="本页仅展示服务端写入结果。订单状态变更、权益发放与回收均由 F-SRV-04 / F-SRV-05 负责，任何人工干预需通过「订单与账单」「退款与售后」流程发起并留痕。"
    />

    <div class="ap-card">
      <div class="ap-card__head">
        <div class="ap-card__title">订单状态机</div>
        <span class="soft-tag soft-tag--primary">F-SRV-04</span>
      </div>
      <div class="ap-card__body">
        <div class="machine">
          <template v-for="(step, index) in mainPath" :key="step.key">
            <div class="machine__node">
              <div class="machine__key mono">{{ step.key }}</div>
              <div class="machine__title">{{ step.title }}</div>
              <div class="machine__desc">{{ step.desc }}</div>
            </div>
            <div v-if="index < mainPath.length - 1" class="machine__arrow">
              <el-icon :size="16"><Right /></el-icon>
            </div>
          </template>
        </div>
        <!-- 终态分支：从 PAYING 直接进入，不接在主链尾部 -->
        <div v-for="step in branchPath" :key="step.key" class="machine__branch">
          <div class="machine__branch-label">
            <span class="soft-tag soft-tag--mute">{{ step.from }} 分支</span>
            <span class="ap-muted">支付超时 · 用户取消</span>
          </div>
          <div class="machine__node machine__node--branch">
            <div class="machine__key mono">{{ step.key }}</div>
            <div class="machine__title">{{ step.title }}</div>
            <div class="machine__desc">{{ step.desc }}</div>
          </div>
        </div>
        <p class="ap-muted" style="margin: 14px 0 0">
          说明：CLOSED 为终态，可由「支付超时」或「用户取消」进入；已支付订单进入退款流程时冻结权益但不回收，打款成功后执行权益回收。
        </p>
      </div>
    </div>

    <div class="grid-2">
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">近 14 天权益入账 / 回收</div>
          <span class="ap-muted">单位：笔</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="grantOption" :height="286" />
        </div>
      </div>
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">订单状态分布</div>
          <span class="ap-muted">MySQL 全量订单</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="stateDistOption" :height="286" />
        </div>
      </div>
    </div>

    <div class="ap-card">
      <div class="ap-card__head">
        <div class="ap-card__title">权益账单流水</div>
        <div class="ap-toolbar">
          <el-select v-model="typeFilter" style="width: 150px">
            <el-option v-for="item in typeOptions" :key="item" :label="item" :value="item" />
          </el-select>
        </div>
      </div>
      <div class="ap-card__body">
        <el-table :data="filtered" stripe>
          <el-table-column prop="id" label="流水号" width="170">
            <template #default="{ row }"><span class="mono">{{ row.id }}</span></template>
          </el-table-column>
          <el-table-column prop="order" label="关联订单" width="170">
            <template #default="{ row }"><span class="mono">{{ row.order }}</span></template>
          </el-table-column>
          <el-table-column prop="type" label="类型" width="120" />
          <el-table-column prop="amount" label="变更内容" min-width="140" />
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <span class="soft-tag" :class="statusType(row.status)">{{ row.status }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="time" label="写入时间" width="170" />
          <el-table-column prop="operator" label="写入方" width="120">
            <template #default="{ row }"><span class="mono">{{ row.operator }}</span></template>
          </el-table-column>
          <!-- 表格已经被类型筛选过，筛到空的时候必须说清是「没有数据」还是
               「这个类型没有数据」，否则空表格看着像页面加载失败 -->
          <template #empty>
            <el-empty :description="typeFilter === '全部' ? '暂无流水记录' : `没有「${typeFilter}」类型的流水`" />
          </template>
        </el-table>
      </div>
    </div>
  </div>
</template>

<style scoped>
.grid-2 {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
}
@media (max-width: 1200px) {
  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }
}

.machine {
  display: flex;
  align-items: stretch;
  gap: 8px;
  flex-wrap: wrap;
}

.machine__node {
  flex: 1 1 168px;
  min-width: 150px;
  padding: 14px 16px;
  border: 1px solid var(--c-border);
  border-radius: 0;
  background: linear-gradient(160deg, #f7fbfa, #ffffff);
  transition: all 0.25s ease;
}

.machine__node:hover {
  transform: translateY(-4px);
  border-color: var(--c-primary-light);
  box-shadow: var(--sh-2);
}

.machine__key {
  color: var(--c-primary-deep);
  font-size: 11px;
  letter-spacing: 0.4px;
}

.machine__title {
  font-size: 15px;
  font-weight: 600;
  margin: 4px 0 4px;
}

.machine__desc {
  font-size: 12px;
  color: var(--c-text-sub);
  line-height: 1.5;
}

.machine__arrow {
  display: grid;
  place-items: center;
  color: var(--c-primary-light);
}
.machine__branch {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px dashed var(--c-border);
}
.machine__branch-label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex: none;
  font-size: 12px;
}
.machine__node--branch {
  flex: 1 1 168px;
  background: linear-gradient(160deg, #fbf7f6, #ffffff);
}

@media (max-width: 760px) {
  .machine__arrow {
    display: none;
  }
}
</style>
