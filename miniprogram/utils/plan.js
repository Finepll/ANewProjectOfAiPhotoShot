const PRESET_META = {
  WARM: { label: '暖阳', themeId: 'TH-1' },
  COOL: { label: '冷调', themeId: 'TH-2' },
  MONO: { label: '黑白', themeId: 'TH-3' },
  FILM: { label: '胶片', themeId: 'TH-4' },
  PIXEL: { label: '像素风', themeId: 'TH-5' },
  SOFT: { label: '柔焦', themeId: 'TH-6' },
  SHARPEN: { label: '锐化', themeId: 'TH-7' },
  OUTLINE: { label: '描边', themeId: 'TH-7' }
}

const SPEC_META = {
  '1IN': { specId: 'SP-1', label: '一寸' },
  '2IN': { specId: 'SP-2', label: '二寸' },
  SMALL_1IN: { specId: 'SP-3', label: '小一寸' },
  SMALL_2IN: { specId: 'SP-5', label: '小二寸' }
}

const STYLE_LABEL = {
  ILLUSTRATION: '插画风',
  ANIME: '动漫风',
  COMIC: '漫画风'
}

const SCENE_LABEL = {
  STUDIO: '影棚背景',
  OUTDOOR: '户外背景',
  OFFICE: '办公背景',
  PURE: '纯色背景'
}

function pad2(value) {
  return value < 10 ? '0' + value : String(value)
}

function collectStickers(lib, fallbackLib) {
  const result = []
  const seen = {}
  ;(lib || []).concat(fallbackLib || []).forEach((item) => {
    if (!item || !item.id || seen[item.id]) return
    seen[item.id] = true
    result.push(item)
  })
  return result
}

/** 兼容 LLM 输出的 SK-02、sticker02、「图像贴纸 03」等写法 */
function resolveSticker(ref, lib, fallbackLib) {
  const pool = collectStickers(lib, fallbackLib)
  if (!pool.length) return null
  const raw = String(ref || '').trim()
  if (!raw) return pool[0]
  const upper = raw.toUpperCase()
  let hit = pool.find((item) => String(item.id || '').toUpperCase() === upper)
  if (hit) return hit
  hit = pool.find((item) => String(item.name || '').trim() === raw)
  if (hit) return hit

  const code = raw.match(/(?:SK|STICKER)[-_ ]?(\d{1,2})/i)
  if (code) {
    const wanted = 'SK-' + pad2(Number(code[1]))
    hit = pool.find((item) => String(item.id || '').toUpperCase() === wanted)
    if (hit) return hit
  }
  const number = raw.match(/(\d{1,2})/)
  if (number) {
    const parsed = Number(number[1])
    const padded = pad2(parsed)
    hit = pool.find((item) => String(item.name || '').indexOf(padded) > -1)
    if (hit) return hit
    if (parsed >= 1 && parsed <= pool.length) return pool[parsed - 1]
  }
  return null
}

function mapStep(rawStep, index, ctx) {
  const step = rawStep || {}
  const capability = String(step.capability || '')
  const execution = String(step.execution || 'DEVICE').toUpperCase()
  const params = step.params || {}
  const cloud = execution === 'CLOUD'
  let title = capability || '未知能力'
  let detail = ''
  let action = 'none'
  let valid = false
  let statusLabel = '仅提示'
  let statusClass = 'tag'
  let apply = null

  switch (capability) {
    case 'FACE_DETECT':
      title = '人脸检查'
      detail = '确认单人画面与构图；拍照 / 相册质检由本机 Python 服务输出人脸数量、清晰度与曝光结果。'
      break
    case 'MATTING':
      title = '人像抠图'
      if (ctx.matteState === 'service') {
        detail = '已使用本机抠图服务的透明人像。'
        statusLabel = '已完成'
        statusClass = 'tag tag--ink'
      } else if (ctx.matteState === 'loading') {
        detail = '正在等待本机抠图服务返回透明人像。'
        statusLabel = '处理中'
      } else {
        detail = '当前为近似抠图，可重新请求电脑本机抠图服务。'
        action = 'matte'
        valid = true
        statusLabel = '可重试'
        statusClass = 'tag tag--ink'
      }
      break
    case 'ID_PHOTO_SPEC': {
      const meta = SPEC_META[String(params.spec || '').toUpperCase()]
      const color = String(params.bgColor || '#438EDB').toUpperCase()
      title = '证件照规格'
      detail = (meta ? meta.label : String(params.spec || '未知规格')) + ' · 底色 ' + color
      statusLabel = '可跳转'
      statusClass = 'tag tag--ink'
      if (meta) {
        action = 'idphoto'
        valid = true
        apply = { specId: meta.specId, bgColor: color, specLabel: meta.label }
      } else {
        statusLabel = '规格不支持'
        statusClass = 'tag tag--tan'
      }
      break
    }
    case 'BLUR': {
      const radius = Number(params.radius)
      title = '背景虚化'
      if (Number.isFinite(radius) && radius >= 0 && radius <= 100) {
        detail = '背景虚化强度 ' + radius + '%，人像保持清晰。'
        action = 'blur'
        valid = true
        statusLabel = '本机可应用'
        statusClass = 'tag tag--ink'
        apply = { blur: Math.min(10, Math.max(0, radius / 10)) }
      } else {
        detail = '虚化参数无效，已跳过。'
        statusLabel = '参数无效'
      }
      break
    }
    case 'LUT_FILTER': {
      const preset = String(params.preset || '').toUpperCase()
      const meta = PRESET_META[preset]
      title = '风格包'
      if (meta) {
        detail = meta.label + ' · 本机滤镜与色彩风格。'
        action = 'theme'
        valid = true
        statusLabel = '本机可应用'
        statusClass = 'tag tag--ink'
        apply = { themeId: meta.themeId }
      } else {
        detail = '风格预设 ' + (preset || '未知') + ' 暂不支持。'
        statusLabel = '不支持'
      }
      break
    }
    case 'STICKER': {
      const sticker = resolveSticker(params.stickerId, ctx.stickerLib, ctx.fallbackStickers)
      title = '图像贴纸'
      if (sticker) {
        detail = (sticker.name || sticker.id) + ' · 添加到人像后方的贴纸层。'
        action = 'sticker'
        valid = true
        statusLabel = '本机可应用'
        statusClass = 'tag tag--ink'
        apply = { stickerId: sticker.id }
      } else {
        detail = '贴纸“' + (params.stickerId || '') + '”不在当前素材库。'
        statusLabel = '未找到'
        statusClass = 'tag tag--tan'
      }
      break
    }
    case 'DOODLE':
      title = '涂鸦'
      detail = '涂鸦工具当前版本未开放，已跳过。'
      statusLabel = '未开放'
      statusClass = 'tag tag--tan'
      break
    case 'SUPER_RES':
      title = '超分增强'
      if (cloud) {
        detail = '提升画质与细节（Qwen-Image-Edit），提交前需逐次确认上传 1 张照片。'
        action = 'cloud'
        valid = true
        statusLabel = '需授权云端生成'
        statusClass = 'tag tag--ink'
      } else {
        detail = '本机超分当前版本未开放。'
        statusLabel = '未开放'
        statusClass = 'tag tag--tan'
      }
      break
    case 'EXPORT_BUNDLE':
      title = '多份交付'
      detail = '导出成品后，可在结果页选择多规格裁切或六寸拼版。'
      statusLabel = '导出后可用'
      statusClass = 'tag'
      break
    case 'STYLE_TRANSFER':
      title = '生成式风格迁移'
      if (cloud) {
        detail = (STYLE_LABEL[String(params.style || '').toUpperCase()] || '指定风格') + ' · Qwen 云端生成，需逐次授权。'
        action = 'cloud'
        valid = true
        statusLabel = '需授权云端生成'
        statusClass = 'tag tag--ink'
      } else {
        detail = '生成式风格迁移仅在云端步骤可用。'
        statusLabel = '不可用'
        statusClass = 'tag tag--tan'
      }
      break
    case 'GEN_BACKGROUND':
      title = '生成式换背景'
      if (cloud) {
        detail = (SCENE_LABEL[String(params.scene || '').toUpperCase()] || '指定场景') + ' · Qwen 云端生成，需逐次授权。'
        action = 'cloud'
        valid = true
        statusLabel = '需授权云端生成'
        statusClass = 'tag tag--ink'
      } else {
        detail = '生成式换背景仅在云端步骤可用。'
        statusLabel = '不可用'
        statusClass = 'tag tag--tan'
      }
      break
    case 'IMAGE_EDIT':
      title = '智能编排 · 一键换衣 / 图像编辑'
      if (cloud) {
        detail = '智能编排：一键换衣、服饰改色、调整姿势动作或场景（如半身扩展为全身）· Qwen 云端生成，需逐次授权。'
        action = 'cloud'
        valid = true
        statusLabel = '需授权云端生成'
        statusClass = 'tag tag--ink'
      } else {
        detail = '云端图像编辑仅在云端步骤可用。'
        statusLabel = '不可用'
        statusClass = 'tag tag--tan'
      }
      break
    case 'TRY_ON':
      title = '虚拟试衣'
      if (cloud) {
        detail = (params.outfitId ? '服装 ' + params.outfitId : '指定服装') + ' · Qwen 云端生成，需逐次授权。'
        action = 'cloud'
        valid = true
        statusLabel = '需授权云端生成'
        statusClass = 'tag tag--ink'
      } else {
        detail = '虚拟试衣仅在云端步骤可用。'
        statusLabel = '不可用'
        statusClass = 'tag tag--tan'
      }
      break
    default:
      title = capability || '未知能力'
      detail = '未识别的能力，已忽略。'
      statusLabel = '不支持'
      statusClass = 'tag tag--tan'
  }

  if (cloud && action !== 'cloud') {
    action = 'none'
    valid = false
    statusLabel = '不支持'
    statusClass = 'tag tag--tan'
  }

  return {
    stepId: step.stepId || 's' + (index + 1),
    capability,
    execution,
    cloud,
    title,
    detail,
    action,
    valid,
    statusLabel,
    statusClass,
    params,
    apply
  }
}

function mapPlan(rawPlan, context) {
  const plan = rawPlan || {}
  const ctx = context || {}
  const source = String(plan.source || 'RULE').toUpperCase() === 'LLM' ? 'LLM' : 'RULE'
  const rawSteps = Array.isArray(plan.steps) ? plan.steps : []
  const steps = rawSteps.map((step, index) => mapStep(step, index, ctx))
  const needsClarification = !!plan.needsClarification
  const cloudSteps = needsClarification
    ? []
    : steps.filter((step) => step.cloud && step.action === 'cloud' && step.valid)
  const hasCloud = cloudSteps.length > 0
  const idStep = needsClarification
    ? null
    : steps.find((step) => step.action === 'idphoto' && step.valid && step.apply)
  const visualSteps = needsClarification
    ? []
    : steps.filter((step) => ['blur', 'theme', 'sticker'].indexOf(step.action) > -1 && step.valid)
  const matteStep = needsClarification
    ? null
    : steps.find((step) => step.action === 'matte' && step.valid)

  let actionKind = 'none'
  let actionLabel = '暂无可执行步骤'
  let canApply = false
  if (idStep) {
    actionKind = 'idphoto'
    actionLabel = '前往证件照工作台'
    canApply = true
  } else if (visualSteps.length) {
    actionKind = 'local'
    actionLabel = '应用本机步骤（' + visualSteps.length + '）'
    canApply = true
  } else if (matteStep) {
    actionKind = 'matte'
    actionLabel = '重试本机抠图'
    canApply = true
  } else if (hasCloud) {
    actionKind = 'cloud'
    actionLabel = '请在下方授权后云端生成'
  }

  const idPhoto = idStep && idStep.apply ? idStep.apply : null
  let cloudNotice = ''
  if (hasCloud) {
    cloudNotice = '该计划含 ' + cloudSteps.length + ' 项云端生成步骤（Qwen-Image-Edit）。需勾选本次授权后才能上行 1 张照片；任务结束立即删除原图，结果在私有存储保留 30 天。'
  }

  return {
    planNo: plan.planNo || '',
    source,
    sourceLabel: source === 'LLM' ? '大模型规划' : '规则模式',
    confidence: typeof plan.confidence === 'number' ? Math.round(plan.confidence * 100) : 0,
    explain: plan.explain || '已完成解析。',
    needsClarification,
    clarifyQuestion: plan.clarifyQuestion || '请再具体描述一下想要的效果。',
    needsUserConfirm: !!plan.needsUserConfirm || hasCloud,
    hasCloud,
    cloudCapability: cloudSteps.length ? cloudSteps[0].capability : '',
    cloudParamsJson: JSON.stringify(cloudSteps.map((step) => ({ capability: step.capability, params: step.params || {} }))),
    cloudNotice,
    steps,
    idPhoto,
    visualSteps,
    matteStep,
    actionKind,
    actionLabel,
    canApply
  }
}

module.exports = {
  mapPlan,
  resolveSticker,
  PRESET_META
}
