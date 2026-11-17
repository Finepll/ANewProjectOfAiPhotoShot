<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ChartBox from '../components/ChartBox.vue'
import { listLoginLogs, listOperationLogs } from '../api/admin'
import { PALETTE, C_SUB, tooltip, legendBase, gridBase, catAxis, valAxis, areaGradient } from '../utils/chartTheme'

/**
 * 操作审计（F-ADM-04）。
 * 数据来自后端 sys_admin_login_log / sys_operation_log：登录尝试（含失败原因）与敏感操作全量留痕，页面只读。
 */

const loginLogs = ref([])
const operationLogs = ref([])
const loading = ref(false)
const tab = ref('login')

const loginKeyword = ref('')
const loginResult = ref('全部')
const opKeyword = ref('')

const MODULE_LABEL = {
  ADMIN: '管理员与权限',
  QUOTA: '额度调整',
  USER: '用户运营',
  TEMPLATE: '模板与素材',
  ORDER: '订单与支付',
  REFUND: '退款售后',
  CLOUD: '云增强',
  SYSTEM: '系统设置'
}

const ACTION_LABEL = {
  ADMIN_CREATE: '分配账号',
  ADMIN_DISABLE: '停用账号',
  ADMIN_ENABLE: '启用账号',
  ADMIN_RESET_PASSWORD: '重置密码',
  CHANGE_PASSWORD: '修改本人密码',
  QUOTA_ADJUST: '额度调整',
  BAN_USER: '封禁用户',
  UNBAN_USER: '解除封禁',
  LOGIN: '登录'
}

async function load() {
  loading.value = true
  try {
    const [logins, ops] = await Promise.all([listLoginLogs(100), listOperationLogs(100)])
    loginLogs.value = logins || []
    operationLogs.value = ops || []
  } catch (err) {
    ElMessage.error(err.message || '加载审计日志失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)

function fmt(value) {
  return value ? String(value).replace('T', ' ') : '—'
}

const filteredLogins = computed(() =>
  loginLogs.value.filter((item) => {
    const kw = loginKeyword.value.trim()
    const matchKeyword =
      !kw || item.username.includes(kw) || (item.clientIp || '').includes(kw) || (item.failReason || '').includes(kw)
    const matchResult =
      loginResult.value === '全部' ||
      (loginResult.value === '成功' && item.result === 1) ||
      (loginResult.value === '失败' && item.result === 0)
    return matchKeyword && matchResult
  })
)


const filteredOps = computed(() =>
  operationLogs.value.filter((item) => {
    const kw = opKeyword.value.trim()
    return (
      !kw ||
      item.username.includes(kw) ||
      (item.bizNo || '').includes(kw) ||
      MODULE_LABEL[item.module]?.includes(kw) ||
      ACTION_LABEL[item.action]?.includes(kw)
    )
  })
)

const summary = computed(() => {
  const success = loginLogs.value.filter((item) => item.result === 1).length
  const failed = loginLogs.value.filter((item) => item.result === 0).length
  return { success, failed, total: loginLogs.value.length, ops: operationLogs.value.length }
})

/* ---------------- 图表 ---------------- */
const resultOption = computed(() => ({
  color: ['#99B6B4', '#D48982'],
  tooltip: { ...tooltip, trigger: 'item', formatter: '{b}<br/>{c} 次（{d}%）' },
  legend: { ...legendBase, orient: 'vertical', right: 6, top: 'center', itemGap: 11 },
  series: [
    {
      type: 'pie',
      radius: ['52%', '76%'],
      center: ['36%', '50%'],
      itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 6 },
      label: { show: false },
      emphasis: { scale: true, label: { show: true, formatter: '{b}\n{c} 次', fontSize: 12, color: '#2F3E3D' } },
      data: [
        { name: '登录成功', value: summary.value.success },
        { name: '登录失败', value: summary.value.failed }
      ]
    }
  ]
}))

const trendOption = computed(() => {
  const days = []
  const labels = []
  for (let i = 6; i >= 0; i -= 1) {
    const d = new Date()
    d.setDate(d.getDate() - i)
    const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
    days.push(key)
    labels.push(key.slice(5))
  }
  const counts = days.map(
    (day) => loginLogs.value.filter((item) => String(item.createdAt || '').startsWith(day)).length
  )
  return {
    color: PALETTE,
    tooltip: { ...tooltip, trigger: 'axis' },
    grid: { ...gridBase, top: 24 },
    xAxis: { ...catAxis, data: labels, boundaryGap: false },
    yAxis: { ...valAxis, name: '次', nameTextStyle: { color: C_SUB, fontSize: 11 } },
    series: [
      {
        name: '登录尝试',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        lineStyle: { width: 2.6 },
        areaStyle: { color: areaGradient('#99B6B4') },
        data: counts
      }
    ]
  }
})
</script>

<template>
  <div class="ap-page">
    <PageHeader
      title="操作审计"
      feature="F-ADM-04"
      desc="管理员登录（含失败原因）与敏感操作（分配账号、停用、重置密码、额度调整等）全量留痕，只读展示、不支持修改与删除。"
      :tags="['登录留痕', '敏感操作留痕', '只读']"
    >
      <template #actions>
        <el-button :loading="loading" @click="load">
          <el-icon><Refresh /></el-icon>
          <span style="margin-left: 6px">刷新</span>
        </el-button>
      </template>
    </PageHeader>

    <div class="grid-2">
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">登录结果分布</div>
          <span class="ap-muted">最近 {{ summary.total }} 条登录记录</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="resultOption" :height="272" />
        </div>
      </div>
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">近 7 天登录尝试</div>
          <span class="soft-tag" :class="summary.failed ? 'soft-tag--accent' : 'soft-tag--success'">
            失败 {{ summary.failed }} 次
          </span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="trendOption" :height="272" />
        </div>
      </div>
    </div>

    <div class="ap-card">
      <div class="ap-card__head">
        <div class="ap-card__title">审计日志</div>
        <div class="ap-toolbar">
          <template v-if="tab === 'login'">
            <el-input v-model="loginKeyword" placeholder="搜索账号 / IP / 失败原因" clearable style="width: 230px">
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
            <el-select v-model="loginResult" style="width: 120px">
              <el-option label="全部" value="全部" />
              <el-option label="成功" value="成功" />
              <el-option label="失败" value="失败" />
            </el-select>
          </template>
          <template v-else>
            <el-input v-model="opKeyword" placeholder="搜索账号 / 模块 / 动作 / 业务号" clearable style="width: 260px">
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
            <span class="ap-muted">共 {{ summary.ops }} 条操作记录</span>
          </template>
        </div>
      </div>

      <div class="ap-card__body">
        <el-tabs v-model="tab">
          <el-tab-pane label="登录日志" name="login">
            <el-table :data="filteredLogins" stripe v-loading="loading">
              <el-table-column label="时间" width="180">
                <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
              </el-table-column>
              <el-table-column prop="username" label="账号" width="150">
                <template #default="{ row }"><span class="mono">{{ row.username }}</span></template>
              </el-table-column>
              <el-table-column label="结果" width="110">
                <template #default="{ row }">
                  <span class="soft-tag" :class="row.result === 1 ? 'soft-tag--success' : 'soft-tag--accent'">
                    {{ row.result === 1 ? '成功' : '失败' }}
                  </span>
                </template>
              </el-table-column>
              <el-table-column label="失败原因" width="150">
                <template #default="{ row }">{{ row.failReason || '—' }}</template>
              </el-table-column>
              <el-table-column label="来源 IP" width="150">
                <template #default="{ row }"><span class="mono">{{ row.clientIp || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="设备 / 客户端" min-width="220" show-overflow-tooltip>
                <template #default="{ row }">{{ row.userAgent || '—' }}</template>
              </el-table-column>
              <template #empty>
                <el-empty description="暂无登录记录" />
              </template>
            </el-table>
          </el-tab-pane>

          <el-tab-pane label="操作日志" name="operation">
            <el-table :data="filteredOps" stripe v-loading="loading">
              <el-table-column label="时间" width="180">
                <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
              </el-table-column>
              <el-table-column prop="username" label="操作人" width="150">
                <template #default="{ row }"><span class="mono">{{ row.username }}</span></template>
              </el-table-column>
              <el-table-column label="模块" width="150">
                <template #default="{ row }">
                  <span class="soft-tag soft-tag--primary">{{ MODULE_LABEL[row.module] || row.module }}</span>
                </template>
              </el-table-column>
              <el-table-column label="动作" width="150">
                <template #default="{ row }">{{ ACTION_LABEL[row.action] || row.action }}</template>
              </el-table-column>
              <el-table-column label="业务号" width="180">
                <template #default="{ row }"><span class="mono">{{ row.bizNo || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="来源 IP" min-width="150">
                <template #default="{ row }"><span class="mono">{{ row.clientIp || '—' }}</span></template>
              </el-table-column>
              <template #empty>
                <el-empty description="暂无操作记录" />
              </template>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>
  </div>
</template>

<style scoped>
.grid-2 {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
}
@media (max-width: 1200px) {
  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
