const app = getApp()
const mock = require('../../utils/mock')
const store = require('../../utils/store')
const render = require('../../utils/render')
const matte = require('../../utils/matte')
const quality = require('../../utils/quality')
const request = require('../../utils/request')

/** 常用用途 → 规格推荐（F-ID-01） */
const USAGES = ['简历', '报名表', '资格证', '驾驶证', '护照', '签证', '社保', '社交头像']

/** 规格缩略图按比例换算成固定高度下的宽度（WXSS 老版本不支持 aspect-ratio） */
const SPECS = mock.ID_SPECS.map((item) => Object.assign({}, item, { bw: Math.round(108 * item.ratio) }))

const MAX_CANVAS_WIDTH_RPX = 694
const MAX_CANVAS_HEIGHT_RPX = 720

/** 画布尺寸跟随规格比例变化，而不是拉伸人像 */
function canvasSizeFor(spec) {
  const ratio = (spec && spec.ratio) || 1
  let width = MAX_CANVAS_WIDTH_RPX
  let height = Math.round(width / ratio)
  if (height > MAX_CANVAS_HEIGHT_RPX) {
    height = MAX_CANVAS_HEIGHT_RPX
    width = Math.round(height * ratio)
  }
  return { width: width, height: height }
}

function colorDistance(left, right) {
  const a = String(left || '').replace('#', '')
  const b = String(right || '').replace('#', '')
  if (a.length !== 6 || b.length !== 6) return 999
  return (
    Math.abs(parseInt(a.slice(0, 2), 16) - parseInt(b.slice(0, 2), 16)) +
    Math.abs(parseInt(a.slice(2, 4), 16) - parseInt(b.slice(2, 4), 16)) +
    Math.abs(parseInt(a.slice(4, 6), 16) - parseInt(b.slice(4, 6), 16))
  )
}

Page({
  data: {
    keyword: '',
    usages: USAGES,
    activeUsage: '',
    specs: SPECS,
    filtered: SPECS,
    recommendIds: [],
    activeSpec: SPECS[0],
    backdrops: [],
    activeBackdrop: mock.ID_BACKDROPS[0],
    customLocked: false,
    zoom: 1,
    headOffset: 0,
    checks: [],
    freqLeft: 5,
    matteState: 'loading',
    matteLabel: '抠图中…',
    matteHint: '正在请求本机抠图服务；当前先显示原图近似结果。',
    ready: false,
    showDest: false,
    exporting: false,
    canvasW: canvasSizeFor(SPECS[0]).width,
    canvasH: canvasSizeFor(SPECS[0]).height,
    poseState: 'checking',
    poseMessage: '正在识别是否为正面照…',
    poseDetail: '本机人脸姿态检测中，照片不上云',
    poseError: '',
    poseRetryMode: '',
    poseCorrected: false
  },

  onLoad() {
    this.matteSeq = 0
    this.portraitSeq = 0
    this.correctSeq = 0
    this.cloudPollTimer = null
    this.cutoutPath = ''
    this.cutoutImage = null
    const preset = app.globalData.activeSpec
    const spec = preset || SPECS[0]
    // 规格是「一次性意图」：进入工作台即消费，避免影响后续普通拍摄的分流
    if (preset) app.globalData.activeSpec = null
    const pendingColor = app.globalData.activeIdBackdropColor || ''
    app.globalData.activeIdBackdropColor = ''
    this.pendingBackdropColor = pendingColor
    const size = canvasSizeFor(spec)
    this.setData({
      activeSpec: spec,
      activeUsage: (spec.usage || [])[0] || '',
      canvasW: size.width,
      canvasH: size.height
    })
    this.refreshBackdrops(spec)
    this.refreshRecommend(spec)
    this.refreshFreq()
  },

  onReady() {
    this.initCanvas()
  },

  onUnload() {
    this.portraitSeq = (this.portraitSeq || 0) + 1
    this.correctSeq = (this.correctSeq || 0) + 1
    this.stopCorrectionTimer()
    this.matteSeq = (this.matteSeq || 0) + 1
    if (this.cutoutPath) matte.release(this.cutoutPath)
    this.cutoutPath = ''
    this.cutoutImage = null
    this.canvas = null
    this.ctx = null
    this.image = null
  },

  /* ---------------- F-ID-01 规格库与智能推荐 ---------------- */
  onKeyword(e) {
    const keyword = e.detail.value
    const list = this.data.specs.filter((item) => {
      const text = `${item.name}${item.mm}${(item.usage || []).join('')}`
      return !keyword || text.indexOf(keyword) > -1
    })
    this.setData({ keyword, filtered: list })
  },

  pickUsage(e) {
    const usage = e.currentTarget.dataset.usage
    const next = this.data.activeUsage === usage ? '' : usage
    const list = next
      ? this.data.specs.filter((item) => (item.usage || []).indexOf(next) > -1)
      : this.data.specs
    const id = next ? mock.SPEC_RECOMMEND[next] : ''
    this.setData({
      activeUsage: next,
      filtered: list,
      recommendIds: id ? [id] : []
    })
    if (id) {
      const hit = this.data.specs.find((item) => item.id === id)
      if (hit) this.pickSpec({ currentTarget: { dataset: { id: hit.id } } })
    }
  },

  refreshRecommend(spec) {
    const ids = []
    ;(spec.usage || []).forEach((usage) => {
      const id = mock.SPEC_RECOMMEND[usage]
      if (id && ids.indexOf(id) === -1) ids.push(id)
    })
    this.setData({ recommendIds: ids.slice(0, 3) })
  },

  pickSpec(e) {
    const id = e.currentTarget.dataset.id
    const spec = this.data.specs.find((item) => item.id === id)
    if (!spec) return
    app.globalData.activeSpec = spec
    const size = canvasSizeFor(spec)
    this.setData({ activeSpec: spec, canvasW: size.width, canvasH: size.height }, () => this.resizeCanvas())
    this.refreshBackdrops(spec)
    this.refreshRecommend(spec)
  },

  /* ---------------- F-ID-02 抠图与底色替换 ---------------- */
  refreshBackdrops(spec) {
    const formal = spec.id === 'SP-4'
    let list = formal ? mock.ID_BACKDROPS.filter((item) => item.formal) : mock.ID_BACKDROPS.slice()
    let active = list.find((item) => item.key === (this.data.activeBackdrop || {}).key) || list[0]
    if (this.pendingBackdropColor) {
      const color = String(this.pendingBackdropColor).trim().toUpperCase()
      let matched = list.find((item) => String(item.color).toUpperCase() === color)
      if (!matched && formal) {
        let nearest = null
        let best = 999
        list.forEach((item) => {
          const distance = colorDistance(color, item.color)
          if (distance < best) {
            best = distance
            nearest = item
          }
        })
        if (nearest && best <= 120) matched = nearest
      }
      if (!matched && !formal) {
        const custom = list.find((item) => item.key === 'cream')
        if (custom) {
          matched = Object.assign({}, custom, { color: color, name: '自定义色' })
          list = list.map((item) => (item.key === 'cream' ? matched : item))
        }
      }
      if (matched) active = matched
      this.pendingBackdropColor = ''
    }
    this.setData({ backdrops: list, activeBackdrop: active || list[0], customLocked: formal })
  },

  pickBackdrop(e) {
    const key = e.currentTarget.dataset.key
    const backdrop = this.data.backdrops.find((item) => item.key === key)
    if (!backdrop) return
    this.setData({ activeBackdrop: backdrop })
    this.paint()
  },

  onCustomColor(e) {
    if (this.data.customLocked) return
    const hex = e.detail.value
    const list = this.data.backdrops.map((item) =>
      item.key === 'cream' ? Object.assign({}, item, { color: hex }) : item
    )
    this.setData({ backdrops: list })
    this.paint()
  },

  /* ---------------- F-ID-03 自动裁切与构图校正 ---------------- */
  onZoom(e) {
    this.setData({ zoom: e.detail.value })
    this.paint()
  },

  onHeadOffset(e) {
    this.setData({ headOffset: e.detail.value })
    this.paint()
  },

  evaluate() {
    const spec = this.data.activeSpec
    const zoom = this.data.zoom
    const headOffset = this.data.headOffset
    const range = spec.id === 'SP-6' ? [0.45, 0.68] : [0.55, 0.7]
    const head = Math.round((spec.headRatio + (zoom - 1) * 0.22) * 100)
    const headOk = head >= range[0] * 100 && head <= range[1] * 100
    const marginOk = headOffset >= -0.32 && headOffset <= 0.32
    const centerOk = Math.abs(zoom - 1) <= 0.35
    this.setData({
      checks: [
        {
          key: 'head',
          name: '头部占比',
          value: head + '%',
          ok: headOk,
          tip: headOk ? '符合 ' + Math.round(range[0] * 100) + '%~' + Math.round(range[1] * 100) + '%' : '请用缩放微调'
        },
        {
          key: 'center',
          name: '居中度',
          value: centerOk ? '居中' : '偏移',
          ok: centerOk,
          tip: centerOk ? '人像水平居中' : '请减少缩放偏移'
        },
        {
          key: 'margin',
          name: '边距留白',
          value: marginOk ? '达标' : '过偏',
          ok: marginOk,
          tip: marginOk ? '头顶留白达标' : '请调整上下位置'
        }
      ]
    })
  },

  refreshFreq() {
    const freq = store.getFreq()
    this.setData({ freqLeft: Math.max(0, 5 - (freq.count || 0)) })
  },

  /* ---------------- 画布 ---------------- */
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
        this.canvas = canvas
        this.dpr = dpr
        this.syncCanvasSize(res[0])

        const src = app.globalData.sourcePhoto
        if (!src) {
          wx.showModal({
            title: '还没有照片',
            content: '证件照需要一张人像照，请先拍摄或从相册导入。',
            confirmText: '去拍摄',
            success: (r) => {
              if (r.confirm) wx.switchTab({ url: '/pages/camera/index' })
              else wx.navigateBack()
            }
          })
          return
        }
        this.preparePortrait(src)
      })
  },

  syncCanvasSize(nodeSize) {
    if (!this.canvas || !nodeSize || !nodeSize.width || !nodeSize.height) return
    const width = nodeSize.width
    const height = nodeSize.height
    const canvas = this.canvas
    canvas.width = Math.round(width * this.dpr)
    canvas.height = Math.round(height * this.dpr)
    const ctx = canvas.getContext('2d')
    ctx.scale(canvas.width / width, canvas.height / height)
    this.ctx = ctx
    this.cw = width
    this.ch = height
  },

  /* ---------------- 正面姿态识别与自动转正 ---------------- */
  loadPortrait(src) {
    if (!this.canvas) return Promise.resolve()
    return render
      .loadImage(this.canvas, src)
      .then((image) => {
        this.image = image
        this.setData({ ready: true }, () => this.paint())
        this.loadMatte(src)
      })
      .catch(() => wx.showToast({ title: '照片加载失败', icon: 'none' }))
  },

  preparePortrait(src) {
    const seq = (this.portraitSeq || 0) + 1
    this.portraitSeq = seq
    this.setData({
      poseState: 'checking',
      poseMessage: '正在识别是否为正面照…',
      poseDetail: '本机人脸姿态检测中，照片不上云',
      poseError: '',
      poseRetryMode: '',
      poseCorrected: false
    })
    quality
      .requestQuality(src)
      .then((result) => {
        if (seq !== this.portraitSeq) return
        if (result.faceCount === 0) {
          this.failPose('未检测到人脸，无法制作证件照。请返回重拍或换一张清晰的单人正面照。', 'detect')
          return
        }
        if (result.faceCount > 1) {
          this.failPose('检测到多张人脸，证件照仅支持单人照片。请返回重拍或换一张单人正面照。', 'detect')
          return
        }
        if (result.frontal !== false) {
          this.setData({ poseState: 'ready' })
          this.loadPortrait(src)
          return
        }
        this.beginCorrection(src, 1, true)
      })
      .catch((err) => {
        if (seq !== this.portraitSeq) return
        this.failPose(quality.describeError(err), 'detect')
      })
  },

  beginCorrection(src, attempt, allowPrompt) {
    if (!src) return
    const privacy = app.globalData.privacy || {}
    if (privacy.cloudAllowed) {
      this.correctToFrontal(src, attempt)
      return
    }
    if (!allowPrompt) {
      this.failPose('需要先开启云端生成授权，才能自动将照片调整为正面照。', 'cloud')
      return
    }
    if (!request.getToken()) {
      this.failPose('请先登录后再使用云端自动转正。', 'cloud')
      return
    }
    wx.showModal({
      title: '需要云端转正',
      content: '检测到当前照片不是正面照，证件照需要正面照。将调用云端图片编辑自动调整为正面照：上传 1 张照片，原图即删，结果保留 30 天。是否开启云端授权并继续？',
      confirmText: '开启授权',
      cancelText: '返回重拍',
      success: (res) => {
        if (!res.confirm) {
          this.failPose('证件照需要正面照。可返回重拍，或开启云端自动转正。', 'cloud')
          return
        }
        request
          .updatePrivacy({ cloudAllowed: 1 })
          .then((data) => {
            store.applyProfile(data)
            app.refreshGlobal()
            this.correctToFrontal(src, attempt)
          })
          .catch((err) => {
            this.failPose(this.describeCorrectionError(err), 'cloud')
          })
      }
    })
  },

  correctToFrontal(src, attempt) {
    if (!src) return
    const seq = (this.correctSeq || 0) + 1
    this.correctSeq = seq
    this.correctStartedAt = Date.now()
    const prompt =
      attempt > 1
        ? '请把这张照片中的人物头部严格调整为正面正视镜头：双眼平视、鼻子居中、头部端正不倾斜、不侧脸，双肩水平；保持人物五官与身份特征不变，输出标准证件照半身正面构图，不要改变服装与背景，不要添加文字或水印。'
        : '请把这张照片中的人物头部调整为正面正视镜头：双眼平视镜头、头部摆正不歪头、不侧脸，保持人物五官与身份特征不变，输出适合证件照的半身正面照，不要改变服装和背景，不要添加文字或水印。'
    this.setData({
      poseState: 'correcting',
      poseMessage: attempt > 1 ? '正在二次调整为正面照…' : '检测到非正面照，正在自动转正',
      poseDetail: '调用云端图片编辑中，通常需要 20~90 秒，请稍候',
      poseError: '',
      poseRetryMode: ''
    })
    request
      .submitCloudTask({
        filePath: src,
        capability: 'IMAGE_EDIT',
        prompt: prompt,
        paramsJson: '{}',
        authScope: '证件照自动转正：上传 1 张照片，仅用于调整正面姿态，原图即删'
      })
      .then((task) => {
        if (seq !== this.correctSeq) return
        this.correctTaskNo = task.taskNo
        const status = Number(task.status) || 0
        if (status === 2) {
          this.finishCorrection(task.taskNo, attempt, seq)
          return
        }
        if (status === 3 || status === 4) {
          this.failCorrection(task.errorMessage || (status === 4 ? '任务已取消，次数已退回' : '云端图片编辑失败，次数已退回'))
          return
        }
        this.pollCorrection(task.taskNo, attempt, seq, 0)
      })
      .catch((err) => {
        if (seq !== this.correctSeq) return
        this.handleCorrectionError(err, src)
      })
  },

  pollCorrection(taskNo, attempt, seq, failures) {
    this.stopCorrectionTimer()
    this.cloudPollTimer = setTimeout(() => {
      if (seq !== this.correctSeq) return
      request
        .getCloudTask(taskNo)
        .then((task) => {
          if (seq !== this.correctSeq) return
          const status = Number(task.status) || 0
          if (status === 2) {
            this.finishCorrection(taskNo, attempt, seq)
            return
          }
          if (status === 3 || status === 4) {
            this.failCorrection(task.errorMessage || (status === 4 ? '任务已取消，次数已退回' : '云端转正失败，次数已退回'))
            return
          }
          const elapsed = Math.max(1, Math.round((Date.now() - this.correctStartedAt) / 1000))
          const label = task.statusText || (status === 1 ? '模型处理中' : '排队中')
          this.setData({ poseDetail: label + ' · 已等待 ' + elapsed + ' 秒，结果返回后自动替换' })
          this.pollCorrection(taskNo, attempt, seq, 0)
        })
        .catch((err) => {
          if (seq !== this.correctSeq) return
          if (failures + 1 >= 4) {
            this.handleCorrectionError(err, app.globalData.sourcePhoto)
            return
          }
          this.pollCorrection(taskNo, attempt, seq, failures + 1)
        })
    }, 2500)
  },

  stopCorrectionTimer() {
    if (this.cloudPollTimer) {
      clearTimeout(this.cloudPollTimer)
      this.cloudPollTimer = null
    }
  },

  finishCorrection(taskNo, attempt, seq) {
    this.stopCorrectionTimer()
    this.setData({ poseDetail: '模型已返回，正在下载并复核正面姿态…' })
    request
      .downloadCloudResult(taskNo)
      .then((filePath) => {
        if (seq !== this.correctSeq) return null
        return quality
          .requestQuality(filePath)
          .then((result) => {
            if (seq !== this.correctSeq) return
            if (result.faceCount === 1 && result.frontal !== false) {
              this.applyCorrectedPhoto(filePath)
              return
            }
            if (attempt < 2 && result.faceCount === 1) {
              app.globalData.sourcePhoto = filePath
              this.correctToFrontal(filePath, attempt + 1)
              return
            }
            this.failPose('云端返回的照片仍未通过正面姿态复核，请重试或返回重拍。', 'cloud')
          })
          .catch(() => {
            if (seq !== this.correctSeq) return
            this.applyCorrectedPhoto(filePath)
          })
      })
      .catch((err) => {
        if (seq !== this.correctSeq) return
        this.handleCorrectionError(err, app.globalData.sourcePhoto)
      })
  },

  applyCorrectedPhoto(filePath) {
    app.globalData.sourcePhoto = filePath
    this.setData({ poseState: 'ready', poseCorrected: true, poseError: '', poseDetail: '' })
    wx.showToast({ title: '已自动调整为正面照', icon: 'none', duration: 2000 })
    this.loadPortrait(filePath)
  },

  failCorrection(message) {
    this.stopCorrectionTimer()
    this.failPose(message, 'cloud')
  },

  failPose(message, retryMode) {
    this.stopCorrectionTimer()
    this.setData({
      poseState: 'error',
      poseMessage: '证件照需要正面照',
      poseDetail: '',
      poseError: message || '处理失败，请重试。',
      poseRetryMode: retryMode || 'none'
    })
  },

  handleCorrectionError(err, src) {
    if (err && err.code === 50002) {
      this.beginCorrection(src, 1, false)
      return
    }
    this.failPose(this.describeCorrectionError(err), 'cloud')
  },

  describeCorrectionError(err) {
    const code = err && err.code
    const message = (err && err.message) || ''
    if (code === 20001 || code === 20002) return '登录态已失效，请重新登录后再试。'
    if (code === 40001) return message || '可用生成次数不足，暂时无法云端转正。'
    if (code === 50001) return message || '云端任务排队较多，请稍后重试。'
    if (code === 50003) return message || '云端图片编辑尚未配置完成，请稍后重试。'
    if (code === 50005) return message || '云端结果已过期，请重试。'
    if (message.indexOf('url not in domain list') > -1) return '请求域名未放行，请检查开发者工具域名设置。'
    return message || '云端转正失败，请稍后重试。'
  },

  retryPortraitCheck() {
    const src = app.globalData.sourcePhoto
    if (src) this.preparePortrait(src)
  },

  retryPortraitCorrect() {
    const src = app.globalData.sourcePhoto
    if (src) this.beginCorrection(src, 1, true)
  },

  goRetake() {
    this.portraitSeq = (this.portraitSeq || 0) + 1
    this.correctSeq = (this.correctSeq || 0) + 1
    this.stopCorrectionTimer()
    app.globalData.activeSpec = this.data.activeSpec
    wx.switchTab({ url: '/pages/camera/index' })
  },

  resizeCanvas() {
    if (!this.canvas) return
    wx.createSelectorQuery()
      .select('#stage')
      .fields({ size: true })
      .exec((res) => {
        if (!res || !res[0] || !this.canvas) return
        this.syncCanvasSize(res[0])
        this.setData({ zoom: 1, headOffset: 0 }, () => this.paint())
      })
  },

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

  paint() {
    if (!this.ctx || !this.image) return
    const spec = this.data.activeSpec
    const ctx = this.ctx
    const cw = this.cw
    const ch = this.ch

    ctx.clearRect(0, 0, cw, ch)
    ctx.fillStyle = this.data.activeBackdrop.color
    ctx.fillRect(0, 0, cw, ch)

    const realCutout = this.data.matteState === 'service' && this.cutoutImage
    const personImage = realCutout ? this.cutoutImage : this.image
    const crop = render.computeCrop(personImage.width, personImage.height, cw / ch, this.data.zoom, this.data.headOffset)
    ctx.save()
    ctx.drawImage(personImage, crop.sx, crop.sy, crop.sw, crop.sh, 0, 0, cw, ch)
    ctx.restore()

    // 人脸占位提示框（演示环境用椭圆近似端侧人脸框）
    ctx.save()
    ctx.strokeStyle = 'rgba(252,247,223,0.85)'
    ctx.setLineDash([6, 6])
    ctx.lineWidth = 2
    const faceH = ch * (spec.headRatio + (this.data.zoom - 1) * 0.22)
    const faceW = faceH * 0.72
    ctx.beginPath()
    ctx.ellipse(cw / 2, ch * 0.24 + faceH / 2, faceW / 2, faceH / 2, 0, 0, Math.PI * 2)
    ctx.stroke()
    ctx.restore()

    this.evaluate()
  },

  /* ---------------- F-ID-04 单张成品导出 ---------------- */
  openDest() {
    if (this.data.poseState !== 'ready') {
      const processing = this.data.poseState === 'checking' || this.data.poseState === 'correcting'
      wx.showToast({ title: processing ? '正面照处理中，请稍候' : '请先处理正面照', icon: 'none' })
      return
    }
    this.setData({ showDest: true })
  },

  closeDest() {
    this.setData({ showDest: false })
  },

  chooseDest(e) {
    const dest = e.currentTarget.dataset.dest
    if (this.data.exporting) return
    if (this.data.freqLeft <= 0) {
      wx.showToast({ title: '今日频次已用完', icon: 'none' })
      return
    }
    if (!this.ctx) return
    this.setData({ exporting: true })
    const spec = this.data.activeSpec
    const backdrop = this.data.activeBackdrop
    const px = spec.px.split(' × ')
    const destWidth = Number(px[0]) * 2
    const destHeight = Number(px[1]) * 2
    render
      .toTempFile(this.canvas, {
        width: this.cw,
        height: this.ch,
        destWidth,
        destHeight,
        quality: 0.95
      })
      .then((tempFilePath) => {
        store.bumpFreq()
        this.refreshFreq()
        const record = {
          id: store.createWorkId(),
          title: spec.name + ' · ' + backdrop.name + '底',
          type: 'idphoto',
          layout: spec.name + '（' + spec.mm + '）',
          dest,
          destText: dest === 'album' ? '已保存到相册' : dest === 'sandbox' ? '临时暂存（24 小时）' : '仅本次查看',
          savedToAlbum: dest === 'album',
          source: this.data.matteState === 'service' ? '真实抠图 · 本机服务' : '近似抠图 · 降级',
          matteMode: this.data.matteState === 'service' ? 'service' : 'fallback',
          createdAt: new Date().toLocaleString('zh-CN'),
          spec: spec.name,
          size: spec.px,
          bg: { type: 'solid', color: backdrop.color }
        }
        store.addWork(record)
        app.globalData.lastResult = Object.assign({ tempFilePath, width: destWidth, height: destHeight }, record)
        this.setData({ exporting: false, showDest: false })
        wx.navigateTo({ url: '/pages/result/index' })
      })
      .catch(() => {
        this.setData({ exporting: false })
        wx.showToast({ title: '导出失败，请重试', icon: 'none' })
      })
  },

  noop() {},

  back() {
    const pages = getCurrentPages()
    if (pages.length > 1) wx.navigateBack()
    else wx.switchTab({ url: '/pages/index/index' })
  }
})
