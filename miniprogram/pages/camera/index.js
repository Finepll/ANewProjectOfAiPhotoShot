const app = getApp()
const mock = require('../../utils/mock')
const quality = require('../../utils/quality')

function readImageInfo(path) {
  return new Promise((resolve) => {
    wx.getImageInfo({
      src: path,
      success: (info) => resolve({ width: info.width, height: info.height, type: info.type }),
      fail: () => resolve(null)
    })
  })
}

Page({
  data: {
    guides: mock.CAPTURE_GUIDES,
    guideIndex: 0,
    // 光线检测（F-CAP-01 光线提示）
    lightText: '正在检测光线…',
    lightLevel: 'ok',
    brightness: 0,
    // 相机
    device: 'front',
    cameraReady: false,
    cameraError: false,
    // 质检（F-CAP-03）
    checking: false,
    checkList: [],
    checkPass: false,
    checkScore: 0,
    checkingIndex: 0,
    qualityError: '',
    showSheet: false,
    shotPath: '',
    shotFrom: 'camera'
  },

  onLoad() {
    this.cameraContext = wx.createCameraContext()
    this.qualitySeq = 0
  },

  onShow() {
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setSelected(2)
      this.setTabBarHidden(false)
    }
    this.rotateGuide()
  },

  onHide() {
    this.stopTimers()
  },

  onUnload() {
    this.qualitySeq = (this.qualitySeq || 0) + 1
    this.stopTimers()
    this.stopFrameDetect()
  },

  stopTimers() {
    if (this.guideTimer) clearInterval(this.guideTimer)
    if (this.lightTimer) clearInterval(this.lightTimer)
  },

  rotateGuide() {
    if (this.guideTimer) clearInterval(this.guideTimer)
    this.guideTimer = setInterval(() => {
      this.setData({ guideIndex: (this.data.guideIndex + 1) % this.data.guides.length })
    }, 2800)
  },

  /* ---------------- F-CAP-01 光线实时提示 ---------------- */
  startFrameDetect() {
    this.stopFrameDetect()
    if (!this.cameraContext || typeof this.cameraContext.onCameraFrame !== 'function') {
      // 低版本基础库不支持实时帧，退化为环境光估计
      this.setData({ lightText: '光线提示需基础库 2.7.0+', lightLevel: 'ok' })
      return
    }
    try {
      this.frameListener = this.cameraContext.onCameraFrame((frame) => {
        if (!frame || !frame.data) return
        const data = new Uint8ClampedArray(frame.data)
        let sum = 0
        let count = 0
        const step = 4 * 37 // 稀疏采样，降低计算量
        for (let i = 0; i < data.length; i += step) {
          sum += (data[i] + data[i + 1] + data[i + 2]) / 3
          count += 1
        }
        const avg = count ? Math.round(sum / count) : 0
        let lightText = '光线良好，保持不动'
        let lightLevel = 'ok'
        if (avg < 70) {
          lightText = '画面偏暗，请面向光源'
          lightLevel = 'dark'
        } else if (avg > 205) {
          lightText = '画面过曝，避免直射强光'
          lightLevel = 'bright'
        }
        if (Math.abs(avg - this.data.brightness) > 6) {
          this.setData({ brightness: avg, lightText, lightLevel })
        }
      })
      this.frameListener.start()
    } catch (e) {
      this.setData({ lightText: '光线检测不可用，已跳过', lightLevel: 'ok' })
    }
  },

  stopFrameDetect() {
    if (this.frameListener && typeof this.frameListener.stop === 'function') {
      this.frameListener.stop()
    }
    this.frameListener = null
  },

  onCameraReady() {
    // 质检弹层会卸载 camera，重新挂载后需要重建 context 与帧监听
    this.cameraContext = wx.createCameraContext()
    this.setData({ cameraReady: true, cameraError: false })
    this.startFrameDetect()
  },

  onCameraError() {
    this.setData({ cameraError: true, cameraReady: false })
  },

  switchCamera() {
    this.setData({ device: this.data.device === 'front' ? 'back' : 'front' })
  },

  /* ---------------- 拍摄 ---------------- */
  takePhoto() {
    if (!this.data.cameraReady || !this.cameraContext) {
      wx.showToast({ title: '相机还没准备好', icon: 'none' })
      return
    }
    if (!app.ensureAgreement()) return
    wx.vibrateShort({ type: 'light' })
    this.cameraContext.takePhoto({
      quality: 'high',
      success: (res) => {
        this.setData({ shotPath: res.tempImagePath, shotFrom: 'camera' })
        this.runQuality(res.tempImagePath)
      },
      fail: () => wx.showToast({ title: '拍摄失败，请重试', icon: 'none' })
    })
  },

  /* ---------------- F-CAP-02 相册导入 ---------------- */
  importAlbum() {
    if (!app.ensureAgreement()) return
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['album'],
      success: (res) => {
        const file = res.tempFiles[0]
        this.setData({ shotPath: file.tempFilePath, shotFrom: 'album' })
        app.globalData.sourceMeta = { width: file.width, height: file.height, size: file.size }
        this.runQuality(file.tempFilePath)
      }
    })
  },

  /* ---------------- F-CAP-03 照片质检与重拍引导 ---------------- */
  runQuality(path) {
    if (!path) return
    const seq = (this.qualitySeq || 0) + 1
    this.qualitySeq = seq
    // 先释放相机原生层，否则会盖住质检弹层
    this.stopFrameDetect()
    this.setTabBarHidden(true)
    const checks = mock.QUALITY_CHECKS.map((item) => ({
      key: item.key,
      name: item.name,
      desc: item.desc,
      state: 'wait',
      hint: ''
    }))
    this.setData({
      showSheet: true,
      checking: true,
      checkList: checks,
      checkingIndex: 0,
      checkScore: 0,
      checkPass: false,
      qualityError: '',
      shotPath: path
    })

    Promise.all([quality.requestQuality(path), readImageInfo(path)])
      .then(([result, info]) => {
        if (seq !== this.qualitySeq) return
        this.applyQualityResult(result, info)
      })
      .catch((err) => {
        if (seq !== this.qualitySeq) return
        this.failQuality(err)
      })
  },

  applyQualityResult(result, info) {
    const width = (info && info.width) || result.width || 0
    const height = (info && info.height) || result.height || 0
    const longSide = Math.max(width, height)
    const widthText = width && height ? `${width}×${height}` : '未能读取尺寸'
    const exposureText =
      result.exposure === 'normal'
        ? '曝光正常'
        : result.exposure === 'bright'
          ? '画面过曝，避免直射强光'
          : '画面偏暗，请面向光源'
    const sharpnessText =
      result.sharpness === 'clear'
        ? '画面清晰'
        : result.sharpness === 'slightly_blurry'
          ? '轻微模糊，建议稳住手机重拍'
          : '画面模糊，请重新对焦'
    const faceCount = Math.max(0, Number(result.faceCount) || 0)

    const list = (this.data.checkList || []).map((item) => {
      let pass = true
      let hint = item.desc
      if (item.key === 'size') {
        pass = longSide >= 600
        hint = widthText
      } else if (item.key === 'exposure') {
        pass = result.exposure === 'normal'
        hint = `${exposureText} · 亮度 ${Math.round(Number(result.brightness) || 0)}`
      } else if (item.key === 'sharpness') {
        pass = result.sharpness === 'clear'
        hint = `${sharpnessText} · 清晰度 ${Math.round(Number(result.blurScore) || 0)}`
      } else if (item.key === 'face') {
        pass = faceCount >= 1
        hint = faceCount > 0 ? `检测到 ${faceCount} 张人脸` : '未检测到人脸，请正对镜头'
      } else if (item.key === 'front') {
        pass = result.frontal !== false
        hint = pass
          ? `正对镜头（偏转 ${Math.round((result.yaw || 0) * 100)}%）`
          : `检测到侧脸或歪头（偏转 ${Math.round((result.yaw || 0) * 100)}%，倾斜 ${Math.round(result.roll || 0)}°），请正对镜头`
      } else if (item.key === 'multi') {
        pass = faceCount === 1
        hint =
          faceCount > 1
            ? `检测到 ${faceCount} 张人脸，请只保留 1 人`
            : faceCount === 0
              ? '未检测到人脸'
              : '画面中仅 1 张人脸'
      }
      return Object.assign({}, item, {
        state: pass ? 'pass' : 'fail',
        hint
      })
    })
    const passedCount = list.filter((item) => item.state === 'pass').length
    const allPass = passedCount === list.length && !!result.passed
    this.setData({
      checking: false,
      checkList: list,
      checkPass: allPass,
      checkScore: Math.round((passedCount / list.length) * 100),
      qualityError: ''
    })
  },

  failQuality(error) {
    const message = quality.describeError(error)
    const list = (this.data.checkList || []).map((item) =>
      Object.assign({}, item, { state: 'error', hint: '未检测' })
    )
    this.setData({
      checking: false,
      checkList: list,
      checkPass: false,
      checkScore: 0,
      qualityError: message
    })
  },

  retryQuality() {
    if (this.data.checking) return
    const path = this.data.shotPath
    if (path) this.runQuality(path)
  },

  retake() {
    this.qualitySeq = (this.qualitySeq || 0) + 1
    this.setData({
      showSheet: false,
      shotPath: '',
      cameraReady: false,
      checking: false,
      qualityError: ''
    })
    this.setTabBarHidden(false)
  },

  /** 自定义 tabBar 是独立层，会盖住页面底部，弹层期间先收起 */
  setTabBarHidden(hidden) {
    if (typeof this.getTabBar !== 'function') return
    const bar = this.getTabBar()
    if (bar && typeof bar.setHidden === 'function') bar.setHidden(hidden)
  },

  noop() {},

  /** 使用这张：按用户当前意图分流 */
  usePhoto() {
    if (this.data.checking) {
      wx.showToast({ title: '质检还没完成', icon: 'none' })
      return
    }
    const path = this.data.shotPath
    app.globalData.sourcePhoto = path
    app.globalData.sourceFrom = this.data.shotFrom
    const template = app.globalData.activeTemplate
    const spec = app.globalData.activeSpec
    this.setData({ showSheet: false })
    this.setTabBarHidden(false)

    if (spec && !template) {
      wx.navigateTo({ url: '/pages/idphoto/index' })
      return
    }
    const query = template ? `?templateId=${template.id}` : ''
    wx.navigateTo({ url: `/pages/editor/index${query}` })
  },

  goSettings() {
    wx.openSetting({})
  }
})
