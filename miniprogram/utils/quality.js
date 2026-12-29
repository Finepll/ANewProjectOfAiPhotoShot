const api = require('./request')

function buildError(code, message) {
  const error = new Error(message)
  error.code = code
  return error
}

function parseBody(raw) {
  if (raw && typeof raw === 'object') return raw
  if (typeof raw !== 'string') return null
  try {
    return JSON.parse(raw)
  } catch (e) {
    return null
  }
}

/**
 * 将当前照片发给本机视觉代理做真实质检。
 * 只返回人数、清晰度与曝光指标，不写入本地存储、数据库或 OSS。
 */
function requestQuality(sourcePath) {
  if (!sourcePath) return Promise.reject(buildError(10001, '缺少照片'))
  const token = api.getToken()
  if (!token) return Promise.reject(buildError(20001, '登录后可启用本机照片质检'))
  const url = api.getApiBase() + '/ai/quality'

  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url,
      filePath: sourcePath,
      name: 'file',
      header: { Authorization: 'Bearer ' + token },
      timeout: 20000,
      success: (res) => {
        const body = parseBody(res.data)
        if (res.statusCode === 401) {
          api.clearToken()
          reject(buildError(20001, '登录态已失效，请重新登录'))
          return
        }
        if (!body || typeof body.code === 'undefined') {
          reject(buildError(-1, '质检服务返回格式异常'))
          return
        }
        if (body.code === 20001 || body.code === 20002) {
          api.clearToken()
          reject(buildError(body.code, body.message || '登录态已失效'))
          return
        }
        const data = body.data
        if (body.code !== 0 || !data || typeof data.faceCount !== 'number') {
          reject(buildError(body.code || -1, body.message || '照片质检失败'))
          return
        }
        resolve({
          faceCount: data.faceCount,
          multiFace: !!data.multiFace,
          blurScore: Number(data.blurScore) || 0,
          sharpness: data.sharpness || 'blurry',
          brightness: Number(data.brightness) || 0,
          exposure: data.exposure || 'dark',
          frontal: data.frontal !== false,
          pose: data.pose || 'frontal',
          yaw: Number(data.yaw) || 0,
          roll: Number(data.roll) || 0,
          pitch: Number(data.pitch) || 0,
          passed: !!data.passed,
          issues: Array.isArray(data.issues) ? data.issues : [],
          width: Number(data.width) || 0,
          height: Number(data.height) || 0
        })
      },
      fail: (err) => {
        reject(buildError(-1, (err && err.errMsg) || '本机质检服务不可达'))
      }
    })
  })
}

function describeError(error) {
  const code = error && error.code
  const message = (error && error.message) || ''
  if (code === 20001 || code === 20002) return '登录态已失效，请重新登录后再质检。'
  if (code === 60020) return '本机质检服务未启动或不可达，请确认电脑端服务已运行。'
  if (code === 60022) return '本机质检服务正忙，请稍后重试。'
  if (code === 60023) return '本机质检服务响应超时，请稍后重试。'
  if (code === 60021) return '本机质检服务未能完成检测，请稍后重试。'
  if (code === 60001) return message || '照片格式或大小不符合要求。'
  if (message.indexOf('url not in domain list') > -1) {
    return '请求域名未放行：开发者工具请勾选“不校验合法域名”，真机请配置局域网地址。'
  }
  return '本机质检服务暂不可用，请确认电脑端服务已启动。'
}

module.exports = {
  requestQuality,
  describeError
}
