import axios from 'axios'

/**
 * 统一请求封装
 * 约定（与后端 ApiResult 对齐）：HTTP 状态只表达链路是否通，业务结果看 body.code，0 = 成功。
 *  - 成功：直接返回 body.data，页面不用再层层解包；
 *  - 业务失败：抛出带 code 的 Error，页面按需提示；
 *  - 令牌失效（body.code 20001/20002 或 HTTP 401）：清理登录态并回登录页。
 */

export const TOKEN_KEY = 'ap_admin_token'
export const INFO_KEY = 'ap_admin_info'

const service = axios.create({
  baseURL: '/api', // 开发环境由 vite 代理转发到后端 3000（见 vite.config.js）
  timeout: 15000
})

function toLogin() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(INFO_KEY)
  if (!window.location.pathname.startsWith('/login')) {
    window.location.href = '/login'
  }
}

service.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

service.interceptors.response.use(
  (res) => {
    const body = res.data
    // 非统一响应体（例如静态资源）原样返回
    if (!body || typeof body.code === 'undefined') {
      return body
    }
    if (body.code === 0) {
      return body.data
    }
    if (body.code === 20001 || body.code === 20002) {
      toLogin()
    }
    const error = new Error(body.message || '请求失败，请稍后重试')
    error.code = body.code
    throw error
  },
  (err) => {
    const status = err.response?.status
    const body = err.response?.data
    if (status === 401) {
      toLogin()
    }
    const message = body?.message || (status === 401 ? '登录态已失效，请重新登录' : '网络异常，请稍后重试')
    const error = new Error(message)
    error.code = body?.code ?? status
    return Promise.reject(error)
  }
)

export default service
