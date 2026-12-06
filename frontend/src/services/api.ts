type ApiResponse<T> = {
  success: boolean
  code: string
  message: string
  data: T
}

export type ApiError = Error & { code?: string; statusCode?: number }

let defaultBaseUrl = 'http://127.0.0.1:8080/api/v1'
// #ifdef H5
defaultBaseUrl = '/api/v1'
// #endif

export const apiConfig = {
  baseUrl: (import.meta.env.VITE_API_BASE_URL as string | undefined) || defaultBaseUrl,
  accessToken: '',
  refreshToken: '',
  onTokenChange: undefined as undefined | ((accessToken: string, refreshToken: string) => void),
  onUnauthorized: undefined as undefined | (() => void)
}

type TokenPair = { accessToken: string; refreshToken: string; expiresIn: number }

let refreshPromise: Promise<TokenPair> | null = null

/** 同一时刻只允许一个刷新请求，避免并发请求轮换作废彼此的 refresh token。 */
function refreshTokens(): Promise<TokenPair> {
  if (!refreshPromise) {
    refreshPromise = request<TokenPair>(
      'POST',
      '/auth/refresh',
      { refreshToken: apiConfig.refreshToken },
      false
    ).then(tokens => {
      apiConfig.accessToken = tokens.accessToken
      apiConfig.refreshToken = tokens.refreshToken
      apiConfig.onTokenChange?.(tokens.accessToken, tokens.refreshToken)
      return tokens
    }).finally(() => {
      refreshPromise = null
    })
  }
  return refreshPromise
}

function request<T>(method: UniApp.RequestOptions['method'], path: string, body?: unknown, retry = true): Promise<T> {
  return new Promise((resolve, reject) => {
    const requestToken = apiConfig.accessToken
    uni.request({
      url: `${apiConfig.baseUrl}${path}`,
      method,
      data: body as Record<string, unknown>,
      header: {
        'Content-Type': 'application/json',
        ...(requestToken ? { Authorization: `Bearer ${requestToken}` } : {})
      },
      success: async (response) => {
        const payload = response.data as ApiResponse<T>
        if (response.statusCode === 401 && retry && requestToken && apiConfig.refreshToken) {
          // 其他请求已经完成刷新时，直接使用新令牌重试，不再消费 refresh token。
          if (requestToken === apiConfig.accessToken) {
            try {
              await refreshTokens()
            } catch (refreshError) {
              const error = refreshError as ApiError
              // 仅服务端明确拒绝刷新令牌时退出；网络故障不应清空登录状态。
              if (error.statusCode === 401 || error.statusCode === 403) apiConfig.onUnauthorized?.()
              reject(refreshError)
              return
            }
          }
          resolve(request<T>(method, path, body, false))
          return
        }
        if (response.statusCode && response.statusCode >= 200 && response.statusCode < 300 && payload?.success) {
          resolve(payload.data)
          return
        }
        const error = new Error(payload?.message || `HTTP ${response.statusCode}`) as ApiError
        error.code = payload?.code
        error.statusCode = response.statusCode
        reject(error)
      },
      fail: (failure) => {
        const error = new Error(failure.errMsg || '网络请求失败') as ApiError
        error.code = 'NETWORK_ERROR'
        reject(error)
      }
    })
  })
}

export function apiAsset(url?: string) {
  const value = (url || '').trim()
  if (!value || !value.startsWith('/api/') || !/^https?:\/\//.test(apiConfig.baseUrl)) return value
  return apiConfig.baseUrl.replace(/\/api\/v1\/?$/, '') + value
}

function upload<T>(path: string, filePath: string): Promise<T> {
  return new Promise((resolve, reject) => {
    uni.uploadFile({
      url: `${apiConfig.baseUrl}${path}`,
      filePath,
      name: 'file',
      header: apiConfig.accessToken ? { Authorization: `Bearer ${apiConfig.accessToken}` } : {},
      success: response => {
        let payload: ApiResponse<T> | undefined
        try {
          payload = JSON.parse(response.data) as ApiResponse<T>
        } catch {
          payload = undefined
        }
        if (response.statusCode >= 200 && response.statusCode < 300 && payload?.success) {
          resolve(payload.data)
          return
        }
        const error = new Error(payload?.message || `HTTP ${response.statusCode}`) as ApiError
        error.code = payload?.code
        error.statusCode = response.statusCode
        reject(error)
      },
      fail: failure => {
        const error = new Error(failure.errMsg || '图片上传失败') as ApiError
        error.code = 'NETWORK_ERROR'
        reject(error)
      }
    })
  })
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, body),
  delete: <T>(path: string) => request<T>('DELETE', path),
  upload
}
