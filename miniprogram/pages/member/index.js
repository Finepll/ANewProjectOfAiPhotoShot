const app = getApp()
const api = require('../../utils/request')
const store = require('../../utils/store')

const COMPARE_ROWS = [
  { key: 'duration', name: '有效期' },
  { key: 'quota', name: '云增强次数' },
  { key: 'hd', name: '无水印高清导出' },
  { key: 'studio', name: '影棚模板全解锁' },
  { key: 'price', name: '价格' }
]

const EMPTY_MEMBER = { active: false, planCode: '', planName: '', expireAt: '', benefits: [] }

function formatAmount(value) {
  const num = Number(value || 0)
  return num.toFixed(2).replace(/\.00$/, '')
}

function formatDateTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 19)
}

function mapPlan(item) {
  const benefits = Array.isArray(item.benefits) ? item.benefits : []
  const duration = item.durationText ||
    (item.planType === 2 ? item.quotaGain + ' 次额度 · 长期有效' : '有效 ' + item.durationDays + ' 天')
  return {
    code: item.planCode,
    id: item.planCode,
    name: item.planName,
    planType: item.planType,
    price: formatAmount(item.price),
    priceValue: Number(item.price || 0),
    origin: item.originPrice && Number(item.originPrice) > Number(item.price) ? formatAmount(item.originPrice) : '',
    duration,
    quotaGain: item.quotaGain || 0,
    benefits,
    tag: item.tag || '',
    recommend: !!item.recommend
  }
}

Page({
  data: {
    plans: [],
    compareRows: COMPARE_ROWS,
    compare: [],
    member: EMPTY_MEMBER,
    quota: 0,
    selected: null,
    selectedBenefitsText: '',
    showConfirm: false,
    paying: false,
    showResult: false,
    payMethod: '微信支付 · 课程验收模拟',
    lastOrder: null,
    loadingPlans: true,
    plansError: '',
    mockMode: true
  },

  onShow() {
    app.refreshGlobal()
    this.setData({
      member: app.globalData.member || EMPTY_MEMBER,
      quota: app.globalData.quota || 0
    })
    this.loadPlans()
    this.loadMember()
  },

  /* ---------------- 服务端规格与会员状态 ---------------- */

  loadPlans() {
    this.setData({ loadingPlans: true, plansError: '' })
    api
      .listMemberPlans()
      .then((list) => {
        const plans = (list || []).map(mapPlan)
        this.setData({
          plans,
          loadingPlans: false,
          compare: this.buildCompare(plans)
        })
      })
      .catch((err) => {
        this.setData({
          loadingPlans: false,
          plansError: (err && err.message) || '会员规格加载失败，请检查后端是否启动'
        })
      })
  },

  loadMember() {
    if (!store.getToken()) return
    api
      .fetchMemberStatus()
      .then((status) => {
        const member = app.applyMemberStatus(status)
        this.setData({
          member: member || EMPTY_MEMBER,
          quota: app.globalData.quota || 0,
          mockMode: status.mock !== false
        })
      })
      .catch((err) => {
        if (err && err.code === 20001) {
          wx.showToast({ title: '登录已失效，请重新登录', icon: 'none' })
        }
      })
  },

  retryPlans() {
    this.loadPlans()
  },

  /** 规格对比矩阵：全部按服务端字段生成 */
  buildCompare(plans) {
    return COMPARE_ROWS.map((row) => ({
      key: row.key,
      name: row.name,
      cells: plans.map((plan) => this.planValue(plan, row.key))
    }))
  },

  planValue(plan, key) {
    if (key === 'duration') return plan.duration
    if (key === 'quota') return plan.quotaGain + ' 次'
    if (key === 'hd') return '✓'
    if (key === 'studio') {
      const text = plan.benefits.join('')
      return text.indexOf('影棚') > -1 || text.indexOf('虚拟影楼') > -1 ? '✓' : '—'
    }
    if (key === 'price') return '¥' + plan.price
    return '—'
  },

  /* ---------------- F-PAY-01 橱窗 ---------------- */
  pickPlan(e) {
    const code = e.currentTarget.dataset.code
    const plan = this.data.plans.find((item) => item.code === code)
    if (!plan) return
    if (!app.ensureLogin()) return
    if (!app.ensureAgreement()) return
    this.setData({
      selected: plan,
      selectedBenefitsText: plan.benefits.join(' / ') || plan.duration,
      showConfirm: true
    })
  },

  closeConfirm() {
    if (this.data.paying) return
    this.setData({ showConfirm: false })
  },

  payMethodTap() {
    wx.showToast({
      title: this.data.mockMode ? '课程验收环境由服务端 mock 结算，不产生真实扣款' : '微信支付',
      icon: 'none'
    })
  },

  /* ---------------- F-PAY-02 下单与结算 ---------------- */
  confirmPay() {
    const plan = this.data.selected
    if (!plan || this.data.paying) return
    if (!app.ensureLogin()) return

    this.setData({ paying: true })
    const userId = (app.globalData.user && app.globalData.user.id) || '0'
    const idempotentKey = 'u' + userId + '-' + plan.code + '-' + Date.now() + '-' +
      Math.floor(Math.random() * 1000)

    api
      .createPayment({ planCode: plan.code, idempotentKey })
      .then((order) => {
        if (order.mock) {
          return api.mockPaySuccess(order.orderNo).then(() => api.queryPaymentOrder(order.orderNo))
        }
        if (!order.payment) return api.queryPaymentOrder(order.orderNo)
        return this.requestWxPayment(order.payment).then(() => this.pollOrder(order.orderNo, 0))
      })
      .then((view) => this.finishPay(view, plan))
      .catch((err) => this.payFailed(err))
  },

  requestWxPayment(payment) {
    return new Promise((resolve, reject) => {
      wx.requestPayment({
        timeStamp: payment.timeStamp,
        nonceStr: payment.nonceStr,
        package: payment.package,
        signType: payment.signType || 'RSA',
        paySign: payment.paySign,
        success: resolve,
        fail: (err) => {
          const message = (err && err.errMsg) || ''
          reject(new Error(message.indexOf('cancel') > -1 ? '已取消支付' : '支付未完成'))
        }
      })
    })
  },

  pollOrder(orderNo, attempt) {
    return api.queryPaymentOrder(orderNo).then((view) => {
      if (view.status === 2 || view.status > 2 || attempt >= 5) return view
      return new Promise((resolve) => setTimeout(resolve, 1000))
        .then(() => this.pollOrder(orderNo, attempt + 1))
    })
  },

  finishPay(view, plan) {
    const member = app.applyPaymentView(view, plan.benefits, plan.planType)
    const lastOrder = {
      orderNo: view.orderNo,
      planName: view.planName,
      amountText: formatAmount(view.amount),
      transactionId: view.transactionId || '—',
      quotaGain: view.quotaGain || 0,
      paidAt: formatDateTime(view.paidAt || new Date()),
      mock: !!view.mock
    }
    this.setData({
      paying: false,
      showConfirm: false,
      showResult: true,
      lastOrder,
      member: member || app.globalData.member || EMPTY_MEMBER,
      quota: app.globalData.quota || 0
    })
  },

  payFailed(err) {
    this.setData({ paying: false })
    if (err && err.message === '已取消支付') {
      wx.showToast({ title: '已取消支付', icon: 'none' })
      return
    }
    wx.showModal({
      title: '支付未完成',
      content: (err && err.message) || '请稍后重试，订单不会重复扣款',
      showCancel: false
    })
  },

  closeResult() {
    this.setData({ showResult: false, selected: null })
  },

  goOrders() {
    this.setData({ showResult: false })
    wx.navigateTo({ url: '/pages/orders/index' })
  },

  goCamera() {
    this.setData({ showResult: false })
    wx.switchTab({ url: '/pages/camera/index' })
  },

  noop() {}
})
