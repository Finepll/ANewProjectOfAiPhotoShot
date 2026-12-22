const store = require('./utils/store')
const api = require('./utils/request')

function emptyMember() {
  return { active: false, planCode: '', planName: '', expireAt: '', benefits: [] }
}

function dateOnly(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 10)
}

App({
  globalData: {
    // 当前登录用户
    user: null,
    // F-ACC-02 协议与肖像权授权状态
    agreements: null,
    // F-ACC-03 / F-ACC-04 本地隐私模式与云端授权
    privacy: null,
    // 拍摄/导入得到的原图临时路径
    sourcePhoto: '',
    sourceFrom: '', // camera | album
    // 当前选中的模板 / 证件照规格
    activeTemplate: null,
    activeSpec: null,
    activeIdBackdropColor: '',
    // 最近一次导出的成品（用于 result 页）
    lastResult: null,
    // 余额/额度（演示数据，正式环境由服务端下发）
    quota: 0,
    // 会员状态（服务端 /api/pay/member 为准，本地只做缓存）
    member: { active: false, planCode: '', planName: '', expireAt: '', benefits: [] }
  },

  onLaunch() {
    store.ensureSeed()
    this.refreshGlobal()
    this.syncRemoteAccount()
  },

  onShow() {
    this.refreshGlobal()
    this.syncRemoteAccount()
  },

  refreshGlobal() {
    const user = store.getUser()
    const agreements = store.getAgreements()
    const privacy = store.getPrivacy()
    const member = store.getMember()
    this.globalData.user = user
    this.globalData.agreements = agreements
    this.globalData.privacy = privacy
    this.globalData.quota = store.getQuota()
    this.globalData.member = member
  },

  /** 服务端会员状态 → 本机缓存；额度也一并以服务端为准 */
  applyMemberStatus(status) {
    if (!status) return null
    const member = {
      active: !!status.active,
      planCode: status.planCode || '',
      planName: status.planName || '',
      effectiveAt: dateOnly(status.effectiveAt),
      expireAt: dateOnly(status.expireAt),
      orderNo: status.orderNo || '',
      benefits: Array.isArray(status.benefits) ? status.benefits : [],
      daysLeft: status.daysLeft || 0
    }
    store.setMember(member)
    if (typeof status.quotaBalance === 'number') store.setQuota(status.quotaBalance)
    this.refreshGlobal()
    return member
  },

  /** 支付订单视图 → 本机会员与额度（只在服务端结算成功后调用） */
  applyPaymentView(view, benefits, planType) {
    if (!view) return null
    const current = store.getMember() || emptyMember()
    let member = current
    // 单次包（planType=2）不改变会员身份，只增加额度
    if (view.memberActive && planType !== 2) {
      const samePlan = current.planCode === view.planCode
      member = {
        active: true,
        planCode: view.planCode,
        planName: view.memberPlanName || view.planName || current.planName,
        expireAt: dateOnly(view.memberExpireAt),
        orderNo: view.orderNo,
        benefits: benefits && benefits.length ? benefits : samePlan ? current.benefits || [] : []
      }
      store.setMember(member)
    }
    if (typeof view.quotaBalance === 'number') store.setQuota(view.quotaBalance)
    this.refreshGlobal()
    return member
  },

  /** 启动/回前台时同步服务端资料与会员状态；失败不阻塞页面 */
  syncRemoteAccount() {
    if (!store.getToken()) return Promise.resolve(null)
    const now = Date.now()
    if (this._lastSyncAt && now - this._lastSyncAt < 5000) return Promise.resolve(null)
    this._lastSyncAt = now
    return api
      .fetchMe()
      .then((data) => {
        store.applyProfile(data)
        this.refreshGlobal()
        return api.fetchMemberStatus()
      })
      .then((status) => this.applyMemberStatus(status))
      .catch((err) => {
        if (err && (err.code === 20001 || err.code === 20002)) {
          store.clearAccount()
          this.refreshGlobal()
        }
        return null
      })
  },

  /** 需要登录态的页面在 onShow 里调用，未登录返回 false */
  ensureLogin(silent) {
    this.refreshGlobal()
    // 登录态以令牌为准：邮箱明文不落本机，只保留掩码用于展示
    const logged = !!store.getToken() && !!this.globalData.user
    if (!logged && !silent) {
      wx.navigateTo({ url: '/pages/login/index' })
    }
    return logged
  },

  /** F-ACC-02：使用云端能力/提交作品前必须已完成肖像权授权 */
  ensureAgreement() {
    this.refreshGlobal()
    if (!this.globalData.agreements || !this.globalData.agreements.portrait) {
      wx.showModal({
        title: '需要肖像权授权',
        content: '首次使用需阅读并同意《肖像权使用与授权协议》，承诺仅使用本人照片。',
        confirmText: '去阅读',
        cancelText: '暂不使用',
        success: (res) => {
          if (res.confirm) wx.navigateTo({ url: '/pages/agreement/index?type=portrait' })
        }
      })
      return false
    }
    return true
  }
})
