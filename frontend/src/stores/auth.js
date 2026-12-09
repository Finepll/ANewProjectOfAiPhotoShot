import { defineStore } from 'pinia'
import request, { TOKEN_KEY, INFO_KEY } from '../utils/request'

/**
 * 登录态（F-ADM-01）。
 * 后台为分配制：没有注册入口，账号由超管分配或部署引导配置创建。
 * 令牌来自后端 JWT（12 小时），角色与权限点也在登录响应里一起下发。
 */

/** 角色码 → 中文名 / 前端短码 */
const ROLE_LABEL = { SUPER_ADMIN: '超级管理员', OPS: '运营专员', AUDITOR: '审计员' }
const ROLE_KEY = { SUPER_ADMIN: 'super', OPS: 'ops', AUDITOR: 'auditor' }

function readInfo() {
  try {
    return JSON.parse(localStorage.getItem(INFO_KEY) || 'null')
  } catch (e) {
    return null
  }
}

/** 把后端登录响应整理成侧边栏 / 顶栏直接可用的形状 */
function toAdminInfo(data) {
  const info = data.admin || {}
  const roleCode = (data.roles || [])[0] || 'OPS'
  const displayName = info.realName || info.username
  return {
    id: info.id,
    account: info.username,
    name: displayName,
    role: ROLE_LABEL[roleCode] || roleCode,
    roleKey: ROLE_KEY[roleCode] || 'ops',
    phone: info.phoneMasked,
    email: info.emailMasked,
    roles: data.roles || [],
    permissions: data.permissions || [],
    avatarText: (displayName || 'A').slice(0, 1),
    lastLoginAt: data.lastLoginAt,
    lastLoginIp: data.lastLoginIp,
    loginAt: new Date().toLocaleString('zh-CN')
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    admin: readInfo(),
    /** 首次登录 / 被重置密码后：必须先改密才能使用其他功能 */
    mustChangePassword: false
  }),
  getters: {
    /* 会话完整才算已登录：token 与 admin 信息分两个 localStorage key 存，可能只剩一个 */
    isLogin: (state) => !!state.token && !!state.admin,
    isSuper: (state) => (state.admin?.roles || []).includes('SUPER_ADMIN'),
    isAuditor: (state) => (state.admin?.roles || []).includes('AUDITOR'),
    displayName: (state) => state.admin?.name || '未登录',
    /** 权限点判断：超管放行全部 */
    canAccess: (state) => (perm) =>
      (state.admin?.roles || []).includes('SUPER_ADMIN') || (state.admin?.permissions || []).includes(perm)
  },
  actions: {
    async login({ username, password }) {
      const data = await request({ url: '/admin/auth/login', method: 'post', data: { username, password } })
      this.token = data.token
      this.admin = toAdminInfo(data)
      this.mustChangePassword = !!data.mustChangePassword
      localStorage.setItem(TOKEN_KEY, this.token)
      localStorage.setItem(INFO_KEY, JSON.stringify(this.admin))
      return { admin: this.admin, mustChangePassword: this.mustChangePassword }
    },

    /** 改密（后端同时清除「必须改密」标记） */
    async changePassword({ oldPassword, newPassword }) {
      await request({
        url: '/admin/auth/change-password',
        method: 'post',
        data: { oldPassword, newPassword }
      })
      this.mustChangePassword = false
    },

    /** 刷新页面后校验令牌是否仍然有效，并同步最新角色与权限 */
    async fetchMe() {
      if (!this.token) return null
      const data = await request({ url: '/admin/auth/me', method: 'get' })
      this.admin = toAdminInfo(data)
      this.mustChangePassword = !!data.mustChangePassword
      localStorage.setItem(INFO_KEY, JSON.stringify(this.admin))
      return this.admin
    },

    logout() {
      // JWT 无状态：端上清除即可，服务端只做入口收敛
      request({ url: '/admin/auth/logout', method: 'post' }).catch(() => {})
      this.token = ''
      this.admin = null
      this.mustChangePassword = false
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(INFO_KEY)
    }
  }
})
