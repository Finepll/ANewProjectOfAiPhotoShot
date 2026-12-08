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

// const BASE_URL = 'http://127.0.0.1:3000/api'
const BASE_URL = 'http://172.20.10.3:3000/api'
// 开发环境：微信开发者工具需勾选「详情 → 本地设置 → 不校验合法域名」
// 正式环境：换成 https 备案域名并在小程序后台配置 request 合法域名

const TOKEN_KEY = 'ap_token'

function getToken() {
  try {
    return wx.getStorageSync(TOKEN_KEY) || ''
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

module.exports = {
  BASE_URL,
  TOKEN_KEY,
  getToken,
  setToken,
  clearToken,
  request,
  sendEmailLoginCode,
  loginByEmail,
  fetchMe,
  signAgreement,
  revokeAgreement,
  updatePrivacy,
  quotaFlows,
  logout
}
