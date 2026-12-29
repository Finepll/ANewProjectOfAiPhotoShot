/**
 * 小程序端请求封装（对接 SpringBoot 后端）
 *
 * 约定（与后端 ApiResult 对齐）：HTTP 状态只表达链路是否通，业务结果看 body.code，0 = 成功。
 *  - 成功：resolve(body.data)，页面不用再层层解包；
 *  - 业务失败：reject(new Error(message))，err.code 为业务错误码；
 *  - 登录态失效（code 20001/20002 或 HTTP 401）：清除本机令牌。
 *
 * 【合规】登录态令牌是本机唯一持久化的账号信息；照片、蒙版与人脸特征一律不落服务端，也不在此封装里传输。
 */

// 开发环境：微信开发者工具需勾选「详情 → 本地设置 → 不校验合法域名」
// 默认：开发者工具走 127.0.0.1，真机/预览走电脑局域网 IP。
// 换网络时可在控制台执行 wx.setStorageSync('ap_api_base', 'http://你的IP:3000/api') 覆盖。
const DEVTOOLS_BASE = 'http://127.0.0.1:3000/api'
const LAN_BASE = 'http://192.168.9.105:3000/api'
const LEGACY_LAN_BASES = ['http://172.20.10.3:3000/api', 'http://10.252.6.125:3000/api']
const API_BASE_KEY = 'ap_api_base'
const API_BASE_VERSION_KEY = 'ap_api_base_version'
const API_BASE_VERSION = '2026-12-23-1'
const tokenUtil = require('./token')

function normalizeBase(url) {
  return String(url || '').trim().replace(/\/+$/, '')
}

function resolveBaseUrl() {
  try {
    if (wx.getStorageSync(API_BASE_VERSION_KEY) !== API_BASE_VERSION) {
      wx.removeStorageSync(API_BASE_KEY)
      wx.setStorageSync(API_BASE_VERSION_KEY, API_BASE_VERSION)
    } else {
      const saved = wx.getStorageSync(API_BASE_KEY)
      if (saved && LEGACY_LAN_BASES.indexOf(normalizeBase(saved)) === -1) return normalizeBase(saved)
    }
  } catch (e) {
    /* 本地存储不可用时使用默认地址 */
  }
  try {
    const info = wx.getSystemInfoSync()
    if (info.platform === 'devtools') return DEVTOOLS_BASE
  } catch (e) {
    /* 取不到平台信息时按真机处理 */
  }
  return LAN_BASE
}

let BASE_URL = resolveBaseUrl()

/** 切换后端地址（真机预览换网络时使用） */
function setApiBase(url) {
  BASE_URL = normalizeBase(url)
  try {
    wx.setStorageSync(API_BASE_KEY, BASE_URL)
  } catch (e) {
    /* 忽略存储失败，本次运行仍使用新地址 */
  }
  return BASE_URL
}

function getApiBase() {
  return BASE_URL
}

const TOKEN_KEY = 'ap_token'

function getToken() {
  try {
    const token = wx.getStorageSync(TOKEN_KEY) || ''
    if (!token) return ''
    if (!tokenUtil.isUsable(token)) {
      wx.removeStorageSync(TOKEN_KEY)
      return ''
    }
    return token
  } catch (e) {
    return ''
  }
}

function setToken(token) {
  try {
    if (token) wx.setStorageSync(TOKEN_KEY, token)
    else wx.removeStorageSync(TOKEN_KEY)
  } catch (e) {
    /* 忽略：本地存储不可用时仍可临时使用本次登录态 */
  }
}

function clearToken() {
  setToken('')
}

function request(options) {
  return new Promise((resolve, reject) => {
    const header = { 'Content-Type': 'application/json' }
    const token = getToken()
    if (token) header.Authorization = 'Bearer ' + token

    wx.request({
      url: BASE_URL + options.url,
      method: options.method || 'GET',
      data: options.data || {},
      header: header,
      timeout: options.timeout || 15000,
      success: (res) => {
        const body = res.data
        // 登录态失效：后端拦截器返回 HTTP 401
        if (res.statusCode === 401) {
          clearToken()
          reject(buildError(20001, (body && body.message) || '登录态已失效，请重新登录'))
          return
        }
        if (!body || typeof body.code === 'undefined') {
          reject(buildError(-1, '服务返回格式异常'))
          return
        }
        if (body.code === 0) {
          resolve(body.data)
          return
        }
        if (body.code === 20001 || body.code === 20002) {
          clearToken()
        }
        reject(buildError(body.code, body.message || '请求失败'))
      },
      fail: (err) => {
        reject(buildError(-1, (err && err.errMsg) || '网络异常，请检查后端是否已启动'))
      }
    })
  })
}

function buildError(code, message) {
  const error = new Error(message)
  error.code = code
  return error
}

/* ==================== 账号与协议接口（F-ACC-01 ~ F-ACC-04） ==================== */

/* ==================== 公开素材目录（F-SRV-02） ==================== */

/** 已上架模板与图像贴纸；返回真实 OSS URL，失败时由页面回退本地占位图 */
function fetchMaterialsManifest() {
  return request({ url: '/materials/manifest', method: 'GET', timeout: 8000 })
}

/** 下发邮箱登录验证码：10 分钟有效、60 秒频控、单日上限；开发模式响应里带 devCode */
function sendEmailLoginCode(email) {
  return request({ url: '/user/auth/email/code', method: 'POST', data: { email: email } })
}

/** 邮箱登录（未注册自动注册）；agreements 传 [{code, version}] 完成协议存证 */
function loginByEmail(payload) {
  return request({ url: '/user/auth/email/login', method: 'POST', data: payload })
}

/** 我的：资料 + 额度 + 隐私开关 + 协议状态 */
function fetchMe() {
  return request({ url: '/user/auth/me', method: 'GET' })
}

/** 签署协议：code 为 PORTRAIT / PRIVACY / SERVICE */
function signAgreement(code, version, deviceId) {
  return request({
    url: '/user/auth/agreement',
    method: 'POST',
    data: { code: code, version: version, deviceId: deviceId }
  })
}

/** 撤回授权 */
function revokeAgreement(code, version, reason) {
  return request({
    url: '/user/auth/agreement/revoke',
    method: 'POST',
    data: { code: code, version: version, reason: reason }
  })
}

/** 隐私开关：localMode / cloudAllowed / faceFeatureSaved / autoCleanDays */
function updatePrivacy(patch) {
  return request({ url: '/user/auth/privacy', method: 'PUT', data: patch })
}

/** 额度流水（近 N 条） */
function quotaFlows(limit) {
  return request({ url: '/user/auth/quota/flows', method: 'GET', data: { limit: limit || 20 } })
}

function logout() {
  return request({ url: '/user/auth/logout', method: 'POST' })
}

/* ==================== 会员与支付接口（F-PAY-01 ~ F-PAY-04） ==================== */
/* ==================== AI 文本规划（F-STU-02） ==================== */

/** 只发送文字，不上传照片；未配置模型时后端自动使用规则模式 */
function createPlan(text) {
  return request({ url: '/ai/plan', method: 'POST', data: { text: text }, timeout: 15000 })
}


/** 已上架会员规格：价格与权益全部以服务端为准 */
function listMemberPlans() {
  return request({ url: '/pay/plans', method: 'GET' })
}

/** 当前会员状态与剩余额度 */
function fetchMemberStatus() {
  return request({ url: '/pay/member', method: 'GET' })
}

/** 创建支付订单；金额、赠送额度由服务端按 planCode 计算 */
function createPayment(payload) {
  return request({ url: '/pay/wechat/jsapi', method: 'POST', data: payload })
}

/** 课程验收专用：mock 模式下由服务端完成支付入账 */
function mockPaySuccess(orderNo) {
  return request({ url: '/pay/wechat/mock-success', method: 'POST', data: { orderNo: orderNo } })
}

/** 课程验收专用：mock 模式下立即退款并回滚会员时长与未消费额度 */
function mockRefundOrder(orderNo, payload) {
  return request({
    url: '/pay/orders/' + encodeURIComponent(orderNo) + '/mock-refund',
    method: 'POST',
    data: payload || {}
  })
}

function queryPaymentOrder(orderNo) {
  return request({ url: '/pay/orders/' + encodeURIComponent(orderNo), method: 'GET' })
}

function listPaymentOrders(limit) {
  return request({ url: '/pay/orders', method: 'GET', data: { limit: limit || 50 } })
}

function closePaymentOrder(orderNo) {
  return request({ url: '/pay/orders/' + encodeURIComponent(orderNo) + '/close', method: 'POST' })
}

/* ==================== 云端生成（Qwen-Image-Edit，逐次授权） ==================== */

/** 上传 1 张照片到私有 OSS 并提交云端生成任务；authorized 必须由用户本次确认 */
function submitCloudTask(options) {
  return new Promise((resolve, reject) => {
    const header = {}
    const token = getToken()
    if (token) header.Authorization = 'Bearer ' + token
    wx.uploadFile({
      url: BASE_URL + '/cloud/tasks',
      filePath: options.filePath,
      name: 'file',
      header: header,
      timeout: 60000,
      formData: {
        capability: options.capability || 'IMAGE_EDIT',
        prompt: options.prompt || '',
        paramsJson: options.paramsJson || '{}',
        authScope: options.authScope || '',
        authorized: 'true'
      },
      success: (res) => {
        let body = null
        try {
          body = JSON.parse(res.data)
        } catch (e) {
          body = null
        }
        if (res.statusCode === 401) {
          clearToken()
          reject(buildError(20001, (body && body.message) || '登录态已失效，请重新登录'))
          return
        }
        if (!body || typeof body.code === 'undefined') {
          reject(buildError(-1, '服务返回格式异常'))
          return
        }
        if (body.code === 0) {
          resolve(body.data)
          return
        }
        if (body.code === 20001 || body.code === 20002) clearToken()
        reject(buildError(body.code, body.message || '云端任务提交失败'))
      },
      fail: (err) => {
        reject(buildError(-1, (err && err.errMsg) || '网络异常，请检查后端是否已启动'))
      }
    })
  })
}

function getCloudTask(taskNo) {
  return request({ url: '/cloud/tasks/' + encodeURIComponent(taskNo), method: 'GET', timeout: 15000 })
}

function downloadCloudResult(taskNo) {
  return new Promise((resolve, reject) => {
    if (!taskNo) {
      reject(buildError(10001, '缺少云端任务号'))
      return
    }
    const token = getToken()
    if (!token) {
      reject(buildError(20001, '登录态已失效，请重新登录'))
      return
    }
    wx.downloadFile({
      url: BASE_URL + '/cloud/tasks/' + encodeURIComponent(taskNo) + '/download',
      header: { Authorization: 'Bearer ' + token },
      timeout: 60000,
      success: (res) => {
        if (res.statusCode === 200 && res.tempFilePath) {
          resolve(res.tempFilePath)
          return
        }
        if (res.statusCode === 401) {
          clearToken()
          reject(buildError(20001, '登录态已失效，请重新登录'))
          return
        }
        if (res.statusCode === 404 || res.statusCode === 410) {
          reject(buildError(50005, '结果已过期或已被清理'))
          return
        }
        reject(buildError(-1, '下载失败（HTTP ' + res.statusCode + '）'))
      },
      fail: (err) => {
        const message = String((err && err.errMsg) || '')
        if (/url not in domain list/i.test(message)) {
          reject(buildError(-1, '后端域名未放行，请检查不校验合法域名设置'))
          return
        }
        if (/timeout/i.test(message)) {
          reject(buildError(-1, '下载超时，请稍后重试'))
          return
        }
        reject(buildError(-1, message || '下载失败，请稍后重试'))
      }
    })
  })
}

function listCloudTasks(limit) {
  return request({ url: '/cloud/tasks', method: 'GET', data: { limit: limit || 20 }, timeout: 15000 })
}

function cancelCloudTask(taskNo) {
  return request({ url: '/cloud/tasks/' + encodeURIComponent(taskNo) + '/cancel', method: 'POST', timeout: 15000 })
}

module.exports = {
  BASE_URL,
  getApiBase,
  setApiBase,
  TOKEN_KEY,
  getToken,
  setToken,
  clearToken,
  request,
  fetchMaterialsManifest,
  sendEmailLoginCode,
  loginByEmail,
  fetchMe,
  signAgreement,
  revokeAgreement,
  updatePrivacy,
  quotaFlows,
  listMemberPlans,
  fetchMemberStatus,
  createPlan,
  createPayment,
  mockPaySuccess,
  mockRefundOrder,
  queryPaymentOrder,
  listPaymentOrders,
  closePaymentOrder,
  submitCloudTask,
  getCloudTask,
  downloadCloudResult,
  listCloudTasks,
  cancelCloudTask,
  logout
}
