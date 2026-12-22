const app = getApp()
const mock = require('../../utils/mock')
const materials = require('../../utils/materials')

const CATEGORIES = [
  { key: 'studio', name: '影棚背景', count: mock.STUDIO_TEMPLATES.length },
  { key: 'spec', name: '证件照规格', count: mock.ID_SPECS.length },
  { key: 'theme', name: '主题风格包', count: mock.THEME_PACKS.length },
  { key: 'sticker', name: '图像贴纸', count: mock.STICKERS.length }
]

Page({
  data: {
    categories: CATEGORIES,
    active: 'studio',
    studios: mock.STUDIO_TEMPLATES,
    specs: mock.ID_SPECS,
    themes: mock.THEME_PACKS,
    stickers: mock.STICKERS,
    materialsOffline: false,
    stickerPacks: ['图像贴纸'],
    activePack: '图像贴纸',
    visibleStickers: mock.STICKERS,
    photoPrompt: { show: false, target: '', id: '', title: '', content: '' }
  },

  onShow() {
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setSelected(1)
    }
    this.loadMaterials()
  },

  switchCategory(e) {
    this.setData({ active: e.currentTarget.dataset.key })
  },

  /** F-SRV-02：后端 manifest 为线上素材源；失败时 materials.js 自动回退本地 */
  loadMaterials() {
    return materials
      .loadMaterials(true)
      .then((data) => {
        const studios = data.templates || []
        const stickers = data.stickers || []
        const packs = ['图像贴纸']
        this.setData({
          studios: studios,
          stickers: stickers,
          stickerPacks: packs,
          activePack: packs[0],
          materialsOffline: data.source !== 'remote',
          visibleStickers: stickers,
          categories: [
            { key: 'studio', name: '影棚背景', count: studios.length },
            { key: 'spec', name: '证件照规格', count: this.data.specs.length },
            { key: 'theme', name: '主题风格包', count: this.data.themes.length },
            { key: 'sticker', name: '图像贴纸', count: stickers.length }
          ]
        })
      })
      .catch(() => {})
  },

  onPullDownRefresh() {
    this.loadMaterials().then(() => wx.stopPullDownRefresh())
  },

  onStudioImageError(e) {
    const index = Number(e.currentTarget.dataset.index)
    const item = this.data.studios[index]
    if (!item || !item.bg) return
    if (item.bg.fallbackSrc && item.bg.src !== item.bg.fallbackSrc) {
      this.setData({
        ['studios[' + index + '].bg.src']: item.bg.fallbackSrc,
        ['studios[' + index + '].bg.fallbackSrc']: ''
      })
    } else {
      this.setData({ ['studios[' + index + '].bg.type']: 'linear' })
    }
  },

  onStickerImageError(e) {
    const index = Number(e.currentTarget.dataset.index)
    const item = this.data.visibleStickers[index]
    if (!item) return
    if (item.fallbackImage && item.image !== item.fallbackImage) {
      this.setData({ ['visibleStickers[' + index + '].image']: item.fallbackImage })
    } else {
      this.setData({ ['visibleStickers[' + index + '].image']: '' })
    }
  },

  switchPack(e) {
    const pack = e.currentTarget.dataset.pack
    this.setData({
      activePack: pack,
      visibleStickers: pack === '全部' ? this.data.stickers : this.data.stickers.filter((item) => item.pack === pack)
    })
  },

  noop() {},

  /** 需要人像照时用自定义提示层，支持点空白处关闭 */
  openPhotoPrompt(target, item) {
    const isStudio = target === 'studio'
    this.setData({
      photoPrompt: {
        show: true,
        target,
        id: item.id,
        title: isStudio ? '还差一张人像照' : `已选择「${item.name}」`,
        content: isStudio
          ? '影棚模板需要先有你的照片：可以直接拍摄，也可以从相册导入。'
          : '证件照需要一张正面人像：建议现场拍摄，光线更均匀。'
      }
    })
  },

  closePhotoPrompt() {
    const target = this.data.photoPrompt.target
    if (target === 'studio') app.globalData.activeTemplate = null
    if (target === 'spec') app.globalData.activeSpec = null
    this.setData({ photoPrompt: { show: false, target: '', id: '', title: '', content: '' } })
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
      success: (choose) => {
        app.globalData.sourcePhoto = choose.tempFiles[0].tempFilePath
        app.globalData.sourceFrom = 'album'
        if (prompt.target === 'studio') {
          wx.navigateTo({ url: `/pages/editor/index?templateId=${prompt.id}` })
        } else {
          wx.navigateTo({ url: '/pages/idphoto/index' })
        }
      },
      fail: () => {
        if (prompt.target === 'studio') app.globalData.activeTemplate = null
        else app.globalData.activeSpec = null
      }
    })
  },

  /** F-STU-01 一键套用 */
  useStudio(e) {
    if (!app.ensureAgreement()) return
    const template = this.data.studios.find((item) => item.id === e.currentTarget.dataset.id)
    app.globalData.activeTemplate = template
    app.globalData.activeSpec = null
    if (!app.globalData.sourcePhoto) {
      this.openPhotoPrompt('studio', template)
      return
    }
    wx.navigateTo({ url: `/pages/editor/index?templateId=${template.id}` })
  },

  /** F-ID-01 规格库：选中后进入证件照工作台 */
  useSpec(e) {
    if (!app.ensureAgreement()) return
    const spec = this.data.specs.find((item) => item.id === e.currentTarget.dataset.id)
    app.globalData.activeSpec = spec
    app.globalData.activeTemplate = null
    if (!app.globalData.sourcePhoto) {
      this.openPhotoPrompt('spec', spec)
      return
    }
    wx.navigateTo({ url: '/pages/idphoto/index' })
  },

  /** F-EDT-02 主题风格包：需要已有照片再套用 */
  useTheme(e) {
    const theme = this.data.themes.find((item) => item.id === e.currentTarget.dataset.id)
    app.globalData.activeTheme = theme
    if (!app.globalData.sourcePhoto) {
      wx.showToast({ title: '先拍一张或导入照片', icon: 'none' })
      return
    }
    wx.navigateTo({ url: '/pages/editor/index?themeId=' + theme.id })
  },

  /** F-EDT-01 贴纸：提示可在编辑器中添加 */
  tapSticker(e) {
    const sticker = this.data.visibleStickers.find((item) => item.id === e.currentTarget.dataset.id)
    wx.showModal({
      title: `图像贴纸「${sticker.name}」`,
      content: '图像贴纸可在编辑器里添加、拖动和删除。是否立刻进入编辑器？',
      confirmText: '进入编辑器',
      success: (res) => {
        if (res.confirm) {
          if (!app.globalData.sourcePhoto) {
            wx.showToast({ title: '请先拍摄或导入照片', icon: 'none' })
            return
          }
          app.globalData.pendingSticker = sticker
          wx.navigateTo({ url: '/pages/editor/index?stickerId=' + sticker.id })
        }
      }
    })
  }
})
