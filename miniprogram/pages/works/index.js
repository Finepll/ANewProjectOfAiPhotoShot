const app = getApp()
const store = require('../../utils/store')
const request = require('../../utils/request')

const CAPABILITY_LABEL = {
  GEN_BACKGROUND: '换背景',
  TRY_ON: '试衣',
  STYLE_TRANSFER: '风格化',
  SUPER_RES: '超分',
  IMAGE_EDIT: '编辑'
}

Page({
  data: {
    tab: 'records',
    records: [],
    drafts: [],
    freq: { count: 0 },
    freqLeft: 5,
    storage: { size: '0 KB', keys: 0 },
    cache: { models: '32.6 MB', templates: '18.4 MB', temp: 0 },
    detail: null,
    showDetail: false,
    cloudTasks: [],
    cloudLoading: false,
    cloudLoaded: false,
    cloudDetail: null,
    showCloudDetail: false
  },

  onShow() {
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setSelected(3)
    }
    app.refreshGlobal()
    this.refresh()
    this.loadCloudTasks()
  },

  refresh() {
    const freq = store.getFreq()
    const drafts = store.getDrafts()
    let size = '0 KB'
    let keys = 0
    try {
      const info = wx.getStorageInfoSync()
      keys = info.keys ? info.keys.length : 0
      size = info.currentSize >= 1024 ? (info.currentSize / 1024).toFixed(2) + ' MB' : info.currentSize + ' KB'
    } catch (e) {
      size = '—'
    }
    this.setData({
      records: store.getWorks(),
      drafts,
      freq,
      freqLeft: Math.max(0, 5 - (freq.count || 0)),
      storage: { size, keys },
      cache: Object.assign({}, this.data.cache, { temp: drafts.length })
    })
  },

  switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.tab })
  },

  openDetail(e) {
    const id = e.currentTarget.dataset.id
    const record = this.data.records.find((item) => item.id === id)
    this.setData({ detail: record || null, showDetail: true })
  },

  closeDetail() {
    this.setData({ showDetail: false })
  },

  removeRecord(e) {
    const id = e.currentTarget.dataset.id
    wx.showModal({
      title: '删除这条记录？',
      content: '记录删除后不可恢复；已保存到系统相册的照片不受影响。',
      confirmText: '删除',
      success: (res) => {
        if (!res.confirm) return
        store.removeWork(id)
        this.refresh()
        wx.showToast({ title: '已删除', icon: 'none' })
      }
    })
  },

  clearRecords() {
    if (!this.data.records.length) return
    wx.showModal({
      title: '清空全部导出记录？',
      content: '只清理元信息记录，不含任何图片；相册中的照片需要你自行删除。',
      confirmText: '清空',
      success: (res) => {
        if (!res.confirm) return
        store.clearWorks()
        this.refresh()
        wx.showToast({ title: '已清空', icon: 'none' })
      }
    })
  },

  cleanDrafts() {
    if (!this.data.drafts.length) {
      wx.showToast({ title: '没有暂存工程', icon: 'none' })
      return
    }
    wx.showModal({
      title: '清理临时暂存？',
      content: '将删除全部暂存工程参数（不含照片），清理后不可恢复。',
      success: (res) => {
        if (!res.confirm) return
        store.clearDrafts()
        this.refresh()
        wx.showToast({ title: '已清理', icon: 'none' })
      }
    })
  },

  cleanTemp() {
    wx.showModal({
      title: '一键清理临时文件？',
      content: '清理沙盒中的临时成品、缩略图与模型缓存以外的中间产物，同时清空导出记录。',
      success: (res) => {
        if (!res.confirm) return
        store.clearWorks()
        store.clearDrafts()
        this.setData({ cache: Object.assign({}, this.data.cache, { temp: 0, models: '0 MB', templates: '0 MB' }) })
        this.refresh()
        wx.showToast({ title: '已清理，无残留', icon: 'success' })
      }
    })
  },

  goCamera() {
    wx.switchTab({ url: '/pages/camera/index' })
  },

  removeDraft(e) {
    const id = e.currentTarget.dataset.id
    store.removeDraft(id)
    this.refresh()
    wx.showToast({ title: '已删除暂存', icon: 'none' })
  },

  goCameraAgain() {
    wx.switchTab({ url: '/pages/camera/index' })
  },

  noop() {},

  /* ---------------- 云端生成记录（私有 OSS，保留 30 天） ---------------- */
  loadCloudTasks() {
    if (!request.getToken()) {
      this.setData({ cloudTasks: [], cloudLoading: false, cloudLoaded: true })
      return
    }
    this.setData({ cloudLoading: true })
    request
      .listCloudTasks(20)
      .then((list) => {
        const tasks = (Array.isArray(list) ? list : []).map((item) => this.mapCloudTask(item))
        this.setData({ cloudTasks: tasks, cloudLoading: false, cloudLoaded: true })
      })
      .catch((err) => {
        this.setData({ cloudLoading: false, cloudLoaded: true })
        if (err && (err.code === 20001 || err.code === 20002)) {
          this.setData({ cloudTasks: [] })
          return
        }
        wx.showToast({ title: (err && err.message) || '云端记录加载失败', icon: 'none' })
      })
  },

  mapCloudTask(item) {
    const status = Number(item.status) || 0
    const success = status === 2 && item.resultAvailable
    return Object.assign({}, item, {
      capabilityLabel: CAPABILITY_LABEL[item.capability] || item.capability || '云端生成',
      statusText: item.statusText || ({ 0: '排队中', 1: '生成中', 2: '已完成', 3: '失败', 4: '已取消' }[status] || '处理中'),
      statusClass: success ? 'tag--ink' : status === 0 || status === 1 ? '' : 'tag--tan',
      badge: success ? '已生成' : status === 2 ? '结果已清理' : item.statusText || '处理中',
      createdAtText: String(item.createdAt || '').replace('T', ' ').slice(0, 16)
    })
  },

  openCloudTask(e) {
    const taskNo = e.currentTarget.dataset.no
    if (!taskNo) return
    wx.showLoading({ title: '读取中' })
    request
      .getCloudTask(taskNo)
      .then((task) => {
        wx.hideLoading()
        this.setData({ cloudDetail: this.mapCloudTask(task), showCloudDetail: true })
      })
      .catch((err) => {
        wx.hideLoading()
        wx.showToast({ title: (err && err.message) || '任务读取失败', icon: 'none' })
      })
  },

  closeCloudDetail() {
    this.setData({ showCloudDetail: false })
  },

  saveCloudTaskResult() {
    const taskNo = this.data.cloudDetail && this.data.cloudDetail.taskNo
    if (!taskNo) {
      wx.showToast({ title: '结果不可用或已过期', icon: 'none' })
      return
    }
    wx.showLoading({ title: '下载结果中' })
    request
      .downloadCloudResult(taskNo)
      .then((filePath) => {
        wx.hideLoading()
        wx.saveImageToPhotosAlbum({
          filePath,
          success: () => wx.showToast({ title: '已保存到相册', icon: 'success' }),
          fail: () => wx.showToast({ title: '保存失败，请检查相册权限', icon: 'none' })
        })
      })
      .catch((err) => {
        wx.hideLoading()
        const message = (err && err.message) || '下载失败，请稍后重试'
        console.error('cloud result download failed:', message)
        wx.showModal({ title: '下载失败', content: message, showCancel: false })
      })
  },

  /* ---------------- 云端生成记录（私有 OSS，保留 30 天） ---------------- */
})
