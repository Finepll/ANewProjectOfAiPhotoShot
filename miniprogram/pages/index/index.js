const app = getApp()
const mock = require('../../utils/mock')
const materials = require('../../utils/materials')
const store = require('../../utils/store')

Page({
  data: {
    user: null,
    quota: 5,
    member: null,
    privacy: null,
    templates: mock.STUDIO_TEMPLATES,
    hotTemplates: mock.STUDIO_TEMPLATES.filter((item) => item.hot),
    works: [],
    guides: mock.CAPTURE_GUIDES,
    materialsOffline: false,
    guideIndex: 0,
    photoPrompt: { show: false, target: '', templateId: '', specId: '', title: '', content: '' }
  },

  onShow() {
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setSelected(0)
    }
    app.refreshGlobal()
    this.setData({
      user: app.globalData.user,
      quota: app.globalData.quota,
      member: app.globalData.member,
      privacy: app.globalData.privacy,
      works: store.getWorks().slice(0, 3)
    })
    this.rotateGuide()
    this.loadMaterials()
  },

  /** F-SRV-02：从后端公开 manifest 拉取已上架模板，失败时自动回退本地素材 */
  loadMaterials() {
    return materials
      .loadMaterials(true)
      .then((data) => {
        const templates = data.templates || []
        this.setData({
          templates: templates,
          hotTemplates: templates.filter((item) => item.hot),
          materialsOffline: data.source !== 'remote'
        })
      })
      .catch(() => {})
  },

  onPullDownRefresh() {
    this.loadMaterials().then(() => wx.stopPullDownRefresh())
  },

  /** OSS 图片加载失败时先回退本地同名占位图，再失败则退化为渐变封面 */
  onTemplateImageError(e) {
    const index = Number(e.currentTarget.dataset.index)
    const item = this.data.hotTemplates[index]
    if (!item || !item.bg) return
    if (item.bg.fallbackSrc && item.bg.src !== item.bg.fallbackSrc) {
      this.setData({
        ['hotTemplates[' + index + '].bg.src']: item.bg.fallbackSrc,
        ['hotTemplates[' + index + '].bg.fallbackSrc']: ''
      })
    } else {
      this.setData({ ['hotTemplates[' + index + '].bg.type']: 'linear' })
    }
  },

  onHide() {
    if (this.guideTimer) clearInterval(this.guideTimer)
  },

  onUnload() {
    if (this.guideTimer) clearInterval(this.guideTimer)
  },

  rotateGuide() {
    if (this.guideTimer) clearInterval(this.guideTimer)
    this.guideTimer = setInterval(() => {
      this.setData({ guideIndex: (this.data.guideIndex + 1) % this.data.guides.length })
    }, 2600)
  },

  /** F-ACC-02：进入拍摄前校验协议 */
  goCamera() {
    if (!app.ensureAgreement()) return
    if (!app.ensureLogin()) return
    wx.switchTab({ url: '/pages/camera/index' })
  },

  goIdPhoto() {
    if (!app.ensureAgreement()) return
    const spec = mock.ID_SPECS.find((item) => item.id === mock.SPEC_RECOMMEND['简历']) || mock.ID_SPECS[0]
    app.globalData.activeSpec = spec
    app.globalData.activeTemplate = null
    if (!app.globalData.sourcePhoto) {
      this.setData({
        photoPrompt: {
          show: true,
          target: 'spec',
          templateId: '',
          specId: spec.id,
          title: `已选择「${spec.name}」`,
          content: '证件照需要一张正面人像：可以直接拍摄，也可以从相册导入。'
        }
      })
      return
    }
    wx.navigateTo({ url: '/pages/idphoto/index' })
  },

  goTemplates() {
    wx.switchTab({ url: '/pages/templates/index' })
  },

  goWorks() {
    wx.switchTab({ url: '/pages/works/index' })
  },

  goMember() {
    wx.navigateTo({ url: '/pages/member/index' })
  },

  goPrivacy() {
    wx.switchTab({ url: '/pages/profile/index' })
  },

  /** F-STU-01 影棚模板浏览与一键套用 */
  useTemplate(e) {
    if (!app.ensureAgreement()) return
    const id = e.currentTarget.dataset.id
    const template = this.data.templates.find((item) => item.id === id)
    app.globalData.activeTemplate = template
    app.globalData.activeSpec = null
    if (!app.globalData.sourcePhoto) {
      this.setData({
        photoPrompt: {
          show: true,
          target: 'studio',
          templateId: template.id,
          specId: '',
          title: `已选择「${template.name}」`,
          content: '还需要一张人像照：可以直接拍摄，也可以从相册导入。'
        }
      })
      return
    }
    wx.navigateTo({ url: `/pages/editor/index?templateId=${template.id}` })
  },

  noop() {},

  /** 点击提示框外的空白区域：退回上一步，取消本次模板选择 */
  closePhotoPrompt() {
    const target = this.data.photoPrompt.target
    if (target === 'spec') app.globalData.activeSpec = null
    else app.globalData.activeTemplate = null
    this.setData({ photoPrompt: { show: false, target: '', templateId: '', specId: '', title: '', content: '' } })
  },

  promptCamera() {
    this.setData({ 'photoPrompt.show': false })
    wx.switchTab({ url: '/pages/camera/index' })
  },

  promptAlbum() {
    const prompt = this.data.photoPrompt
    this.setData({ 'photoPrompt.show': false })
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['album'],
      success: (res) => {
        const file = res.tempFiles[0]
        app.globalData.sourcePhoto = file.tempFilePath
        app.globalData.sourceFrom = 'album'
        app.globalData.sourceMeta = { width: file.width, height: file.height, size: file.size }
        if (prompt.target === 'spec') {
          wx.navigateTo({ url: '/pages/idphoto/index' })
        } else {
          wx.navigateTo({ url: `/pages/editor/index?templateId=${prompt.templateId}` })
        }
      },
      fail: () => {
        if (prompt.target === 'spec') app.globalData.activeSpec = null
        else app.globalData.activeTemplate = null
      }
    })
  },

  /** F-CAP-02 相册导入 */
  importFromAlbum() {
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['album'],
      sizeType: ['compressed'],
      success: (res) => {
        const file = res.tempFiles[0]
        app.globalData.sourcePhoto = file.tempFilePath
        app.globalData.sourceFrom = 'album'
        app.globalData.sourceMeta = { width: file.width, height: file.height, size: file.size }
        wx.navigateTo({ url: '/pages/editor/index' })
      },
      fail: () => {}
    })
  },

  openWork(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: `/pages/result/index?workId=${id}` })
  }
})
