<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import StatCard from '../components/StatCard.vue'
import ChartBox from '../components/ChartBox.vue'
import { getDashboardOverview } from '../api/admin'
import { PALETTE, C_SUB, tooltip, legendBase, gridBase, catAxis, valAxis, areaGradient, barGradient, hexA } from '../utils/chartTheme'

const router = useRouter()


const kpis = ref([])
const trend = ref({ days: [], generated: [], success: [], successRate: [], revenue: [] })
const categoryDist = ref([])
const hotTemplates = ref([])
const taskStatusDist = ref([])
const todoList = ref([])

const successRateText = computed(() => {
  const item = kpis.value.find((row) => row.key === 'success')
  return item ? `成功率 ${item.value}%` : '成功率 —'
})

/* 顶部「今日」标签跟随本机时间，跨天自动更新 */
const now = ref(new Date())
let clockTimer = null
const todayTag = computed(() => {
  const d = now.value
  const p = (n) => String(n).padStart(2, '0')
  const week = ['日', '一', '二', '三', '四', '五', '六'][d.getDay()]
  return `今日 ${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} 周${week}`
})

const loading = ref(false)
const chartKey = ref(0)

/* 刷新与入场动画用的定时器都存句柄，卸载时清掉：
   原先 setTimeout 的返回值随手丢掉了，在点完「刷新数据」620ms 内切页，
   回调仍会跑到已销毁的组件上，并弹出「看板数据已刷新」的提示——
   人已经在模板页了，却收到看板的提示。 */
const timers = []

function later(fn, ms) {
  const id = setTimeout(() => {
    const i = timers.indexOf(id)
    if (i > -1) timers.splice(i, 1)
    fn()
  }, ms)
  timers.push(id)
  return id
}

async function load(showMessage = false) {
  loading.value = true
  try {
    const data = await getDashboardOverview()
    const list = (value) => (Array.isArray(value) ? value : [])
    kpis.value = list(data.kpis)
    trend.value = data.trend || { days: [], generated: [], success: [], successRate: [], revenue: [] }
    categoryDist.value = list(data.categoryDist)
    hotTemplates.value = list(data.hotTemplates)
    taskStatusDist.value = list(data.taskStatusDist)
    todoList.value = list(data.todo)
    chartKey.value += 1
    if (showMessage) ElMessage.success('已从 MySQL 重新读取看板数据')
  } catch (err) {
    ElMessage.error(err.message || '看板数据加载失败')
  } finally {
    loading.value = false
  }
}

function refresh() {
  load(true)
}

onMounted(() => {
  clockTimer = setInterval(() => {
    now.value = new Date()
  }, 60000)

  load()
})

onBeforeUnmount(() => {
  timers.forEach((id) => clearTimeout(id))
  timers.length = 0
  if (clockTimer) clearInterval(clockTimer)
  clockTimer = null
})

const trendOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'axis', axisPointer: { type: 'line', lineStyle: { color: hexA('#99B6B4', 0.5) } } },
  legend: { ...legendBase, data: ['云任务总量', '成功任务', '成功率'], top: 4, right: 8 },
  grid: { ...gridBase, top: 46, right: 46 },
  xAxis: { ...catAxis, data: trend.value.days, boundaryGap: false },
  yAxis: [
    { ...valAxis, name: '次', nameTextStyle: { color: C_SUB, fontSize: 11 } },
    { ...valAxis, name: '%', min: 0, max: 100, splitLine: { show: false }, nameTextStyle: { color: C_SUB, fontSize: 11 } }
  ],
  series: [
    {
      name: '云任务总量',
      type: 'line',
      smooth: true,
      showSymbol: false,
      lineStyle: { width: 2.6 },
      areaStyle: { color: areaGradient('#99B6B4') },
      data: trend.value.generated
    },
    {
      name: '成功任务',
      type: 'line',
      smooth: true,
      showSymbol: false,
      lineStyle: { width: 2.6 },
      areaStyle: { color: areaGradient('#D48982') },
      data: trend.value.success
    },
    {
      name: '成功率',
      type: 'line',
      yAxisIndex: 1,
      smooth: true,
      showSymbol: false,
      lineStyle: { width: 2, type: 'dashed' },
      data: trend.value.successRate
    }
  ]
}))

const categoryOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'item', formatter: '{b}<br/>{c} 个模板（{d}%）' },
  legend: { ...legendBase, orient: 'vertical', right: 4, top: 'center', itemGap: 12 },
  series: [
    {
      type: 'pie',
      radius: ['52%', '76%'],
      center: ['36%', '50%'],
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 0 },
      label: { show: false },
      emphasis: {
        scale: true,
        scaleSize: 8,
        label: { show: true, fontSize: 13, fontWeight: 600, color: '#2F3E3D', formatter: '{b}\n{d}%' }
      },
      data: categoryDist.value
    }
  ]
}))

const hotOption = computed(() => ({
  tooltip: { ...tooltip, trigger: 'axis', axisPointer: { type: 'shadow' } },
  grid: { ...gridBase, top: 16, left: 4, right: 42 },
  xAxis: { ...valAxis, splitLine: { show: false }, axisLabel: { show: false } },
  yAxis: {
    ...catAxis,
    inverse: true,
    data: hotTemplates.value.map((item) => item.name),
    axisLabel: { color: C_SUB, fontSize: 11 }
  },
  series: [
    {
      type: 'bar',
      barWidth: 12,
      itemStyle: { borderRadius: [0, 0, 0, 0], color: barGradient('#99B6B4') },
      label: { show: true, position: 'right', color: C_SUB, fontSize: 11 },
      data: hotTemplates.value.map((item) => item.value)
    }
  ]
}))

const statusOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'item' },
  legend: { ...legendBase, bottom: 0, left: 'center' },
  series: [
    {
      type: 'pie',
      radius: ['0%', '62%'],
      center: ['50%', '44%'],
      roseType: 'radius',
      itemStyle: { borderRadius: 0, borderColor: '#fff', borderWidth: 2 },
      label: { color: C_SUB, fontSize: 11, formatter: '{b}\n{d}%' },
      labelLine: { length: 6, length2: 8 },
      data: taskStatusDist.value
    }
  ]
}))

function onCategoryClick(params) {
  ElMessage.info(`「${params.name}」当前共有 ${params.value} 个模板，占 ${params.percent}%`)
}

function goTodo(item) {
  router.push(item.path)
}
</script>

<template>
  <div class="ap-page">
    <PageHeader
      title="运营看板"
      feature="F-ADM-04"
      desc="云端任务、成功率、会员收入与待办均来自 MySQL；端侧生成按合规要求不落库，因此不在管理端统计。"
      :tags="[todayTag]"
    >
      <template #actions>
        <el-button :loading="loading" @click="refresh">
          <el-icon><Refresh /></el-icon>
          <span style="margin-left: 6px">刷新数据</span>
        </el-button>
        <el-button type="primary" @click="router.push('/cloud-tasks')">
          <el-icon><Cloudy /></el-icon>
          <span style="margin-left: 6px">云任务处置</span>
        </el-button>
      </template>
    </PageHeader>

    <!-- KPI -->
    <div class="kpi-grid kpi-grid--6">
      <StatCard
        v-for="item in kpis"
        :key="item.key"
        :label="item.label"
        :value="item.value"
        :unit="item.unit"
        :delta="item.delta"
        :digits="item.digits || 0"
        :icon="item.icon"
        :tone="item.tone"
        :hint="item.hint"
        :invert="item.invert || item.key === 'refund'"
      />
    </div>

    <!-- 趋势 + 分类 -->
    <div class="grid-2">
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">近 14 天云端任务趋势</div>
          <div class="ap-toolbar">
            <span class="soft-tag soft-tag--primary">仅云端任务</span>
            <span class="ap-muted">单位：次 / %</span>
          </div>
        </div>
        <div class="ap-card__body">
          <ChartBox :key="chartKey" :option="trendOption" :height="306" :loading="loading" />
        </div>
      </div>

      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">模板分类数量</div>
          <span class="ap-muted">点击扇区查看明细</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="categoryOption" :height="306" clickable @chart-click="onCategoryClick" />
        </div>
      </div>
    </div>

    <!-- 热门模板 + 任务状态 + 待办 -->
    <div class="grid-3">
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">模板引用量 Top 8</div>
          <span class="ap-muted">历史工程引用次数</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="hotOption" :height="330" />
        </div>
      </div>

      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">任务状态占比</div>
          <span class="soft-tag soft-tag--success">{{ successRateText }}</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="statusOption" :height="330" />
        </div>
      </div>

      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">待办提醒</div>
          <span class="soft-tag soft-tag--accent">{{ todoList.length }} 条</span>
        </div>
        <div class="ap-card__body todo">
          <div v-for="item in todoList" :key="item.id" class="todo__item" @click="goTodo(item)">
            <span class="todo__bar" :class="`todo__bar--${item.level}`"></span>
            <div class="todo__text">
              <div class="todo__title">{{ item.text }}</div>
              <div class="todo__time">{{ item.time }}</div>
            </div>
            <el-icon class="todo__arrow" :size="14"><ArrowRight /></el-icon>
          </div>
          <div class="todo__tip">
            <el-icon :size="13"><InfoFilled /></el-icon>
            数据源：MySQL 明细实时聚合
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.grid-2 {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
}
@media (max-width: 1200px) {
  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }
}

.grid-3 {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr) minmax(0, 1fr);
}
@media (max-width: 1400px) {
  .grid-3 {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 980px) {
  .grid-3 {
    grid-template-columns: minmax(0, 1fr);
  }
}

.todo {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.todo__item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 12px;
  border: 1px solid var(--c-border);
  border-radius: 0;
  cursor: pointer;
  transition: all 0.24s ease;
  background: #fff;
}

.todo__item:hover {
  border-color: var(--c-primary-light);
  background: #f7fbfa;
  transform: translateX(4px);
  box-shadow: var(--sh-1);
}

.todo__item:hover .todo__arrow {
  color: var(--c-primary-deep);
  transform: translateX(2px);
}

.todo__bar {
  width: 4px;
  height: 30px;
  border-radius: 0;
  flex: none;
}

.todo__bar--accent {
  background: var(--c-accent);
}
.todo__bar--warm {
  background: var(--c-warm);
}
.todo__bar--primary {
  background: var(--c-primary);
}
.todo__bar--mute {
  background: var(--c-border-strong);
}

.todo__text {
  flex: 1;
  min-width: 0;
}

.todo__title {
  font-size: 13px;
  line-height: 1.4;
}

.todo__time {
  font-size: 11px;
  color: var(--c-text-mute);
  margin-top: 2px;
}

.todo__arrow {
  color: var(--c-text-mute);
  transition: all 0.24s ease;
}

.todo__tip {
  margin-top: 6px;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: var(--c-text-mute);
}
</style>
