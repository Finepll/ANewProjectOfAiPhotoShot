<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ChartBox from '../components/ChartBox.vue'
import { getMemberPlansOverview, createMemberPlan, updateMemberPlan, updateMemberPlanStatus, deleteMemberPlan } from '../api/admin'
import { usePlansStore } from '../stores/plans'
import { PALETTE, C_SUB, tooltip, legendBase, gridBase, catAxis, valAxis, barGradient, areaGradient } from '../utils/chartTheme'

const benefitOptions = [
  '每日 5 张免费额度',
  '每日 30 次免费额度',
  '云增强免费用量（20 次/月）',
  '高清无水印导出',
  '虚拟影楼全部背景模板',
  '风格化主题包全解锁',
  '优先生成队列'
]

/* 规格数据放 store 里，看板的待办要读同一份。
   原先这里 `ref(plans.map(...))` 自己复制一份，页面里改完年卡生效日期，
   看板待办那句仍念旧日期。 */
const plansStore = usePlansStore()
const list = computed(() => plansStore.list)

const stats = ref({ userTotal: 0, memberCount: 0, conversion: 0, totalSales: 0, arpu: 0 })
const planSales = ref({ names: [], amounts: [], counts: [] })
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const data = await getMemberPlansOverview()
    plansStore.replaceAll(data.plans || [])
    stats.value = data.stats || stats.value
    planSales.value = data.planSales || { names: [], amounts: [], counts: [] }
  } catch (err) {
    ElMessage.error(err.message || '会员规格加载失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)

const onlineCount = computed(() => list.value.filter((item) => item.status).length)
const canCreate = computed(() => list.value.length < 2)
const missingTier = computed(() => list.value.some((item) => item.modelTier === 'HIGH') ? 'STANDARD' : 'HIGH')
const totalSales = computed(() => Number(stats.value.totalSales || 0))

/* 两处原先都是写死的数字：
   - 付费转化率写死 14.2%，用户页那头也是 14.2%，但那边是从 userStats 算出来的
     （6842 / 48260），两处各写一份，改一处就对不上了；
   - ARPU 写死 ¥27.3，而它能从已有数据推出来：累计销售额 ÷ 会员用户数 = 51.1。
     27.3 既不等于累计销售额÷会员数（51.1），也不等于÷累计用户数（7.2），
     也不等于÷累计销量（28.0）——是个没有出处的数。 */
const memberShare = computed(() => Number(stats.value.conversion || 0))
const arpu = computed(() => Number(stats.value.arpu || 0))

function nowText() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

const dialog = reactive({ visible: false, mode: 'edit', form: {} })

function openEdit(row) {
  dialog.mode = row ? 'edit' : 'create'
  dialog.form = row
    ? {
        planCode: row.planCode || row.id,
        planName: row.planName || row.name,
        planType: 1,
        price: Number(row.price || 0),
        originPrice: Number(row.originPrice ?? row.origin ?? 0),
        durationDays: Number(row.durationDays ?? (Number.parseInt(row.duration) || 0)),
        quotaGain: Number(row.quotaGain ?? (Number.parseInt(row.grant) || 0)),
        modelTier: row.modelTier || 'STANDARD',
        exportMaxEdge: Number(row.exportMaxEdge || 2400),
        tag: row.tag || '',
        benefits: [...(row.benefits || [])],
        upgrade: row.upgrade || '不支持折算升级',
        recommend: !!row.recommend,
        status: !!row.status,
        effectAt: row.effectAt && row.effectAt !== '—' ? row.effectAt : ''
      }
    : {
        planCode: '',
        planName: '',
        planType: 1,
        price: 19,
        originPrice: 29,
        durationDays: 30,
        quotaGain: 20,
        modelTier: missingTier.value,
        exportMaxEdge: 2400,
        tag: '',
        benefits: [],
        upgrade: '按剩余天数折算 50%',
        recommend: false,
        status: false,
        effectAt: nowText()
      }
  dialog.visible = true
}

async function submit() {
  if (!dialog.form.planName?.trim()) {
    ElMessage.warning('请填写规格名称')
    return
  }
  /* 价格校验。原先两个输入框只有 :min="0"，提交时一个数都不查，于是能存出
     「售价 0 元」的规格；原价也没和售价比较过，能存出「原价 9 元、售价 19 元」——
     页面上那条删除线原价反而比售价低，看着像在加价卖。
     这类不可能的输入必须当场拒绝，不能静默存进去。 */
  const price = Number(dialog.form.price)
  const origin = Number(dialog.form.originPrice)
  if (!Number.isFinite(price) || price <= 0) {
    ElMessage.warning('售价必须大于 0 元')
    return
  }
  if (!Number.isFinite(origin) || origin < price) {
    ElMessage.warning(`原价（¥${Number.isFinite(origin) ? origin : 0}）不能低于售价（¥${price}），否则划线价看着像加价`)
    return
  }
  if (!dialog.form.benefits.length) {
    ElMessage.warning('至少勾选一项会员权益')
    return
  }
  if (Number(dialog.form.durationDays) <= 0) {
    ElMessage.warning('按天会员的有效天数必须大于 0')
    return
  }
  const payload = {
    planCode: dialog.form.planCode || undefined,
    planName: dialog.form.planName.trim(),
    planType: 1,
    price,
    originPrice: origin,
    durationDays: Number(dialog.form.durationDays) || 0,
    quotaGain: Number(dialog.form.quotaGain) || 0,
    modelTier: dialog.form.modelTier,
    exportMaxEdge: Number(dialog.form.exportMaxEdge) || 2400,
    benefits: dialog.form.benefits,
    upgradePolicy: dialog.form.upgrade,
    tag: dialog.form.tag,
    recommend: !!dialog.form.recommend,
    status: !!dialog.form.status,
    effectiveAt: dialog.form.effectAt || null
  }
  try {
    if (dialog.mode === 'edit') {
      await updateMemberPlan(dialog.form.planCode, payload)
    } else {
      await createMemberPlan(payload)
    }
    await load()
    ElMessage.success(dialog.mode === 'edit' ? '规格已更新并写入数据库' : '新规格已创建并写入数据库')
    dialog.visible = false
  } catch (err) {
    ElMessage.error(err.message || '规格保存失败')
  }
}

async function toggleStatus(row) {
  const next = !!row.status
  try {
    await updateMemberPlanStatus(row.planCode || row.id, { status: next ? 1 : 0, reason: '管理端上下架' })
    await load()
    ElMessage.success(`「${row.name}」已${next ? '上架' : '下架'}并同步到数据库`)
  } catch (err) {
    row.status = !next
    ElMessage.error(err.message || '上下架失败')
  }
}

async function removePlan(row) {
  try {
    await ElMessageBox.confirm(`确认删除规格「${row.name || row.planName}」？已产生订单或会员记录的规格只能下架。`, '删除会员规格', {
      type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  try {
    await deleteMemberPlan(row.planCode || row.id, '管理端删除')
    await load()
    dialog.visible = false
    ElMessage.success('规格已删除')
  } catch (err) {
    ElMessage.error(err.message || '删除失败')
  }
}

const salesOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'axis', axisPointer: { type: 'shadow' } },
  legend: { ...legendBase, top: 0, right: 8, data: ['销量（单）', '销售额（元）'] },
  grid: { ...gridBase, top: 42, left: 4, right: 48 },
  xAxis: { ...catAxis, data: planSales.value.names },
  yAxis: [
    { ...valAxis, name: '单', nameTextStyle: { color: C_SUB, fontSize: 11 } },
    { ...valAxis, name: '元', splitLine: { show: false }, nameTextStyle: { color: C_SUB, fontSize: 11 } }
  ],
  series: [
    {
      name: '销量（单）',
      type: 'bar',
      barWidth: 18,
      itemStyle: { borderRadius: [0, 0, 0, 0], color: barGradient('#99B6B4') },
      data: planSales.value.counts
    },
    {
      name: '销售额（元）',
      type: 'line',
      yAxisIndex: 1,
      smooth: true,
      symbolSize: 7,
      lineStyle: { width: 2.4 },
      areaStyle: { color: areaGradient('#D48982', 0.22, 0.01) },
      data: planSales.value.amounts
    }
  ]
}))

const revenueOption = computed(() => ({
  color: PALETTE,
  tooltip: { ...tooltip, trigger: 'item', formatter: '{b}<br/>¥{c}（{d}%）' },
  legend: { ...legendBase, bottom: 0, left: 'center' },
  series: [
    {
      type: 'pie',
      radius: ['46%', '72%'],
      center: ['50%', '44%'],
      itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 0 },
      label: { color: C_SUB, fontSize: 11, formatter: '{b}\n{d}%' },
      data: planSales.value.names.map((name, index) => ({ name, value: planSales.value.amounts[index] }))
    }
  ]
}))
</script>

<template>
  <div v-loading="loading" class="ap-page">
    <PageHeader
      title="会员规格与权益配置"
      feature="F-ADM-05"
      desc="会员仅保留普通 / 超级两个档位；每档固定一个按天规格，价格、权益、额度、上下架与生效时间统一配置并实时同步至小程序端。"
      :tags="['两档会员', '权益项配置', '实时上下架']"
    >
      <template #actions>
        <el-button @click="ElMessage.info('规格写库与操作审计接口将在第二阶段接入')">
          <el-icon><Document /></el-icon>
          <span style="margin-left: 6px">变更记录</span>
        </el-button>
        <el-button type="primary" :disabled="!canCreate" :title="canCreate ? '' : '普通 / 超级两档均已存在'" @click="openEdit(null)">
          <el-icon><Plus /></el-icon>
          <span style="margin-left: 6px">{{ canCreate ? '新增缺失档位' : '两档已齐全' }}</span>
        </el-button>
      </template>
    </PageHeader>

    <div class="summary">
      <div class="summary__item ap-card ap-card--hover">
        <span class="ap-sub">在售规格</span>
        <strong class="num">{{ onlineCount }} / {{ list.length }}</strong>
      </div>
      <div class="summary__item ap-card ap-card--hover">
        <span class="ap-sub">累计销售额</span>
        <strong class="num">¥ {{ totalSales.toLocaleString() }}</strong>
      </div>
      <div class="summary__item ap-card ap-card--hover">
        <span class="ap-sub">付费转化率</span>
        <strong class="num">{{ memberShare }} %</strong>
      </div>
      <div class="summary__item ap-card ap-card--hover">
        <span class="ap-sub">ARPU</span>
        <strong class="num">¥ {{ arpu }}</strong>
      </div>
    </div>

    <div class="plan-grid">
      <div
        v-for="row in list"
        :key="row.id"
        class="plan ap-card ap-card--hover"
        :class="{ 'plan--off': !row.status, 'plan--rec': row.recommend }"
      >
        <div class="plan__head">
          <div>
            <div class="plan__name-row">
              <span class="plan__name">{{ row.name }}</span>
              <span class="soft-tag" :class="row.modelTier === 'HIGH' ? 'soft-tag--warm' : 'soft-tag--primary'">
                {{ row.tier || (row.modelTier === 'HIGH' ? '超级会员' : '普通会员') }}
              </span>
              <span v-if="row.recommend" class="soft-tag soft-tag--accent">推荐</span>
            </div>
            <div class="ap-muted">{{ row.type }} · {{ row.duration }}</div>
          </div>
          <el-switch v-model="row.status" @change="toggleStatus(row)" />
        </div>
        <div class="plan__price">
          <span class="plan__currency">¥</span>
          <span class="plan__amount num">{{ row.price }}</span>
          <span class="plan__origin num">¥{{ row.origin }}</span>
        </div>
        <ul class="plan__benefits">
          <li v-for="item in row.benefits" :key="item">
            <el-icon :size="13"><Select /></el-icon>
            {{ item }}
          </li>
        </ul>
        <div class="plan__meta">
          <div>会员档位：{{ row.tier || (row.modelTier === 'HIGH' ? '超级会员' : '普通会员') }}</div>
          <div>升级折算：{{ row.upgrade }}</div>
          <div>生效时间：{{ row.effectAt }}</div>
          <div>累计售出：{{ (row.sellCount || 0).toLocaleString() }} 单</div>
        </div>
        <div class="plan__foot">
          <el-button size="small" @click="openEdit(row)">
            <el-icon><Edit /></el-icon>
            <span style="margin-left: 4px">编辑</span>
          </el-button>
          <span class="soft-tag" :class="row.status ? 'soft-tag--success' : 'soft-tag--mute'">
            {{ row.status ? '在售' : '已下架' }}
          </span>
        </div>
      </div>
    </div>

    <div class="grid-2">
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">各规格累计销量与销售额</div>
          <span class="ap-muted">全部已支付订单 · MySQL 实时</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="salesOption" :height="300" />
        </div>
      </div>
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">收入占比</div>
          <span class="soft-tag soft-tag--warm">升级折算不计入</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="revenueOption" :height="300" />
        </div>
      </div>
    </div>

    <el-dialog
      v-model="dialog.visible"
      :title="dialog.mode === 'create' ? '新增会员规格' : `编辑规格 · ${dialog.form.planName}`"
      width="620px"
    >
      <el-form :model="dialog.form" label-width="104px">
        <el-form-item label="规格名称" required>
          <el-input v-model="dialog.form.planName" placeholder="例如：普通月卡 / 超级月卡" />
        </el-form-item>
        <el-form-item label="会员档位" required>
          <el-radio-group v-model="dialog.form.modelTier" :disabled="dialog.mode === 'edit'">
            <el-radio-button value="STANDARD">普通会员</el-radio-button>
            <el-radio-button value="HIGH">超级会员</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="售价 / 原价">
          <!-- :min="0.1" 挡住「0 元规格」这种不可能值；上界给个 9999，
               免得把 19999 误输成 199990 这种多打一位的数存进去 -->
          <el-input-number v-model="dialog.form.price" :min="0.01" :max="9999" :precision="2" :step="1" />
          <span class="ap-muted" style="margin: 0 8px">原价</span>
          <el-input-number v-model="dialog.form.originPrice" :min="0" :max="9999" :precision="2" :step="1" />
        </el-form-item>
        <el-form-item label="有效天数" required>
          <el-input-number v-model="dialog.form.durationDays" :min="1" :max="3650" :step="1" />
          <span class="ap-muted" style="margin-left: 10px">两档均为按天会员，建议 30 天</span>
        </el-form-item>
        <el-form-item label="赠送额度" required>
          <el-input-number v-model="dialog.form.quotaGain" :min="0" :max="100000" :step="1" />
          <span class="ap-muted" style="margin-left: 10px">购买后写入额度账户与流水</span>
        </el-form-item>
        <el-form-item label="导出长边">
          <el-input-number v-model="dialog.form.exportMaxEdge" :min="600" :max="6000" :step="100" />
          <span class="ap-muted" style="margin-left: 10px">像素，云增强导出上限</span>
        </el-form-item>
        <el-form-item label="权益项" required>
          <el-checkbox-group v-model="dialog.form.benefits" class="benefit-group">
            <el-checkbox v-for="item in benefitOptions" :key="item" :value="item" border>{{ item }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="升级折算">
          <el-select v-model="dialog.form.upgrade" style="width: 100%">
            <el-option label="按剩余天数折算 50%" value="按剩余天数折算 50%" />
            <el-option label="按剩余天数折算 60%" value="按剩余天数折算 60%" />
            <el-option label="按剩余天数折算 70%" value="按剩余天数折算 70%" />
            <el-option label="不支持折算升级" value="不支持折算升级" />
          </el-select>
        </el-form-item>
        <el-form-item label="展示标签">
          <el-input v-model="dialog.form.tag" maxlength="16" placeholder="例如：推荐 / 最划算 / 尝鲜" style="width: 220px" />
        </el-form-item>
        <el-form-item label="生效时间">
          <el-date-picker
            v-model="dialog.form.effectAt"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm"
            placeholder="选择生效时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="推荐位 / 上架">
          <el-switch v-model="dialog.form.recommend" active-text="设为推荐" inactive-text="不推荐" inline-prompt />
          <span style="width: 20px"></span>
          <el-switch v-model="dialog.form.status" active-text="上架" inactive-text="下架" inline-prompt />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button v-if="dialog.mode === 'edit'" type="danger" plain @click="removePlan(dialog.form)">删除规格</el-button>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" @click="submit">保存规格</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.summary {
  display: grid;
  gap: 14px;
  grid-template-columns: repeat(4, minmax(0, 1fr));
}
@media (max-width: 1100px) {
  .summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.summary__item {
  padding: 14px 18px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.summary__item strong {
  font-size: 22px;
  letter-spacing: -0.4px;
}

.plan-grid {
  display: grid;
  gap: 16px;
  grid-template-columns: repeat(auto-fill, minmax(268px, 1fr));
}

.plan {
  position: relative;
  padding: 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  overflow: hidden;
}

.plan--off {
  opacity: 0.72;
  filter: saturate(0.7);
}

.plan--rec {
  border-color: var(--c-primary-light);
  box-shadow: 0 12px 26px -18px rgba(47, 62, 61, 0.5);
}

.plan__name-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.plan__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.plan__name {
  font-size: 16px;
  font-weight: 600;
}

.plan__price {
  display: flex;
  align-items: baseline;
  gap: 4px;
  color: var(--c-primary-deep);
}

.plan__currency {
  font-size: 14px;
}

.plan__amount {
  font-size: 30px;
  font-weight: 700;
  letter-spacing: -0.6px;
}

.plan__origin {
  margin-left: 6px;
  font-size: 12px;
  color: var(--c-text-mute);
  text-decoration: line-through;
}

.plan__benefits {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 7px;
  font-size: 12.5px;
  color: var(--c-text-sub);
}

.plan__benefits li {
  display: flex;
  align-items: center;
  gap: 6px;
}

.plan__benefits .el-icon {
  color: var(--c-primary);
}

.plan__meta {
  font-size: 11.5px;
  color: var(--c-text-mute);
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding-top: 10px;
  border-top: 1px dashed var(--c-border);
  margin-top: auto;
}

.plan__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.benefit-group {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.benefit-group :deep(.el-checkbox) {
  margin-right: 0;
  width: 100%;
}

.grid-2 {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
}
@media (max-width: 1200px) {
  .grid-2 {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
