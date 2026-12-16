/**
 * 小程序公开素材目录（F-SRV-02）。
 *
 * 数据来自后端 /api/materials/manifest：只返回已上架的模板与单张贴纸，URL 来自
 * app_oss_object 留痕。接口或网络失败时回退 mock.js + 本地占位图，保证离线可演示。
 */

const api = require('./request')
const mock = require('./mock')

const CACHE_KEY = 'ap_materials_cache_v1'
const MEMORY_TTL = 60 * 1000
const CACHE_TTL = 24 * 60 * 60 * 1000

const TONE_GRADIENTS = [
  { from: '#C7D3DB', to: '#8FA9B7' },
  { from: '#BACFCE', to: '#99B6B4' },
  { from: '#DFB199', to: '#C39078' },
  { from: '#D48982', to: '#B56D67' }
]

const DEFAULT_POSITIONS = [
  { x: 0.2, y: 0.24 },
  { x: 0.74, y: 0.2 },
  { x: 0.22, y: 0.7 },
  { x: 0.78, y: 0.66 },
  { x: 0.3, y: 0.42 },
  { x: 0.68, y: 0.46 },
  { x: 0.5, y: 0.78 }
]

let memory = null

function indexById(list) {
  const map = {}
  ;(list || []).forEach((item) => {
    if (item && item.id) map[item.id] = item
  })
  return map
}

function fallbackTemplates() {
  return mock.STUDIO_TEMPLATES.map((item) =>
    Object.assign({}, item, {
      bg: Object.assign({}, item.bg, {
        src: item.bg && item.bg.src ? item.bg.src : '',
        fallbackSrc: ''
      })
    })
  )
}

function fallbackStickers() {
  return mock.STICKERS.map((item) =>
    Object.assign({}, item, {
      pack: '图像贴纸',
      fallbackImage: ''
    })
  )
}

function normalizeSize(value, local) {
  if (value === null || value === undefined || value === '') {
    return local ? local.size || '' : ''
  }
  const size = Number(value)
  return isNaN(size) ? String(value) : size.toFixed(1) + ' MB'
}

function templateLight(category, local) {
  if (local && local.light) return local.light
  if (category === '纯色') return '柔光'
  if (category === '自然窗光') return '窗光'
  if (category === '实景影棚') return '实景光'
  return '影棚光'
}

function buildTemplates(items) {
  const localMap = indexById(mock.STUDIO_TEMPLATES)
  return (items || []).map((item, index) => {
    const local = localMap[item.id] || null
    const toneIndex = Math.min(3, Math.max(0, Number(item.coverTone) || 0))
    const tone = TONE_GRADIENTS[toneIndex]
    const localBg = local && local.bg ? local.bg : null
    const localSrc = localBg && localBg.type === 'image' ? localBg.src : ''
    const previewUrl = item.previewUrl || ''
    const primarySrc = previewUrl || localSrc
    return {
      id: item.id,
      name: item.name || (local && local.name) || item.id,
      scene: item.sceneDesc || item.scene || (local && local.scene) || '',
      tags: Array.isArray(item.tags) && item.tags.length ? item.tags : (local && local.tags) || [],
      size: normalizeSize(item.sizeMb, local),
      hot: local ? !!local.hot : index < 2,
      light: templateLight(item.category, local),
      category: item.category || '',
      previewUrl: previewUrl,
      bg: {
        type: primarySrc ? 'image' : 'linear',
        src: primarySrc,
        fallbackSrc: previewUrl ? localSrc : '',
        from: (localBg && localBg.from) || tone.from,
        to: (localBg && localBg.to) || tone.to
      }
    }
  })
}

function buildStickers(items) {
  const localMap = indexById(mock.STICKERS)
  return (items || [])
    .map((item, index) => {
      const local = localMap[item.id] || null
      const remote = item.imageUrl || item.url || ''
      const localSrc = local && local.image ? local.image : ''
      const primary = remote || localSrc
      if (!primary) return null
      const position = DEFAULT_POSITIONS[index % DEFAULT_POSITIONS.length]
      return {
        id: item.id,
        name: item.name || (local && local.name) || '图像贴纸 ' + (index + 1),
        image: primary,
        fallbackImage: remote ? localSrc : '',
        text: (local && local.text) || '',
        pack: '图像贴纸',
        x: local ? local.x : position.x,
        y: local ? local.y : position.y,
        scale: local ? local.scale : 0.16
      }
    })
    .filter(Boolean)
}

function normalizeManifest(manifest) {
  if (!manifest || !Array.isArray(manifest.templates) || !Array.isArray(manifest.stickers)) {
    throw new Error('素材目录格式异常')
  }
  return {
    templates: buildTemplates(manifest.templates),
    stickers: buildStickers(manifest.stickers),
    generatedAt: manifest.generatedAt || '',
    source: 'remote'
  }
}

function saveCache(data) {
  if (!data) return
  try {
    wx.setStorageSync(CACHE_KEY, {
      at: Date.now(),
      templates: data.templates || [],
      stickers: data.stickers || []
    })
  } catch (e) {
    /* 素材缓存失败不影响本次展示 */
  }
}

function readCache() {
  try {
    const cached = wx.getStorageSync(CACHE_KEY)
    if (!cached || !cached.at || Date.now() - cached.at > CACHE_TTL) return null
    if (!Array.isArray(cached.templates) || !Array.isArray(cached.stickers)) return null
    return {
      templates: cached.templates,
      stickers: cached.stickers,
      generatedAt: '',
      source: 'cache'
    }
  } catch (e) {
    return null
  }
}

/**
 * 拉取素材目录。
 * force=true 时优先请求后端；失败后先用最近缓存，再回退本地占位素材。
 */
function loadMaterials(force) {
  if (!force && memory && Date.now() - memory.at < MEMORY_TTL) {
    return Promise.resolve(memory.data)
  }
  return api
    .fetchMaterialsManifest()
    .then((manifest) => {
      const data = normalizeManifest(manifest)
      memory = { at: Date.now(), data: data }
      saveCache(data)
      return data
    })
    .catch(() => {
      const cached = readCache()
      if (cached) return cached
      return {
        templates: fallbackTemplates(),
        stickers: fallbackStickers(),
        generatedAt: '',
        source: 'local'
      }
    })
}

module.exports = {
  loadMaterials,
  fallbackTemplates,
  fallbackStickers
}
