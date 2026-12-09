import request from '../utils/request'

/**
 * 后台账号相关接口（F-ADM-01 登录 / F-ADM-03 管理员与权限 / F-ADM-04 审计）。
 * 后台不提供自助注册：账号只能由超管分配（createAdmin）或由部署引导配置创建。
 */

/* ---------------- 登录与本人信息 ---------------- */

/** 账号密码登录：失败 5 次锁 30 分钟 */
export function adminLogin(data) {
  return request({ url: '/admin/auth/login', method: 'post', data })
}

/** 当前登录管理员资料与权限（刷新页面后恢复登录态） */
export function adminMe() {
  return request({ url: '/admin/auth/me', method: 'get' })
}

/** 修改密码（首次登录强制改密也走这里） */
export function adminChangePassword(data) {
  return request({ url: '/admin/auth/change-password', method: 'post', data })
}

export function adminLogout() {
  return request({ url: '/admin/auth/logout', method: 'post' })
}

/* ---------------- 管理员与权限（仅超级管理员） ---------------- */

/** 管理员列表（含角色、权限点、锁定与停用状态） */
export function listAdmins() {
  return request({ url: '/admin/admins', method: 'get' })
}

/** 角色下拉：[角色码, 角色名] */
export function listAdminRoles() {
  return request({ url: '/admin/admins/roles', method: 'get' })
}

/** 分配新账号（初始密码，对方首次登录必须改密） */
export function createAdmin(data) {
  return request({ url: '/admin/admins', method: 'post', data })
}

/** 启用 / 停用账号 */
export function updateAdminStatus(id, data) {
  return request({ url: `/admin/admins/${id}/status`, method: 'put', data })
}

/** 重置他人密码 */
export function resetAdminPassword(id, data) {
  return request({ url: `/admin/admins/${id}/reset-password`, method: 'post', data })
}

/* ---------------- 审计（超级管理员 / 审计员） ---------------- */

export function listLoginLogs(limit = 50) {
  return request({ url: '/admin/audit/login-logs', method: 'get', params: { limit } })
}

export function listOperationLogs(limit = 50) {
  return request({ url: '/admin/audit/operation-logs', method: 'get', params: { limit } })
}

/* ---------------- 管理端只读数据（MySQL → 页面） ---------------- */

export function getDashboardOverview() {
  return request({ url: '/admin/dashboard/overview', method: 'get' })
}

export function getTemplatesOverview() {
  return request({ url: '/admin/templates', method: 'get' })
}

export function getUsersOverview() {
  return request({ url: '/admin/users', method: 'get' })
}

export function getUserQuotaFlows(userId) {
  return request({ url: `/admin/users/${userId}/quota-flows`, method: 'get' })
}

export function getMemberPlansOverview() {
  return request({ url: '/admin/member/plans', method: 'get' })
}

export function getMemberOrdersOverview() {
  return request({ url: '/admin/member/orders', method: 'get' })
}

export function getMemberRefundsOverview() {
  return request({ url: '/admin/member/refunds', method: 'get' })
}

export function getCloudTasksOverview() {
  return request({ url: '/admin/cloud-tasks', method: 'get' })
}

export function getServiceLedgerOverview() {
  return request({ url: '/admin/service-ledger', method: 'get' })
}

export function getNotificationsSummary() {
  return request({ url: '/admin/notifications/summary', method: 'get' })
}
