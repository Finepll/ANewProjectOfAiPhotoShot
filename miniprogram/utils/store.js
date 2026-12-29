/**
 * 本地存储封装 —— 小程序端所有数据默认只落本机（F-ACC-03 本地隐私模式）
 * 正式环境接入后端后，把这里替换成 wx.request 即可。
 */
const tokenUtil = require('./token')

const KEYS = {
  user: 'ap_user',
  token: 'ap_token',
  consents: 'ap_consents',
  agreements: 'ap_agreements',
  privacy: 'ap_privacy',
  member: 'ap_member',
  quota: 'ap_quota',
  works: 'ap_works',
  drafts: 'ap_drafts',
  orders: 'ap_orders',
  seeded: 'ap_seeded',
  freq: 'ap_freq'
}

function todayStr() {
  const d = new Date()
  const pad = (n) => (n < 10 ? '0' + n : '' + n)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

function read(key, fallback) {
  try {
    const value = wx.getStorageSync(key)
    return value === '' || value === undefined || value === null ? fallback : value
  } catch (e) {
    return fallback
  }
}

function write(key, value) {
  try {
    wx.setStorageSync(key, value)
  } catch (e) {
    wx.showToast({ title: '本地存储写入失败', icon: 'none' })
  }
}

function isDemoWork(item) {
  return !!(item && (item.demo === true || String(item.id || '').indexOf('WK-DEMO-') === 0))
}

function realWorks() {
  const list = read(KEYS.works, [])
  return (Array.isArray(list) ? list : []).filter((item) => !isDemoWork(item))
}

/** 首次启动初始化本机配置；导出记录不预置任何演示数据 */
function ensureSeed() {
  if (read(KEYS.seeded, false)) {
    const stored = read(KEYS.works, [])
    if (Array.isArray(stored) && stored.some(isDemoWork)) {
      write(KEYS.works, stored.filter((item) => !isDemoWork(item)))
    }
    return
  }
  const mock = require('./mock')
  write(KEYS.agreements, { portrait: false, privacy: false, service: false, signedAt: '' })
  write(KEYS.privacy, { localMode: true, cloudAllowed: false, faceFeatureSaved: false, autoCleanDays: 7, upCount: 0 })
  write(KEYS.freq, { date: todayStr(), count: 0 })
  write(KEYS.member, { active: false, planId: '', planName: '', expireAt: '', benefits: [] })
  write(KEYS.quota, mock.SEED_QUOTA)
  write(KEYS.works, [])
  write(KEYS.orders, mock.SEED_ORDERS)
  write(KEYS.drafts, [])
  write(KEYS.seeded, true)
}

module.exports = {
  KEYS,
  ensureSeed,

  /* ---------------- 账号 ---------------- */
  getUser: () => read(KEYS.user, null),
  setUser: (user) => write(KEYS.user, user),

  /* ---------------- 登录态令牌（唯一允许持久化的账号信息） ---------------- */
  getToken() {
    const token = read(KEYS.token, '')
    if (!token) return ''
    if (!tokenUtil.isUsable(token)) {
      write(KEYS.token, '')
      write(KEYS.user, null)
      return ''
    }
    return token
  },
  setToken: (token) => write(KEYS.token, token),

  /** 退出登录：清除令牌与账号展示信息，额度/协议凭证按合规要求不留残留 */
  clearAccount() {
    write(KEYS.token, '')
    write(KEYS.user, null)
  },

  /**
   * 用登录响应刷新本机信息（F-ACC-01）。
   * 邮箱明文不落本机：只保留掩码用于展示，令牌单独存放。
   */
  applyLogin(data) {
    const info = (data && data.user) || {}
    const user = {
      id: info.id,
      emailMask: info.emailMasked || '',
      nickname: info.nickname || '影友',
      avatarText: (info.nickname || '影').slice(0, 1),
      registerAt: info.registerAt || '',
      lastLoginAt: info.lastLoginAt || '',
      loginCount: info.loginCount || 0
    }
    write(KEYS.user, user)
    if (data && data.token) write(KEYS.token, data.token)
    if (data && data.quota && typeof data.quota.balance === 'number') write(KEYS.quota, data.quota.balance)
    if (data && data.signedAgreements) {
      const current = read(KEYS.agreements, {})
      const map = { PORTRAIT: 'portrait', PRIVACY: 'privacy', SERVICE: 'service' }
      Object.keys(map).forEach((code) => {
        current[map[code]] = data.signedAgreements.indexOf(code) > -1
      })
      write(KEYS.agreements, current)
    }
    return user
  },

  /** 用「我的」接口响应刷新本机信息（额度、隐私开关、协议状态） */
  applyProfile(data) {
    if (!data) return null
    const user = {
      id: data.id,
      emailMask: data.emailMasked || '',
      nickname: data.nickname || '影友',
      avatarText: (data.nickname || '影').slice(0, 1),
      registerAt: data.registerAt || '',
      lastLoginAt: data.lastLoginAt || '',
      loginCount: data.loginCount || 0
    }
    write(KEYS.user, user)
    if (typeof data.quotaBalance === 'number') write(KEYS.quota, data.quotaBalance)
    if (data.privacy) {
      write(KEYS.privacy, {
        localMode: data.privacy.localMode === 1,
        cloudAllowed: data.privacy.cloudAllowed === 1,
        faceFeatureSaved: data.privacy.faceFeatureSaved === 1,
        autoCleanDays: data.privacy.autoCleanDays,
        upCount: data.privacy.upCount || 0,
        updatedAt: data.privacy.updatedAt || ''
      })
    }
    if (data.consents && data.consents.length) {
      const current = read(KEYS.agreements, {})
      const map = { PORTRAIT: 'portrait', PRIVACY: 'privacy', SERVICE: 'service' }
      let latest = ''
      data.consents.forEach((item) => {
        current[map[item.code]] = !!item.effective
        if (item.effective && item.signedAt && String(item.signedAt) > latest) latest = String(item.signedAt)
      })
      current.signedAt = latest
      write(KEYS.agreements, current)
      write(KEYS.consents, data.consents)
    }
    return user
  },

  getAgreements: () => read(KEYS.agreements, { portrait: false, privacy: false, service: false, signedAt: '' }),
  signAgreement(type) {
    const current = read(KEYS.agreements, {})
    current[type] = true
    current.signedAt = new Date().toLocaleString('zh-CN')
    write(KEYS.agreements, current)
    return current
  },

  /** 服务端协议存证快照（只含协议编号、版本、签署时间与指纹） */
  getConsents: () => read(KEYS.consents, []),
  setConsents: (list) => write(KEYS.consents, list),

  /* ---------------- 隐私 ---------------- */
  getPrivacy: () => read(KEYS.privacy, { localMode: true, cloudAllowed: false, faceFeatureSaved: false, autoCleanDays: 7, upCount: 0 }),
  setPrivacy: (privacy) => write(KEYS.privacy, privacy),

  /* ---------------- F-ID / F-OUT 每日频次（默认 5 张，仅本机统计） ---------------- */
  getFreq() {
    const today = todayStr()
    const freq = read(KEYS.freq, { date: today, count: 0 })
    if (freq.date !== today) {
      const reset = { date: today, count: 0 }
      write(KEYS.freq, reset)
      return reset
    }
    return freq
  },
  bumpFreq() {
    const today = todayStr()
    const freq = module.exports.getFreq()
    const next = { date: today, count: (freq.count || 0) + 1 }
    write(KEYS.freq, next)
    return next
  },

  /* ---------------- F-CLD-02 云端上行计数（仅本机统计，断网也如实展示） ---------------- */
  bumpUpCount() {
    const privacy = read(KEYS.privacy, {})
    privacy.upCount = (privacy.upCount || 0) + 1
    write(KEYS.privacy, privacy)
    return privacy.upCount
  },

  /* ---------------- 会员与额度 ---------------- */
  getMember: () => read(KEYS.member, { active: false, planId: '', planName: '', expireAt: '', benefits: [] }),
  setMember: (member) => write(KEYS.member, member),

  getQuota: () => read(KEYS.quota, 0),
  setQuota: (value) => write(KEYS.quota, value),

  setAgreements: (agreements) => write(KEYS.agreements, agreements),

  /* ---------------- 作品（导出记录：只存元信息） ---------------- */
  createWorkId: () => 'WK-' + Date.now() + '-' + Math.random().toString(36).slice(2, 6).toUpperCase(),
  getWorks: () => realWorks(),
  upsertWork(work) {
    if (!work || !work.id) return realWorks()
    const list = realWorks()
    const index = list.findIndex((item) => item.id === work.id)
    if (index > -1) list[index] = Object.assign({}, list[index], work)
    else list.unshift(work)
    write(KEYS.works, list.slice(0, 60))
    return list
  },
  addWork(work) {
    return module.exports.upsertWork(work)
  },
  removeWork(id) {
    const list = realWorks().filter((item) => item.id !== id)
    write(KEYS.works, list)
    return list
  },
  updateWork(id, patch) {
    const list = realWorks().map((item) => (item.id === id ? Object.assign({}, item, patch) : item))
    write(KEYS.works, list)
    return list
  },
  clearWorks() {
    write(KEYS.works, [])
    return []
  },

  /* ---------------- 草稿（F-EDT-03 临时暂存） ---------------- */
  getDrafts: () => read(KEYS.drafts, []),
  saveDraft(draft) {
    const list = read(KEYS.drafts, [])
    const index = list.findIndex((item) => item.id === draft.id)
    if (index > -1) list[index] = draft
    else list.unshift(draft)
    write(KEYS.drafts, list.slice(0, 20))
    return list
  },
  removeDraft(id) {
    const list = read(KEYS.drafts, []).filter((item) => item.id !== id)
    write(KEYS.drafts, list)
    return list
  },
  clearDrafts() {
    write(KEYS.drafts, [])
    return []
  },

  /* ---------------- 订单 ---------------- */
  getOrders: () => read(KEYS.orders, []),
  setOrders: (orders) => write(KEYS.orders, Array.isArray(orders) ? orders : []),
  addOrder(order) {
    const list = read(KEYS.orders, [])
    list.unshift(order)
    write(KEYS.orders, list)
    return list
  },
  updateOrder(id, patch) {
    const list = read(KEYS.orders, []).map((item) => (item.id === id ? Object.assign({}, item, patch) : item))
    write(KEYS.orders, list)
    return list
  }
}
