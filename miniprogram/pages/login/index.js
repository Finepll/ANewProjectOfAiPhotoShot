const app = getApp()
const store = require('../../utils/store')
const api = require('../../utils/request')

/** 协议版本号：与后端 app.user.default-agreement-version 保持一致 */
const AGREEMENT_VERSION = 'V3.4'
const DEVICE_KEY = 'ap_device_id'
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

/**
 * 设备标识：随机生成、本机留存，仅用于协议存证与风控。
 * 【合规】不采集 IMEI / MAC / 机型指纹等硬件标识，也不做人脸或行为特征提取。
 */
function deviceId() {
  try {
    let id = wx.getStorageSync(DEVICE_KEY)
    if (!id) {
      id = 'mini-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
      wx.setStorageSync(DEVICE_KEY, id)
    }
    return id
  } catch (e) {
    return 'mini-unknown'
  }
}

Page({
  data: {
    email: '',
    code: '',
    agreed: false,
    counting: 0,
    sending: false,
    logging: false
  },

  onLoad() {
    const agreements = store.getAgreements()
    this.setData({ agreed: !!(agreements.portrait && agreements.privacy && agreements.service) })
  },

  onUnload() {
    this.clearTimer()
  },

  clearTimer() {
    if (this.timer) {
      clearInterval(this.timer)
      this.timer = null
    }
  },

  startCountdown(seconds) {
    this.clearTimer()
    this.setData({ counting: seconds })
    this.timer = setInterval(() => {
      const next = this.data.counting - 1
      if (next <= 0) {
        this.clearTimer()
        this.setData({ counting: 0 })
        return
      }
      this.setData({ counting: next })
    }, 1000)
  },

  onEmail(e) {
    this.setData({ email: e.detail.value.replace(/\s/g, '').slice(0, 64) })
  },

  onCode(e) {
    this.setData({ code: e.detail.value.replace(/\D/g, '').slice(0, 6) })
  },

  toggleAgree() {
    this.setData({ agreed: !this.data.agreed })
  },

  openDoc(e) {
    wx.navigateTo({ url: '/pages/agreement/index?type=' + e.currentTarget.dataset.type })
  },

  openFullDoc(e) {
    wx.navigateTo({ url: '/pages/agreement/index?type=' + (e.currentTarget.dataset.type || 'portrait') })
  },

  /* ---------------- F-ACC-01 获取邮箱验证码（10 分钟有效 / 60 秒频控 / 单日上限） ---------------- */
  sendCode() {
    if (this.data.counting > 0 || this.data.sending) return
    if (!EMAIL_RE.test(this.data.email)) {
      wx.showToast({ title: '请输入正确的邮箱地址', icon: 'none' })
      return
    }
    this.setData({ sending: true })
    api
      .sendEmailLoginCode(this.data.email)
      .then((data) => {
        this.setData({ sending: false })
        this.startCountdown((data && data.resendAfterSeconds) || 60)
        if (data && data.devCode) {
          // 开发模式：后端把验证码回传，自动填入便于联调；正式环境 devCode 为空
          this.setData({ code: data.devCode })
          wx.showToast({ title: '开发模式验证码 ' + data.devCode, icon: 'none' })
        } else {
          wx.showToast({ title: '验证码已发送，请查收邮箱', icon: 'success' })
        }
      })
      .catch((err) => {
        this.setData({ sending: false })
        const message = (err && err.message) || '验证码发送失败'
        if (err && err.code === -1 && /timeout|超时/i.test(message)) {
          wx.showModal({
            title: '无法连接后端',
            content: '当前地址：' + api.getApiBase() + '\n请确认手机和电脑在同一局域网，且手机浏览器能打开该地址的 /api/health；校园网若隔离设备，请改用手机热点。',
            showCancel: false
          })
          return
        }
        wx.showToast({ title: message, icon: 'none' })
      })
  },

  /* ---------------- F-ACC-01 / F-ACC-02 邮箱登录（未注册自动注册）+ 协议存证 ---------------- */
  login() {
    const email = this.data.email
    if (!EMAIL_RE.test(email)) {
      wx.showToast({ title: '请输入正确的邮箱地址', icon: 'none' })
      return
    }
    if (!/^\d{6}$/.test(this.data.code)) {
      wx.showToast({ title: '请输入 6 位验证码', icon: 'none' })
      return
    }
    if (!this.data.agreed) {
      wx.showToast({ title: '请先勾选并同意协议', icon: 'none' })
      return
    }
    if (this.data.logging) return

    this.setData({ logging: true })
    api
      .loginByEmail({
        email: email,
        code: this.data.code,
        deviceId: deviceId(),
        registerSource: 'MINIPROGRAM',
        // 三类协议一并落签，服务端只存编号、版本与签署指纹
        agreements: [
          { code: 'PORTRAIT', version: AGREEMENT_VERSION },
          { code: 'PRIVACY', version: AGREEMENT_VERSION },
          { code: 'SERVICE', version: AGREEMENT_VERSION }
        ]
      })
      .then((data) => {
        store.applyLogin(data)
        app.refreshGlobal()
        this.setData({ logging: false })
        const isNew = !!(data && data.newUser)
        wx.showToast({ title: isNew ? '注册并登录成功' : '登录成功', icon: 'success' })
        setTimeout(() => {
          const pages = getCurrentPages()
          if (pages.length > 1) wx.navigateBack()
          else wx.switchTab({ url: '/pages/index/index' })
        }, 700)
      })
      .catch((err) => {
        this.setData({ logging: false })
        wx.showToast({ title: (err && err.message) || '登录失败，请稍后重试', icon: 'none' })
      })
  }
})
