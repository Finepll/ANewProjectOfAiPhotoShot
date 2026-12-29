/**
 * JWT 本地过期检查：仅读取 exp 做提前判断，签名与权限仍由后端校验。
 */
function readPayload(token) {
  const parts = String(token || '').split('.')
  if (parts.length !== 3) return null
  try {
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/')
    const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4)
    const bytes = new Uint8Array(wx.base64ToArrayBuffer(padded))
    let json = ''
    for (let index = 0; index < bytes.length; index += 1) {
      json += String.fromCharCode(bytes[index])
    }
    return JSON.parse(json)
  } catch (error) {
    return null
  }
}

function isUsable(token) {
  const payload = readPayload(token)
  if (!payload || typeof payload.exp !== 'number') return false
  return payload.exp * 1000 > Date.now() + 5000
}

module.exports = {
  isUsable
}
