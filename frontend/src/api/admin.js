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

/** 模板新增 / 编辑：previewKey 必须是已通过 /admin/files/upload 留痕的 objectKey */
export function createTemplate(data) {
  return request({ url: '/admin/templates', method: 'post', data })
}

export function updateTemplate(templateCode, data) {
  return request({ url: `/admin/templates/${encodeURIComponent(templateCode)}`, method: 'put', data })
}

export function updateTemplateStatus(templateCode, data) {
  return request({ url: `/admin/templates/${encodeURIComponent(templateCode)}/status`, method: 'put', data })
}

export function deleteTemplate(templateCode, reason = '') {
  return request({ url: `/admin/templates/${encodeURIComponent(templateCode)}`, method: 'delete', params: { reason } })
}

/* ---------------- 单张图像贴纸明细 ---------------- */

export function createStickerItem(data) {
  return request({ url: '/admin/stickers', method: 'post', data })
}

export function updateStickerItem(stickerCode, data) {
  return request({ url: `/admin/stickers/${encodeURIComponent(stickerCode)}`, method: 'put', data })
}

export function updateStickerItemStatus(stickerCode, data) {
  return request({ url: `/admin/stickers/${encodeURIComponent(stickerCode)}/status`, method: 'put', data })
}

export function deleteStickerItem(stickerCode, reason = '') {
  return request({ url: `/admin/stickers/${encodeURIComponent(stickerCode)}`, method: 'delete', params: { reason } })
}

export function getUsersOverview() {
  return request({ url: '/admin/users', method: 'get' })
}

export function getUserQuotaFlows(userId) {
  return request({ url: `/admin/users/${userId}/quota-flows`, method: 'get' })
}

/** 用户封禁 / 解封：status=0 封禁，status=1 解封 */
export function updateUserStatus(userId, data) {
  return request({ url: `/admin/users/${userId}/status`, method: 'put', data })
}

/** 人工调整额度：delta 正数发放、负数扣减；后端生成流水号并写审计 */
export function adjustUserQuota(userId, data) {
  return request({ url: `/admin/users/${userId}/quota`, method: 'put', data })
}

export function getMemberPlansOverview() {
  return request({ url: '/admin/member/plans', method: 'get' })
}

export function createMemberPlan(data) {
  return request({ url: '/admin/member/plans', method: 'post', data })
}

export function updateMemberPlan(planCode, data) {
  return request({ url: `/admin/member/plans/${planCode}`, method: 'put', data })
}

export function updateMemberPlanStatus(planCode, data) {
  return request({ url: `/admin/member/plans/${planCode}/status`, method: 'put', data })
}

export function deleteMemberPlan(planCode, reason = '') {
  return request({ url: `/admin/member/plans/${planCode}`, method: 'delete', params: { reason } })
}

/** 管理端素材上传：返回 objectKey 与已写入 app_oss_object 的 url */
export function uploadAdminAsset(file, { category = 'BACKGROUND', bizType = '', bizId = '', onUploadProgress } = {}) {
  const form = new FormData()
  form.append('file', file)
  form.append('category', category)
  form.append('bizType', bizType)
  form.append('bizId', bizId)
  return request({
    url: '/admin/files/upload',
    method: 'post',
    data: form,
    timeout: 60000,
    onUploadProgress
  })
}

export function getMemberOrdersOverview() {
  return request({ url: '/admin/member/orders', method: 'get' })
}

/** 订单人工补发：只补缺失权益，已入账订单会被后端拒绝 */
export function redeliverMemberOrder(orderNo, data) {
  return request({ url: `/admin/member/orders/${orderNo}/redeliver`, method: 'post', data })
}

export function getMemberRefundsOverview() {
  return request({ url: '/admin/member/refunds', method: 'get' })
}

/** 退款审批：action=APPROVE|REJECT，驳回理由与审批意见必填 */
export function reviewMemberRefund(refundNo, data) {
  return request({ url: `/admin/member/refunds/${refundNo}/review`, method: 'post', data })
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
