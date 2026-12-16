const app = getApp()
const api = require('../../utils/request')
const store = require('../../utils/store')

const FILTERS = ['全部', '待支付', '支付中', '已支付', '已关闭', '退款中', '已退款']
const REFUND_REASONS = ['误操作下单', '重复购买', '功能与描述不符', '不再需要', '其他原因']
const EMPTY_MEMBER = { active: false, planCode: '', planName: '', expireAt: '', benefits: [] }

function formatAmount(value) {
  return Number(value || 0).toFixed(2).replace(/\.00$/, '')
}

function formatDateTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 19)
}

function formatDate(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 10)
}

function mapOrder(item) {
  return {
    id: item.orderNo,
    orderNo: item.orderNo,
    planCode: item.planCode,
    planName: item.planName,
    amount: item.amount,
    amountText: formatAmount(item.amount),
    status: item.statusText,
    statusCode: item.status,
    channel: item.channel === 'WECHAT' ? '微信支付' : item.channel || '微信支付',
    tradeNo: item.transactionId || '',
    createdAt: formatDateTime(item.createdAt),
    paidAt: formatDateTime(item.paidAt),
    quotaGain: item.quotaGain || 0,
    mock: !!item.mock,
    memberActive: !!item.memberActive,
    memberExpireAt: formatDate(item.memberExpireAt)
  }
}

Page({
  data: {
    tab: 'benefit',
    member: EMPTY_MEMBER,
    quota: 0,
    orders: [],
    filters: FILTERS,
    filter: '全部',
    filtered: [],
    daysLeft: 0,
    expiring: false,
    remote: false,
    loading: false,
    loadError: '',
    mockMode: true,
    logged: false
  },

  onShow() {
    app.refreshGlobal()
    this.setData({ logged: !!store.getToken() })
    this.refreshLocal()
    this.syncRemote()
  },

  refreshLocal() {
    const member = app.globalData.member || EMPTY_MEMBER
    let daysLeft = 0
    if (member.active && member.expireAt) {
      const target = new Date(member.expireAt.replace(/-/g, '/'))
      daysLeft = Math.max(0, Math.ceil((target.getTime() - Date.now()) / 86400000))
    }
    this.setData({
      member,
      quota: app.globalData.quota || 0,
      daysLeft,
      expiring: !!member.active && daysLeft <= 7
    })
  },

  /** 订单与会员状态全部来自服务端；本地只缓存展示，不作为结算依据 */
  syncRemote() {
    if (!store.getToken()) {
      this.setData({ remote: false, loading: false, orders: [], filtered: [] })
      return
    }
    this.setData({ logged: true })
    this.setData({ loading: true, loadError: '' })
    api
      .listPaymentOrders(50)
      .then((list) => {
        const orders = (list || []).map(mapOrder)
        store.setOrders(orders)
        this.setData({ orders, remote: true, loading: false }, () => this.applyFilter())
      })
      .catch((err) => {
        this.setData({
          loading: false,
          loadError: (err && err.message) || '订单加载失败'
        })
        if (err && (err.code === 20001 || err.code === 20002)) {
          store.clearAccount()
          app.refreshGlobal()
          this.refreshLocal()
        }
      })

    api
      .fetchMemberStatus()
      .then((status) => {
        app.applyMemberStatus(status)
        this.setData({ mockMode: status.mock !== false })
        this.refreshLocal()
      })
      .catch(() => {
        /* 会员状态失败不影响订单列表展示 */
      })
  },

  retryLoad() {
    this.syncRemote()
  },

  applyFilter() {
    const filter = this.data.filter
    const filtered = filter === '全部'
      ? this.data.orders
      : this.data.orders.filter((item) => item.status === filter)
    this.setData({ filtered })
  },

  switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.tab })
  },

  setFilter(e) {
    this.setData({ filter: e.currentTarget.dataset.filter }, () => this.applyFilter())
  },

  /* ---------------- F-PAY-04 订单操作 ---------------- */
  continuePay(e) {
    const id = e.currentTarget.dataset.id
    const order = this.data.orders.find((item) => item.id === id)
    if (!order) return
    if (!order.mock) {
      wx.showModal({
        title: '需要重新下单',
        content: '真实微信支付未保存本次预支付参数，请回到会员页重新下单。',
        showCancel: false
      })
      return
    }
    wx.showModal({
      title: '继续支付（模拟）',
      content: `订单 ${order.orderNo} · ¥${order.amountText}。将由服务端 mock-success 完成结算，不会产生真实扣款。`,
      confirmText: '模拟支付',
      success: (res) => {
        if (!res.confirm) return
        wx.showLoading({ title: '结算中' })
        api
          .mockPaySuccess(order.id)
          .then(() => api.queryPaymentOrder(order.id))
          .then(() => api.fetchMemberStatus().then((status) => app.applyMemberStatus(status)).catch(() => {}))
          .then(() => {
            wx.hideLoading()
            this.refreshLocal()
            this.syncRemote()
            wx.showToast({ title: '已结算', icon: 'success' })
          })
          .catch((err) => {
            wx.hideLoading()
            wx.showModal({
              title: '结算失败',
              content: (err && err.message) || '请稍后重试',
              showCancel: false
            })
          })
      }
    })
  },

  cancelOrder(e) {
    const id = e.currentTarget.dataset.id
    wx.showModal({
      title: '关闭订单？',
      content: '未支付订单可随时关闭，关闭后需重新下单。',
      success: (res) => {
        if (!res.confirm) return
        api
          .closePaymentOrder(id)
          .then(() => {
            this.syncRemote()
            wx.showToast({ title: '订单已关闭', icon: 'none' })
          })
          .catch((err) => {
            wx.showToast({ title: (err && err.message) || '关闭失败', icon: 'none' })
          })
      }
    })
  },

  /* ---------------- F-PAY-05 退款 ---------------- */
  openRefund(e) {
    const id = e.currentTarget.dataset.id
    const order = this.data.orders.find((item) => item.id === id)
    if (!order) return
    if (!order.mock) {
      wx.showModal({
        title: '真实退款尚未开放',
        content: '真实微信退款需配置商户证书与退款回调；课程验收环境请使用 mock 订单进行退款演示。',
        showCancel: false
      })
      return
    }
    wx.showActionSheet({
      itemList: REFUND_REASONS,
      success: (pick) => {
        const reason = REFUND_REASONS[pick.tapIndex] || '其他原因'
        wx.showModal({
          title: '确认模拟退款',
          content: `订单 ${order.orderNo} 将退款 ¥${order.amountText}。系统会回收本单未消费额度并回滚会员时长；不产生真实资金流水，但会写入退款记录。`,
          confirmText: '确认退款',
          success: (res) => {
            if (!res.confirm) return
            wx.showLoading({ title: '退款中' })
            api
              .mockRefundOrder(order.id, { reasonCode: reason, reasonText: reason })
              .then(() => api.fetchMemberStatus())
              .then((status) => {
                app.applyMemberStatus(status)
                wx.hideLoading()
                this.refreshLocal()
                this.syncRemote()
                wx.showToast({ title: '退款已完成', icon: 'success' })
              })
              .catch((err) => {
                wx.hideLoading()
                wx.showModal({
                  title: '退款失败',
                  content: (err && err.message) || '请稍后重试',
                  showCancel: false
                })
              })
          }
        })
      }
    })
  },

  goMember() {
    wx.navigateTo({ url: '/pages/member/index' })
  },

  noop() {}
})
