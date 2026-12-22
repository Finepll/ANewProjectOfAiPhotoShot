const api = require('./request')
const TEMP_PREFIX = 'matte_'
const activePaths = {}
let staleCleaned = false

function buildError(code, message) {
  const error = new Error(message)
  error.code = code
  return error
}

function unlinkQuietly(filePath) {
  if (!filePath || typeof wx === 'undefined' || !wx.getFileSystemManager) return
  try {
    wx.getFileSystemManager().unlink({
      filePath,
      fail: () => {}
    })
  } catch (e) {
    /* 临时文件已不存在时无需处理 */
  }
}

/** 清理上次异常退出遗留的抠图临时文件，不碰当前会话仍在使用的文件 */
function cleanupStale() {
  if (staleCleaned) return
  staleCleaned = true
  try {
    if (!wx.env || !wx.env.USER_DATA_PATH || !wx.getFileSystemManager) return
    const fs = wx.getFileSystemManager()
    const files = fs.readdirSync(wx.env.USER_DATA_PATH) || []
    files.forEach((name) => {
      if (typeof name !== 'string' || name.indexOf(TEMP_PREFIX) !== 0) return
      const filePath = wx.env.USER_DATA_PATH + '/' + name
      if (!activePaths[filePath]) unlinkQuietly(filePath)
    })
  } catch (e) {
    /* 目录不可读时跳过预清理，不影响本次抠图 */
  }
}

function writeBase64Png(base64) {
  return new Promise((resolve, reject) => {
    try {
      if (!wx.env || !wx.env.USER_DATA_PATH) {
        reject(buildError(-1, '当前环境不支持临时文件'))
        return
      }
      cleanupStale()
      const filePath =
        wx.env.USER_DATA_PATH +
        '/' +
        TEMP_PREFIX +
        Date.now() +
        '_' +
        Math.random().toString(36).slice(2, 8) +
        '.png'
      wx.getFileSystemManager().writeFile({
        filePath,
        data: base64,
        encoding: 'base64',
        success: () => {
          activePaths[filePath] = true
          resolve(filePath)
        },
        fail: () => reject(buildError(-1, '抠图结果写入临时文件失败'))
      })
    } catch (e) {
      reject(buildError(-1, '抠图结果写入临时文件失败'))
    }
  })
}

/**
 * 将当前照片发给本机抠图代理，返回本会话临时透明 PNG 路径。
 * 不写入本地存储缓存、不写业务数据库；页面对应释放临时文件。
 */
function requestMatte(sourcePath) {
  if (!sourcePath) return Promise.reject(buildError(10001, '缺少照片'))
  const token = api.getToken()
  if (!token) return Promise.reject(buildError(20001, '登录后可启用真实抠图'))
  const url = api.getApiBase() + '/ai/matte'

  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url,
      filePath: sourcePath,
      name: 'file',
      header: { Authorization: 'Bearer ' + token },
      timeout: 35000,
      success: (res) => {
        let body = res.data
        if (typeof body === 'string') {
          try {
            body = JSON.parse(body)
          } catch (e) {
            body = null
          }
        }
        if (res.statusCode === 401) {
          api.clearToken()
          reject(buildError(20001, '登录态已失效，请重新登录'))
          return
        }
        if (!body || typeof body.code === 'undefined') {
          reject(buildError(-1, '抠图服务返回格式异常'))
          return
        }
        if (body.code === 20001 || body.code === 20002) {
          api.clearToken()
          reject(buildError(body.code, body.message || '登录态已失效'))
          return
        }
        if (body.code !== 0 || !body.data || !body.data.imageBase64) {
          reject(buildError(body.code || -1, body.message || '抠图失败'))
          return
        }
        if (body.data.mimeType && body.data.mimeType !== 'image/png') {
          reject(buildError(60011, '抠图结果格式异常'))
          return
        }
        writeBase64Png(body.data.imageBase64)
          .then((cutoutPath) => {
            resolve({
              cutoutPath,
              width: body.data.width || 0,
              height: body.data.height || 0,
              engine: body.data.engine || 'u2net_human_seg',
              bytes: body.data.bytes || 0
            })
          })
          .catch(reject)
      },
      fail: (err) => {
        reject(buildError(-1, (err && err.errMsg) || '本机抠图服务不可达'))
      }
    })
  })
}

function describeError(error) {
  const code = error && error.code
  if (code === 20001 || code === 20002) return '登录后可启用真实抠图，当前已回退为近似抠图。'
  if (code === 60012) return '本机抠图服务正忙，已回退为近似抠图。'
  if (code === 60013) return '本机抠图服务响应超时，已回退为近似抠图。'
  if (code === 60010) return '本机抠图服务未启动或不可达，已回退为近似抠图。'
  if (code === 60011) return '本机抠图服务处理失败，已回退为近似抠图。'
  return '本机抠图服务暂不可用，已回退为近似抠图。'
}

function release(filePath) {
  if (!filePath) return
  delete activePaths[filePath]
  unlinkQuietly(filePath)
}

module.exports = {
  requestMatte,
  describeError,
  release
}
