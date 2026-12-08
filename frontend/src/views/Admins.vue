<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ChartBox from '../components/ChartBox.vue'
import { useAuthStore } from '../stores/auth'
import { createAdmin, listAdminRoles, listAdmins, resetAdminPassword, updateAdminStatus } from '../api/admin'
import { C_SUB, tooltip, gridBase, catAxis, valAxis, barGradient } from '../utils/chartTheme'

/**
 * 管理员与权限（F-ADM-03）。
 * 分配制：后台不提供自助注册，账号由超管在此页分配；密码由后端 BCrypt 存储，首次登录强制修改。
 */

const auth = useAuthStore()
const list = ref([])
const roleOptions = ref([])
const loading = ref(false)
const keyword = ref('')
const roleFilter = ref('全部')

const ROLE_LABEL = { SUPER_ADMIN: '超级管理员', OPS: '运营专员', AUDITOR: '审计员' }
const isSuper = computed(() => auth.isSuper)

/** 服务端登录策略（读 application.yml 的 app.admin.login.*，不在前端改） */
const policy = reactive({ failLimit: 5, lockMinutes: 30, mustChange: true, audit: true })

function roleName(code) {
  return ROLE_LABEL[code] || code
}

function roleTone(role) {
  if (role === 'SUPER_ADMIN') return 'soft-tag--accent'
  if (role === 'OPS') return 'soft-tag--primary'
  return 'soft-tag--mute'
}

function fmt(value) {
  return value ? String(value).replace('T', ' ') : '—'
}

const filtered = computed(() =>
  list.value.filter((item) => {
    const kw = keyword.value.trim()
    const matchKeyword = !kw || item.username.includes(kw) || (item.realName || '').includes(kw)
    const matchRole = roleFilter.value === '全部' || (item.roles || []).includes(roleFilter.value)
    return matchKeyword && matchRole
  })
)

async function load() {
  loading.value = true
  try {
    const [admins, roles] = await Promise.all([listAdmins(), listAdminRoles()])
    list.value = admins || []
    roleOptions.value = roles || []
  } catch (err) {
    ElMessage.error(err.message || '加载管理员列表失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)

/* ---------------- 分配新账号 ---------------- */
const createDialog = reactive({ visible: false, loading: false })

const createForm = reactive({
  username: '',
  realName: '',
  phoneMasked: '',
  emailMasked: '',
  roleCode: 'OPS',
  password: ''
})

function openCreate() {
  Object.assign(createForm, {
    username: '',
    realName: '',
    phoneMasked: '',
    emailMasked: '',
    roleCode: 'OPS',
    password: ''
  })
  createDialog.visible = true
}

async function submitCreate() {
  if (!createForm.username || !createForm.password) {
    ElMessage.warning('请填写账号与初始密码')
    return
  }
  createDialog.loading = true
  try {
    await createAdmin({ ...createForm })
    ElMessage.success('账号已分配，请通过内部渠道把初始密码交给本人（首次登录需改密）')
    createDialog.visible = false
    load()
  } catch (err) {
    ElMessage.error(err.message || '分配账号失败')
  } finally {
    createDialog.loading = false
  }
}

/* ---------------- 重置密码 ---------------- */
const resetDialog = reactive({ visible: false, loading: false, row: null, newPassword: '', reason: '' })

function openReset(row) {
  resetDialog.row = row
  resetDialog.newPassword = ''
  resetDialog.reason = ''
  resetDialog.visible = true
}

async function submitReset() {
  if (!resetDialog.newPassword) {
    ElMessage.warning('请输入新的初始密码')
    return
  }
  resetDialog.loading = true
  try {
    await resetAdminPassword(resetDialog.row.id, {
      newPassword: resetDialog.newPassword,
      reason: resetDialog.reason
    })
    ElMessage.success('密码已重置，对方下次登录必须修改')
    resetDialog.visible = false
    load()
  } catch (err) {
    ElMessage.error(err.message || '重置密码失败')
  } finally {
    resetDialog.loading = false
  }
}

/* ---------------- 启用 / 停用 ---------------- */
async function toggleActive(row) {
  const disable = row.status === 1
  try {
    await ElMessageBox.confirm(
      disable
        ? `停用后「${row.username}」将无法再登录后台，确认停用？`
        : `确认启用「${row.username}」？启用后按原角色恢复权限。`,
      disable ? '停用管理员' : '启用管理员',
      { type: 'warning', confirmButtonText: disable ? '确认停用' : '确认启用', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await updateAdminStatus(row.id, { status: disable ? 0 : 1, reason: disable ? '后台停用' : '后台启用' })
    ElMessage.success(disable ? '账号已停用' : '账号已启用')
    load()
  } catch (err) {
    ElMessage.error(err.message || '操作失败')
  }
}

/* ---------------- 图表 ---------------- */
const roleChartOption = computed(() => {
  const codes = ['SUPER_ADMIN', 'OPS', 'AUDITOR']
  const counts = codes.map((code) => list.value.filter((item) => (item.roles || []).includes(code)).length)
  return {
    tooltip: { ...tooltip, trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { ...gridBase, top: 16, right: 40 },
    xAxis: { ...valAxis, splitLine: { show: false }, axisLabel: { show: false } },
    yAxis: {
      ...catAxis,
      inverse: true,
      data: codes.map(roleName),
      axisLabel: { color: C_SUB, fontSize: 11 }
    },
    series: [
      {
        type: 'bar',
        barWidth: 13,
        itemStyle: { borderRadius: [0, 0, 0, 0], color: barGradient('#99B6B4') },
        label: { show: true, position: 'right', color: C_SUB, fontSize: 11, formatter: '{c} 人' },
        data: counts
      }
    ]
  }
})
</script>

<template>
  <div class="ap-page">
    <PageHeader
      title="管理员与权限管理"
      feature="F-ADM-03"
      desc="后台账号为分配制：系统不提供自助注册，由超级管理员在此分配账号与角色；密码以 BCrypt 存储，首次登录强制修改，连续失败 5 次锁定 30 分钟。"
      :tags="['分配制账号', 'BCrypt 存储', '失败锁定']"
    >
      <template #actions>
        <el-button type="primary" :disabled="!isSuper" @click="openCreate">
          <el-icon><Plus /></el-icon>
          <span style="margin-left: 6px">分配新账号</span>
        </el-button>
      </template>
    </PageHeader>

    <el-alert
      v-if="!isSuper"
      type="info"
      show-icon
      :closable="false"
      title="当前账号不是超级管理员：可以查看列表，但不能分配账号、停用账号或重置他人密码"
      style="margin-bottom: 16px"
    />

    <div class="grid-2">
      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">角色人数分布</div>
          <span class="ap-muted">共 {{ list.length }} 个后台账号</span>
        </div>
        <div class="ap-card__body">
          <ChartBox :option="roleChartOption" :height="272" />
        </div>
      </div>

      <div class="ap-card">
        <div class="ap-card__head">
          <div class="ap-card__title">登录与安全策略</div>
          <span class="soft-tag soft-tag--warm">服务端配置</span>
        </div>
        <div class="ap-card__body policy">
          <div class="policy__row"><span>连续失败锁定阈值</span><b>{{ policy.failLimit }} 次</b></div>
          <div class="policy__row"><span>锁定时长</span><b>{{ policy.lockMinutes }} 分钟</b></div>
          <div class="policy__row"><span>密码存储方式</span><b>BCrypt（加盐哈希）</b></div>
          <div class="policy__row"><span>首次登录强制改密</span><b>{{ policy.mustChange ? '开启' : '关闭' }}</b></div>
          <div class="policy__row"><span>登录 / 操作留痕</span><b>{{ policy.audit ? '全量写入审计' : '关闭' }}</b></div>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="策略在服务端 application.yml（app.admin.login.*）调整，前端只做展示，避免被绕过"
            style="margin-top: 6px"
          />
        </div>
      </div>
    </div>

    <div class="ap-card">
      <div class="ap-card__head">
        <div class="ap-card__title">管理员列表</div>
        <div class="ap-toolbar">
          <el-input v-model="keyword" placeholder="搜索账号 / 姓名" clearable style="width: 210px">
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-select v-model="roleFilter" style="width: 160px">
            <el-option label="全部角色" value="全部" />
            <el-option v-for="item in roleOptions" :key="item[0]" :label="item[1]" :value="item[0]" />
          </el-select>
          <el-button :loading="loading" @click="load">
            <el-icon><Refresh /></el-icon>
            <span style="margin-left: 6px">刷新</span>
          </el-button>
        </div>
      </div>
      <div class="ap-card__body">
        <el-table :data="filtered" stripe v-loading="loading">
          <el-table-column prop="id" label="编号" width="80" />
          <el-table-column prop="username" label="账号" width="140">
            <template #default="{ row }"><span class="mono">{{ row.username }}</span></template>
          </el-table-column>
          <el-table-column prop="realName" label="姓名" width="120" />
          <el-table-column label="角色" width="140">
            <template #default="{ row }">
              <span class="soft-tag" :class="roleTone((row.roles || [])[0])">
                {{ roleName((row.roles || [])[0]) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="权限点" width="110">
            <template #default="{ row }">
              <span class="num">{{ (row.permissions || []).length }} 项</span>
            </template>
          </el-table-column>
          <el-table-column label="手机号（脱敏）" width="140">
            <template #default="{ row }"><span class="mono">{{ row.phoneMasked || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="邮箱（脱敏）" width="180">
            <template #default="{ row }"><span class="mono">{{ row.emailMasked || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="最近登录" width="180">
            <template #default="{ row }">{{ fmt(row.lastLoginAt) }}</template>
          </el-table-column>
          <el-table-column label="登录失败" width="150">
            <template #header>
              <span>登录失败<span class="ap-muted">（≥{{ policy.failLimit }} 次标红）</span></span>
            </template>
            <template #default="{ row }">
              <span class="num" :class="{ 'fail-warn': row.failCount >= policy.failLimit }">{{ row.failCount }} 次</span>
            </template>
          </el-table-column>
          <el-table-column label="最近 IP" width="140">
            <template #default="{ row }"><span class="mono">{{ row.lastLoginIp || '—' }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="150">
            <template #default="{ row }">
              <span class="soft-tag" :class="row.status === 1 ? 'soft-tag--success' : 'soft-tag--mute'">
                {{ row.status === 1 ? '启用' : '已停用' }}
              </span>
              <span v-if="row.locked" class="soft-tag soft-tag--accent" style="margin-left: 4px">锁定中</span>
              <span
                v-else-if="row.mustChangePassword === 1"
                class="soft-tag soft-tag--warm"
                style="margin-left: 4px"
              >
                待改密
              </span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="200" fixed="right">
            <template #default="{ row }">
              <el-button link type="warning" :disabled="!isSuper" @click="openReset(row)">重置密码</el-button>
              <el-button
                link
                :type="row.status === 1 ? 'danger' : 'success'"
                :disabled="!isSuper || row.id === auth.admin?.id"
                @click="toggleActive(row)"
              >
                {{ row.status === 1 ? '停用' : '启用' }}
              </el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="没有符合条件的管理员账号" />
          </template>
        </el-table>
      </div>
    </div>

    <!-- 分配新账号 -->
    <el-dialog v-model="createDialog.visible" title="分配管理员账号" width="480px">
      <el-alert
        type="warning"
        show-icon
        :closable="false"
        title="密码由系统用 BCrypt 加盐存储，对方首次登录必须修改初始密码"
        style="margin-bottom: 14px"
      />
      <el-form label-position="top">
        <el-form-item label="登录账号（3~32 位字母 / 数字 / 下划线）">
          <el-input v-model="createForm.username" placeholder="例如 service02" />
        </el-form-item>
        <el-form-item label="初始密码（8~32 位，需含字母与数字）">
          <el-input v-model="createForm.password" placeholder="例如 photo2026" show-password />
        </el-form-item>
        <el-form-item label="姓名">
          <el-input v-model="createForm.realName" placeholder="真实姓名或花名" />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="createForm.roleCode" style="width: 100%">
            <el-option v-for="item in roleOptions" :key="item[0]" :label="item[1]" :value="item[0]" />
          </el-select>
        </el-form-item>
        <el-form-item label="手机号（仅填掩码，服务端不存明文）">
          <el-input v-model="createForm.phoneMasked" placeholder="138****0003" />
        </el-form-item>
        <el-form-item label="邮箱（仅填掩码）">
          <el-input v-model="createForm.emailMasked" placeholder="ab***@photoshot.com" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="createDialog.loading" @click="submitCreate">确认分配</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码 -->
    <el-dialog v-model="resetDialog.visible" title="重置密码" width="440px">
      <p class="ap-muted" style="margin-top: 0">
        目标账号：<span class="mono">{{ resetDialog.row?.username }}</span>
      </p>
      <el-form label-position="top">
        <el-form-item label="新的初始密码（8~32 位，需含字母与数字）">
          <el-input v-model="resetDialog.newPassword" placeholder="例如 photo2027" show-password />
        </el-form-item>
        <el-form-item label="重置原因（写入操作审计）">
          <el-input v-model="resetDialog.reason" placeholder="例如：本人申请，已通过工单核验" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="resetDialog.loading" @click="submitReset">确认重置</el-button>
      </template>
    </el-dialog>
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

.policy {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.policy__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  color: var(--c-text-sub);
}

.policy__row b {
  color: var(--c-text);
}

.fail-warn {
  color: var(--c-accent-dark);
  font-weight: 600;
}
</style>
