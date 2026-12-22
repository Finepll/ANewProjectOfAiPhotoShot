const app = getApp()
const mock = require('../../utils/mock')
const materials = require('../../utils/materials')
const store = require('../../utils/store')
const render = require('../../utils/render')
const matte = require('../../utils/matte')
const request = require('../../utils/request')
const planModel = require('../../utils/plan')

const EMPTY_TEMPLATE = {
  id: 'DEFAULT',
  name: '默认影棚',
  scene: '暂无上架背景',
  tags: [],
  size: '',
  light: '柔光',
  bg: { type: 'linear', src: '', fallbackSrc: '', from: '#C7D3DB', to: '#A79A8A' }
}

Page({
  data: {
    ready: false,
    template: null,
    themePacks: mock.THEME_PACKS,
    activeTheme: mock.THEME_PACKS[0],
    stickers: [],
    stickerLib: mock.STICKERS,
    stickerPacks: ['图像贴纸'],
    activePack: '图像贴纸',
    visibleStickers: mock.STICKERS,
    selectedSticker: '',
    dragTarget: 'person',
    dragging: false,
    // 人像层参数（F-STU-03）
    zoom: 1,
    offsetX: 0,
    offsetY: 0,
    feather: 0.22,
    matteState: 'loading',
    matteLabel: '抠图中…',
    matteHint: '正在请求本机抠图服务；当前先显示原图近似结果。',
    // 背景虚化（F-STU-04）
    blur: 0,
    // 图层（F-EDT-03）
    layers: [
      { key: 'bg', name: '影棚背景层', visible: true },
      { key: 'person', name: '人像层（抠图羽化）', visible: true },
      { key: 'sticker', name: '图像贴纸层', visible: true },
      { key: 'theme', name: '风格包调整层', visible: true }
    ],
    showStickerSheet: false,
    showLayerSheet: false,
    showPlanSheet: false,
    planText: '',
    planning: false,
    planExamples: [
      '背景虚化，暖色调，加一个贴纸',
      '冷色调，再加一个贴纸',
      '做一张蓝底一寸证件照',
      '动漫风，户外背景'
    ],
    planSource: '',
    planSourceLabel: '',
    planNo: '',
    planExplain: '',
    planSteps: [],
    planNeedsClarification: false,
    planClarify: '',
    planHasCloud: false,
    planCloudNotice: '',
    planCanApply: false,
    planActionLabel: '',
    planError: '',
    exporting: false
  },

  onLoad(query) {
    const safeQuery = query || {}
    const packs = ['图像贴纸']
    this.stickerImages = {}
    this.stickerLoading = {}
    this.bgImage = null
    this.bgLoadToken = 0
    this.materialsLoadSeq = 0
    this.matteSeq = 0
    this.planSeq = 0
    this.planView = null
    this.cutoutPath = ''
    this.cutoutImage = null
    this.templateQuery = safeQuery
    const activeTemplate = app.globalData.activeTemplate
    const template =
      (safeQuery.templateId && mock.STUDIO_TEMPLATES.find((item) => item.id === safeQuery.templateId)) ||
      (activeTemplate && (!safeQuery.templateId || activeTemplate.id === safeQuery.templateId)
        ? activeTemplate
        : null) ||
      mock.STUDIO_TEMPLATES[0]
    const theme =
      (safeQuery.themeId && mock.THEME_PACKS.find((item) => item.id === safeQuery.themeId)) ||
      app.globalData.activeTheme ||
      mock.THEME_PACKS[0]
    const pendingSticker = app.globalData.pendingSticker
    const stickerQueryId = safeQuery.stickerId || (pendingSticker && pendingSticker.id) || ''
    const stickers = []
    if (stickerQueryId) {
      const sticker =
        (pendingSticker && pendingSticker.id === stickerQueryId ? pendingSticker : null) ||
        mock.STICKERS.find((item) => item.id === stickerQueryId)
      if (sticker) stickers.push(Object.assign({}, sticker))
    }
    app.globalData.activeTemplate = template
    app.globalData.activeTheme = theme
    this.setData({
      template,
      activeTheme: theme,
      stickers,
      stickerPacks: packs,
      activePack: packs[0],
      selectedSticker: stickers.length ? stickers[0].id : ''
    })
    this.refreshMaterials(safeQuery)
  },

  onReady() {
    this.initCanvas()
  },

  onHide() {
    if (this.data.dragging) this.setData({ dragging: false })
  },

  onUnload() {
    this.materialsLoadSeq = (this.materialsLoadSeq || 0) + 1
    this.bgLoadToken = (this.bgLoadToken || 0) + 1
    this.matteSeq = (this.matteSeq || 0) + 1
    if (this.cutoutPath) matte.release(this.cutoutPath)
    this.cutoutPath = ''
    this.cutoutImage = null
    this.canvas = null
    this.ctx = null
    this.image = null
    this.stickerImages = {}
    this.stickerLoading = {}
    this.bgImage = null
  },

  /* ---------------- 素材目录（F-SRV-02） ---------------- */

  /** 后端 manifest 为已上架素材源；接口失败时 materials.js 自动回退本地占位素材 */
  refreshMaterials(query) {
    const safeQuery = query || {}
    const seq = (this.materialsLoadSeq || 0) + 1
    this.materialsLoadSeq = seq
    materials
      .loadMaterials(false)
      .then((data) => {
        if (seq !== this.materialsLoadSeq) return
        const templates = data.templates || []
        const stickers = data.stickers || []
        const currentTemplate = this.data.template
        const activeTemplate = app.globalData.activeTemplate
        let template = null
        if (safeQuery.templateId) {
          template = templates.find((item) => item.id === safeQuery.templateId) || null
        }
        if (!template && activeTemplate) {
          template = templates.find((item) => item.id === activeTemplate.id) || null
        }
        if (!template && currentTemplate) {
          template = templates.find((item) => item.id === currentTemplate.id) || null
        }
        if (!template && templates.length) {
          template = templates[0]
        }
        if (!template) {
          template = Object.assign({}, EMPTY_TEMPLATE, { bg: Object.assign({}, EMPTY_TEMPLATE.bg) })
        }

        const themePacks =
          this.data.themePacks && this.data.themePacks.length ? this.data.themePacks : mock.THEME_PACKS
        const theme =
          (safeQuery.themeId && themePacks.find((item) => item.id === safeQuery.themeId)) ||
          this.data.activeTheme ||
          themePacks[0]

        const pending = app.globalData.pendingSticker
        const stickerQueryId = safeQuery.stickerId || (pending && pending.id) || ''
        let canvasStickers = (this.data.stickers || []).slice()
        let requestedStickerId = ''
        if (stickerQueryId) {
          const picked =
            stickers.find((item) => item.id === stickerQueryId) ||
            (pending && pending.id === stickerQueryId ? Object.assign({}, pending) : null) ||
            mock.STICKERS.find((item) => item.id === stickerQueryId) ||
            null
          if (picked) {
            const existingIndex = canvasStickers.findIndex((item) => item.id === picked.id)
            if (existingIndex >= 0) {
              canvasStickers[existingIndex] = Object.assign({}, canvasStickers[existingIndex], {
                name: picked.name,
                image: picked.image,
                fallbackImage: picked.fallbackImage || '',
                pack: picked.pack || '图像贴纸',
                text: picked.text || ''
              })
            } else {
              canvasStickers.push(Object.assign({}, picked))
            }
            requestedStickerId = picked.id
          }
        }
        canvasStickers = canvasStickers.map((item) => {
          const latest = stickers.find((sticker) => sticker.id === item.id)
          if (!latest) return item
          return Object.assign({}, item, {
            name: latest.name,
            image: latest.image,
            fallbackImage: latest.fallbackImage || '',
            pack: latest.pack || item.pack || '图像贴纸',
            text: latest.text || item.text || ''
          })
        })

        if (app.globalData.pendingSticker) app.globalData.pendingSticker = null
        app.globalData.activeTemplate = template
        app.globalData.activeTheme = theme

        const selectedStillExists = canvasStickers.some((item) => item.id === this.data.selectedSticker)
        const selectedSticker =
          requestedStickerId ||
          (selectedStillExists
            ? this.data.selectedSticker
            : canvasStickers.length
              ? canvasStickers[canvasStickers.length - 1].id
              : '')
        const packs = ['图像贴纸']
        this.setData(
          {
            template,
            activeTheme: theme,
            stickers: canvasStickers,
            selectedSticker,
            dragTarget: requestedStickerId ? 'sticker' : this.data.dragTarget,
            stickerLib: stickers,
            visibleStickers: stickers,
            stickerPacks: packs,
            activePack: packs[0]
          },
          () => {
            this.preloadBackground()
            this.preloadStickerImages()
          }
        )
      })
      .catch(() => {})
  },

  /* ---------------- 画布初始化 ---------------- */
  initCanvas() {
    wx.createSelectorQuery()
      .select('#stage')
      .fields({ node: true, size: true })
      .exec((res) => {
        if (!res || !res[0] || !res[0].node) {
          wx.showToast({ title: '画布初始化失败', icon: 'none' })
          return
        }
        const canvas = res[0].node
        let winInfo = null
        try {
          winInfo = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync()
        } catch (e) {
          winInfo = null
        }
        const dpr = (winInfo && winInfo.pixelRatio) || 2
        canvas.width = res[0].width * dpr
        canvas.height = res[0].height * dpr
        const ctx = canvas.getContext('2d')
        ctx.scale(dpr, dpr)
        this.canvas = canvas
        this.ctx = ctx
        this.cw = res[0].width
        this.ch = res[0].height
        this.dpr = dpr
        this.preloadBackground()
        this.preloadStickerImages()

        const src = app.globalData.sourcePhoto
        if (!src) {
          wx.showModal({
            title: '还没有照片',
            content: '请先拍摄或从相册导入一张人像照。',
            showCancel: false,
            success: () => wx.switchTab({ url: '/pages/camera/index' })
          })
          return
        }
        render
          .loadImage(canvas, src)
          .then((image) => {
            this.image = image
            this.setData({ ready: true })
            this.canvas.width = this.cw * this.dpr
            this.canvas.height = this.ch * this.dpr
            this.ctx.scale(this.dpr, this.dpr)
            this.paint()
            this.loadMatte(src)
          })
          .catch(() => {
            wx.showToast({ title: '照片加载失败', icon: 'none' })
          })
      })
  },

  /* ---------------- 绘制 ---------------- */
  /* ---------------- 本机真实抠图（失败时保留椭圆羽化降级） ---------------- */
  loadMatte(src) {
    if (!src) return
    const seq = (this.matteSeq || 0) + 1
    this.matteSeq = seq
    if (this.cutoutPath) matte.release(this.cutoutPath)
    this.cutoutPath = ''
    this.cutoutImage = null
    this.setData(
      {
        matteState: 'loading',
        matteLabel: '抠图中…',
        matteHint: '正在请求本机抠图服务；当前先显示原图近似结果。'
      },
      () => this.paint()
    )
    matte
      .requestMatte(src)
      .then((result) => {
        if (seq !== this.matteSeq || !this.canvas) {
          matte.release(result.cutoutPath)
          return null
        }
        return render
          .loadImage(this.canvas, result.cutoutPath)
          .then((cutoutImage) => {
            if (seq !== this.matteSeq || !this.canvas) {
              matte.release(result.cutoutPath)
              return
            }
            this.cutoutPath = result.cutoutPath
            this.cutoutImage = cutoutImage
            this.setData(
              {
                matteState: 'service',
                matteLabel: '真实抠图',
                matteHint: '已由本机抠图服务生成透明 PNG，照片不上云、不落库。'
              },
              () => this.paint()
            )
          })
          .catch(() => {
            matte.release(result.cutoutPath)
            throw new Error('cutout load failed')
          })
      })
      .catch((err) => {
        if (seq !== this.matteSeq) return
        this.cutoutImage = null
        this.setData(
          {
            matteState: 'fallback',
            matteLabel: '近似抠图',
            matteHint: matte.describeError(err)
          },
          () => this.paint()
        )
      })
  },

  retryMatte() {
    if (this.data.matteState === 'loading') return
    const src = app.globalData.sourcePhoto
    if (src) this.loadMatte(src)
  },

  /** 背景图先缓存到 Canvas 图片对象；OSS 主图失败时回退本地占位图，再失败退化为渐变 */
  preloadBackground() {
    const bg = this.data.template && this.data.template.bg
    if (!this.canvas || !bg) return
    this.bgLoadToken = (this.bgLoadToken || 0) + 1
    const token = this.bgLoadToken
    this.bgImage = null
    if (bg.type !== 'image' || !bg.src) {
      this.paint()
      return
    }
    const canvas = this.canvas
    const attempted = {}
    const loadWithFallback = (src) => {
      attempted[src] = true
      return render.loadImage(canvas, src).catch((err) => {
        const fallbackSrc = bg.fallbackSrc
        if (fallbackSrc && !attempted[fallbackSrc]) return loadWithFallback(fallbackSrc)
        return Promise.reject(err)
      })
    }
    loadWithFallback(bg.src)
      .then((image) => {
        if (token !== this.bgLoadToken) return
        const currentBg = this.data.template && this.data.template.bg
        if (!currentBg || currentBg.src !== bg.src) return
        this.bgImage = image
        this.paint()
      })
      .catch(() => {
        if (token !== this.bgLoadToken) return
        this.bgImage = null
        this.paint()
      })
  },

  /** 贴纸是独立 PNG，先缓存到 Canvas 图片对象；OSS 图片失败时回退本地占位贴纸 */
  preloadStickerImages() {
    if (!this.canvas) return
    this.stickerImages = this.stickerImages || {}
    this.stickerLoading = this.stickerLoading || {}
    const canvas = this.canvas
    const items = (this.data.stickerLib || []).slice()
    ;(this.data.stickers || []).forEach((item) => {
      if (!items.some((lib) => lib.id === item.id)) items.push(item)
    })
    items.forEach((item) => {
      const key = item.image
      if (!key || this.stickerImages[key] || this.stickerLoading[key]) return
      this.stickerLoading[key] = true
      const loadWithFallback = (src) =>
        render.loadImage(canvas, src).catch((err) => {
          const fallbackImage = item.fallbackImage
          if (fallbackImage && fallbackImage !== src) {
            return render.loadImage(canvas, fallbackImage)
          }
          return Promise.reject(err)
        })
      loadWithFallback(key)
        .then((image) => {
          this.stickerImages[key] = image
          if (this.canvas === canvas) this.paint()
        })
        .catch(() => {})
        .then(() => {
          delete this.stickerLoading[key]
        })
    })
  },
  paint() {
    if (!this.ctx || !this.cw) return
    const ctx = this.ctx
    const cw = this.cw
    const ch = this.ch
    const visible = {}
    this.data.layers.forEach((item) => {
      visible[item.key] = item.visible
    })

    ctx.clearRect(0, 0, cw, ch)
    if (visible.bg) {
      render.drawBackground(ctx, cw, ch, this.data.template.bg, this.bgImage)
      if (this.data.blur > 0) render.drawBackgroundBlur(ctx, cw, ch, this.data.template.bg, this.data.blur)
    }
    if (visible.sticker) {
      render.drawStickers(ctx, cw, ch, this.data.stickers, this.stickerImages)
    }
    // 人像固定最后绘制：拖动时始终压在贴纸之上
    if (visible.person && this.image) {
      const realCutout = this.data.matteState === 'service' && this.cutoutImage
      render.drawPerson(ctx, this.canvas, realCutout ? this.cutoutImage : this.image, cw, ch, {
        zoom: this.data.zoom,
        offsetX: this.data.offsetX,
        offsetY: this.data.offsetY,
        feather: this.data.feather,
        filter: this.data.activeTheme.filter,
        cutout: !!realCutout
      })
    }
    if (visible.theme) {
      render.applyTheme(ctx, this.canvas, cw, ch, this.data.activeTheme)
    }
    // 选中贴纸提示
    if (this.data.selectedSticker && visible.sticker) {
      const target = this.data.stickers.find((item) => item.id === this.data.selectedSticker)
      if (target) {
        ctx.save()
        ctx.strokeStyle = 'rgba(252,247,223,0.95)'
        ctx.lineWidth = 2
        ctx.setLineDash([6, 6])
        const boxW = cw * (target.scale || 0.16)
        const stickerImage = target.image && this.stickerImages ? this.stickerImages[target.image] : null
        const boxH = stickerImage ? boxW * (stickerImage.height / stickerImage.width || 1) : boxW
        ctx.strokeRect(target.x * cw - boxW / 2, target.y * ch - boxH / 2, boxW, boxH)
        ctx.restore()
      }
    }
  },

  noop() {},

  /* ---------------- 拖动（人像层 / 贴纸） ---------------- */
  onTouchStart(e) {
    // 拖动期间锁住外层滚动，避免画面跟着上下移动
    this.setData({ dragging: true })
    const touch = e.touches[0]
    this.dragFrom = { x: touch.x, y: touch.y, offsetX: this.data.offsetX, offsetY: this.data.offsetY }
    if (this.data.dragTarget === 'sticker' && this.data.selectedSticker) {
      const target = this.data.stickers.find((item) => item.id === this.data.selectedSticker)
      if (target) this.dragFrom.sticker = { x: target.x, y: target.y }
    }
  },

  onTouchMove(e) {
    if (!this.cw) return
    const touch = e.touches[0]
    const dx = (touch.x - this.dragFrom.x) / this.cw
    const dy = (touch.y - this.dragFrom.y) / this.ch
    if (this.data.dragTarget === 'sticker' && this.dragFrom.sticker) {
      const stickers = this.data.stickers.map((item) =>
        item.id === this.data.selectedSticker
          ? Object.assign({}, item, {
              x: Math.min(0.94, Math.max(0.06, this.dragFrom.sticker.x + dx)),
              y: Math.min(0.94, Math.max(0.06, this.dragFrom.sticker.y + dy))
            })
          : item
      )
      this.setData({ stickers }, () => this.paint())
      return
    }
    this.setData(
      {
        offsetX: Math.min(0.6, Math.max(-0.6, this.dragFrom.offsetX + dx)),
        offsetY: Math.min(0.6, Math.max(-0.6, this.dragFrom.offsetY + dy))
      },
      () => this.paint()
    )
  },

  onTouchEnd() {
    this.setData({ dragging: false })
  },

  /* ---------------- 参数调节 ---------------- */
  onZoom(e) {
    this.setData({ zoom: e.detail.value / 100 }, () => this.paint())
  },
  onOffsetX(e) {
    this.setData({ offsetX: e.detail.value / 100 }, () => this.paint())
  },
  onOffsetY(e) {
    this.setData({ offsetY: e.detail.value / 100 }, () => this.paint())
  },
  onFeather(e) {
    this.setData({ feather: e.detail.value / 100 }, () => this.paint())
  },
  onBlur(e) {
    this.setData({ blur: e.detail.value / 10 }, () => this.paint())
  },
  resetPerson() {
    this.setData({ zoom: 1, offsetX: 0, offsetY: 0, feather: 0.22 }, () => this.paint())
  },

  pickTheme(e) {
    const theme = this.data.themePacks.find((item) => item.id === e.currentTarget.dataset.id)
    this.setData({ activeTheme: theme }, () => this.paint())
  },

  /* ---------------- 贴纸（F-EDT-01） ---------------- */
  openStickerSheet() {
    this.setData({ showStickerSheet: true })
  },
  closeStickerSheet() {
    this.setData({ showStickerSheet: false })
  },
  switchPack(e) {
    const pack = e.currentTarget.dataset.pack
    const lib = this.data.stickerLib || []
    this.setData({
      activePack: pack,
      visibleStickers: pack === '全部' ? lib : lib.filter((item) => item.pack === pack)
    })
  },
  addSticker(e) {
    const item = this.data.stickerLib.find((s) => s.id === e.currentTarget.dataset.id)
    if (!item) return
    const stickers = this.data.stickers.concat([Object.assign({}, item)])
    this.setData({ stickers, selectedSticker: item.id, dragTarget: 'sticker', showStickerSheet: false }, () => {
      this.preloadStickerImages()
      this.paint()
    })
  },
  selectSticker(e) {
    this.setData({ selectedSticker: e.currentTarget.dataset.id, dragTarget: 'sticker' }, () => this.paint())
  },
  removeSticker(e) {
    const id = e.currentTarget.dataset.id
    this.setData(
      {
        stickers: this.data.stickers.filter((item) => item.id !== id),
        selectedSticker: this.data.selectedSticker === id ? '' : this.data.selectedSticker
      },
      () => this.paint()
    )
  },
  usePersonDrag() {
    this.setData({ dragTarget: 'person' }, () => this.paint())
  },

  /** 已添加贴纸缩略图加载失败：优先换本地占位图，再失败显示名称 */
  onCanvasStickerImageError(e) {
    const index = Number(e.currentTarget.dataset.index)
    const item = this.data.stickers[index]
    if (!item) return
    const image = item.fallbackImage && item.image !== item.fallbackImage ? item.fallbackImage : ''
    this.setData({ [`stickers[${index}].image`]: image }, () => {
      this.preloadStickerImages()
      this.paint()
    })
  },

  /** 贴纸库图片加载失败：同步更新 visibleStickers、stickerLib 与已添加元素 */
  onLibImageError(e) {
    const index = Number(e.currentTarget.dataset.index)
    const item = this.data.visibleStickers[index]
    if (!item) return
    const image = item.fallbackImage && item.image !== item.fallbackImage ? item.fallbackImage : ''
    const patch = { [`visibleStickers[${index}].image`]: image }
    const libIndex = (this.data.stickerLib || []).findIndex((sticker) => sticker.id === item.id)
    if (libIndex >= 0) patch[`stickerLib[${libIndex}].image`] = image
    const stickers = (this.data.stickers || []).map((sticker) =>
      sticker.id === item.id ? Object.assign({}, sticker, { image }) : sticker
    )
    patch.stickers = stickers
    this.setData(patch, () => {
      this.preloadStickerImages()
      this.paint()
    })
  },

  /* ---------------- 图层（F-EDT-03） ---------------- */
  openLayerSheet() {
    this.setData({ showLayerSheet: true })
  },
  closeLayerSheet() {
    this.setData({ showLayerSheet: false })
  },
  toggleLayer(e) {
    const key = e.currentTarget.dataset.key
    const layers = this.data.layers.map((item) =>
      item.key === key ? Object.assign({}, item, { visible: !item.visible }) : item
    )
    this.setData({ layers }, () => this.paint())
  },
  moveLayer(e) {
    const { key, dir } = e.currentTarget.dataset
    const layers = this.data.layers.slice()
    const index = layers.findIndex((item) => item.key === key)
    const target = index + Number(dir)
    if (target < 0 || target >= layers.length) return
    const tmp = layers[index]
    layers[index] = layers[target]
    layers[target] = tmp
    this.setData({ layers }, () => {
      if (key === 'person') {
        this.setData({ dragTarget: dir > 0 ? 'person' : 'sticker' })
      }
      this.paint()
    })
  },

  /* ---------------- F-STU-02 大模型能力编排 ---------------- */
  openPlanSheet() {
    this.setData({ showPlanSheet: true, planError: '' })
  },

  closePlanSheet() {
    if (this.data.planning) {
      this.planSeq = (this.planSeq || 0) + 1
    }
    this.setData({ showPlanSheet: false, planning: false })
  },

  onPlanInput(e) {
    this.setData({ planText: (e.detail && e.detail.value) || '' })
  },

  usePlanExample(e) {
    this.setData({ planText: e.currentTarget.dataset.text || '' })
  },

  submitPlan() {
    if (this.data.planning) return
    const text = String(this.data.planText || '').trim()
    if (!text) {
      wx.showToast({ title: '先描述想要的效果', icon: 'none' })
      return
    }
    if (text.length > 200) {
      wx.showToast({ title: '描述控制在 200 字内', icon: 'none' })
      return
    }
    const seq = (this.planSeq || 0) + 1
    this.planSeq = seq
    this.planView = null
    this.setData({
      planning: true,
      planError: '',
      planSource: '',
      planSourceLabel: '',
      planNo: '',
      planExplain: '',
      planSteps: [],
      planNeedsClarification: false,
      planClarify: '',
      planHasCloud: false,
      planCloudNotice: '',
      planCanApply: false,
      planActionLabel: ''
    })
    const stickerLib =
      this.data.stickerLib && this.data.stickerLib.length ? this.data.stickerLib : mock.STICKERS
    request
      .createPlan(text)
      .then((raw) => {
        if (seq !== this.planSeq) return
        const view = planModel.mapPlan(raw, {
          matteState: this.data.matteState,
          stickerLib: stickerLib,
          fallbackStickers: mock.STICKERS
        })
        this.planView = view
        this.setData({
          planning: false,
          planSource: view.source,
          planSourceLabel: view.sourceLabel,
          planNo: view.planNo,
          planExplain: view.explain,
          planSteps: view.steps,
          planNeedsClarification: view.needsClarification,
          planClarify: view.clarifyQuestion,
          planHasCloud: view.hasCloud,
          planCloudNotice: view.cloudNotice,
          planCanApply: view.canApply,
          planActionLabel: view.actionLabel
        })
      })
      .catch((err) => {
        if (seq !== this.planSeq) return
        this.planView = null
        this.setData({
          planning: false,
          planError: this.describePlanError(err)
        })
      })
  },

  describePlanError(err) {
    const code = err && err.code
    const message = (err && err.message) || ''
    if (code === 20001 || code === 20002) return '登录态已失效，请返回“我的”重新登录。'
    if (code === 10010) return message || '描述过于频繁，请稍后再试。'
    if (message.indexOf('格式异常') > -1) return '后端接口尚未更新，请重启本地后端后再试。'
    if (!code || code === -1) {
      if (message.indexOf('url not in domain list') > -1) {
        return '后端域名未放行：开发者工具请勾选“不校验合法域名”，真机请配置局域网地址。'
      }
      return message || '无法连接后端，请确认本地服务已启动。'
    }
    return message || '规划失败，请稍后重试。'
  },

  applyPlan() {
    const view = this.planView
    if (!view || !view.canApply || !this.data.planCanApply) return

    if (view.actionKind === 'idphoto' && view.idPhoto) {
      const spec = mock.ID_SPECS.find((item) => item.id === view.idPhoto.specId)
      if (!spec) {
        wx.showToast({ title: '该证件照规格不可用', icon: 'none' })
        return
      }
      app.globalData.activeSpec = spec
      app.globalData.activeIdBackdropColor = view.idPhoto.bgColor || ''
      this.setData({ showPlanSheet: false, planning: false })
      wx.navigateTo({ url: '/pages/idphoto/index' })
      return
    }

    const patch = {}
    const stickers = (this.data.stickers || []).slice()
    const seenActions = {}
    let appliedCount = 0
    let alreadyPresent = false
    ;(view.visualSteps || []).forEach((step) => {
      if (!step.apply) return
      if (step.action === 'blur') {
        patch.blur = step.apply.blur
        if (!seenActions.blur) appliedCount += 1
        seenActions.blur = true
        return
      }
      if (step.action === 'theme') {
        const theme = (this.data.themePacks || []).find((item) => item.id === step.apply.themeId)
        if (theme) {
          patch.activeTheme = theme
          if (!seenActions.theme) appliedCount += 1
          seenActions.theme = true
        }
        return
      }
      if (step.action === 'sticker') {
        const item = planModel.resolveSticker(
          step.apply.stickerId,
          this.data.stickerLib || [],
          mock.STICKERS
        )
        if (item && !stickers.some((sticker) => sticker.id === item.id)) {
          stickers.push(Object.assign({}, item))
          appliedCount += 1
        } else if (item) {
          alreadyPresent = true
        }
      }
    })
    if (stickers.length !== (this.data.stickers || []).length) patch.stickers = stickers

    const shouldRetryMatte =
      view.actionKind === 'matte' ||
      (view.steps || []).some((step) => step.action === 'matte' && step.valid)
    if (!appliedCount && !shouldRetryMatte) {
      wx.showToast({ title: alreadyPresent ? '该贴纸已在画布' : '没有可用的本机步骤', icon: 'none' })
      return
    }

    this.setData(patch, () => {
      this.preloadStickerImages()
      this.paint()
      if (
        shouldRetryMatte &&
        this.data.matteState !== 'service' &&
        this.data.matteState !== 'loading'
      ) {
        this.retryMatte()
      }
      this.setData({ showPlanSheet: false })
      wx.showToast({
        title: appliedCount ? '已应用 ' + appliedCount + ' 项' : '已重试本机抠图',
        icon: appliedCount ? 'success' : 'none'
      })
    })
  },

  /** 兼容旧入口命名 */
  runPipeline() {
    this.openPlanSheet()
  },

  /* ---------------- F-EDT-03 临时暂存 ---------------- */
  saveDraft() {
    const draft = {
      id: 'DR-' + Date.now(),
      templateId: this.data.template.id,
      themeId: this.data.activeTheme.id,
      zoom: this.data.zoom,
      offsetX: this.data.offsetX,
      offsetY: this.data.offsetY,
      feather: this.data.feather,
      blur: this.data.blur,
      stickers: this.data.stickers,
      createdAt: new Date().toLocaleString('zh-CN')
    }
    store.saveDraft(draft)
    wx.showToast({ title: '已暂存到本机', icon: 'success' })
  },

  /* ---------------- F-OUT-01 导出 ---------------- */
  exportImage() {
    if (this.data.exporting) return
    if (!this.canvas) return
    this.setData({ exporting: true })
    const destWidth = Math.round(this.cw * this.dpr * 1.6)
    const destHeight = Math.round(this.ch * this.dpr * 1.6)
    render
      .toTempFile(this.canvas, { width: this.cw, height: this.ch, destWidth, destHeight, quality: 0.95 })
      .then((tempFilePath) => {
        app.globalData.lastResult = {
          tempFilePath,
          title: `${this.data.template.name} · ${this.data.activeTheme.name}`,
          type: 'studio',
          width: destWidth,
          height: destHeight,
          source: this.data.matteState === 'service' ? '真实抠图 · 本机服务' : '近似抠图 · 降级',
          template: this.data.template,
          theme: this.data.activeTheme
        }
        this.setData({ exporting: false })
        wx.navigateTo({ url: '/pages/result/index' })
      })
      .catch(() => {
        this.setData({ exporting: false })
        wx.showToast({ title: '导出失败，请重试', icon: 'none' })
      })
  },

  back() {
    const pages = getCurrentPages()
    if (pages.length > 1) wx.navigateBack()
    else wx.switchTab({ url: '/pages/index/index' })
  }
})
