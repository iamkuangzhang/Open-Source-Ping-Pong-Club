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
  sessionRevision: 0,
  organizationRevision: 0,
  resolveOrganization: undefined as undefined | ((path: string) => Promise<string>),
  resolveMemberAccessPath: undefined as undefined | (() => Promise<string>),
  onTokenChange: undefined as undefined | ((accessToken: string, refreshToken: string) => void),
  onUnauthorized: undefined as undefined | (() => void)
}

let refreshInFlight: { revision: number; promise: Promise<void> } | undefined
function refreshSession(revision: number) {
  if (refreshInFlight?.revision !== revision) {
    const session = apiConfig.refreshToken
    const promise = request<{ accessToken: string; refreshToken: string }>(
      'POST', '/auth/refresh', { refreshToken: session }, false
    ).then(refreshed => {
      if (apiConfig.sessionRevision !== revision || apiConfig.refreshToken !== session) throw sessionChanged()
      apiConfig.accessToken = refreshed.accessToken
      apiConfig.refreshToken = refreshed.refreshToken
      apiConfig.onTokenChange?.(refreshed.accessToken, refreshed.refreshToken)
    }).catch(error => {
      if ((error as ApiError).statusCode === 401 && apiConfig.sessionRevision === revision &&
        apiConfig.refreshToken === session) apiConfig.onUnauthorized?.()
      throw error
    }).finally(() => {
      if (refreshInFlight?.promise === promise) refreshInFlight = undefined
    })
    refreshInFlight = { revision, promise }
  }
  return refreshInFlight.promise
}

function sessionChanged(): ApiError {
  return Object.assign(new Error('账号已切换，请重新操作'), { code: 'SESSION_CHANGED' })
}

async function recoverSession(revision: number, sentAccess: string) {
  if (apiConfig.sessionRevision !== revision) throw sessionChanged()
  if (apiConfig.accessToken && apiConfig.accessToken !== sentAccess) return
  await refreshSession(revision)
  if (apiConfig.sessionRevision !== revision) throw sessionChanged()
}

function platformPath(path: string) {
  const route = path.split('?')[0]
  return /^\/(auth|organizations)(\/|$)/.test(route) || [
    '/users/me', '/users/me/with-avatar', '/users/me/login-contacts', '/users/me/login-contacts/code',
    '/membership/me/access', '/membership/me'
  ].includes(route) || /^\/membership\/applications(\/|$)/.test(route)
}

async function organizationHeader(path: string) {
  if (platformPath(path)) return {}
  if (!apiConfig.accessToken) throw Object.assign(new Error('请先登录'), { statusCode: 401, code: 'AUTH_TOKEN_EXPIRED' })
  const scope = await apiConfig.resolveOrganization?.(path.split('?')[0])
  if (!scope) throw Object.assign(new Error('请先进入组织'), { statusCode: 403, code: 'ORGANIZATION_ACCESS_REQUIRED' })
  return { 'X-Organization-Id': scope }
}

async function request<T>(method: UniApp.RequestOptions['method'], path: string, body?: unknown, retry = true): Promise<T> {
  const initialRevision = apiConfig.sessionRevision
  const scopedHeader = await organizationHeader(path)
  if (initialRevision !== apiConfig.sessionRevision) throw sessionChanged()
  const session = apiConfig.accessToken
  const revision = apiConfig.sessionRevision
  const scopeRevision = apiConfig.organizationRevision
  return new Promise((resolve, reject) => {
    uni.request({
      url: `${apiConfig.baseUrl}${path}`,
      method,
      data: body as Record<string, unknown>,
      header: {
        'Content-Type': 'application/json',
        ...scopedHeader,
        ...(apiConfig.accessToken ? { Authorization: `Bearer ${apiConfig.accessToken}` } : {})
      },
      success: async (response) => {
        const payload = response.data as ApiResponse<T>
        if ((!path.startsWith('/auth/') && session && apiConfig.sessionRevision !== revision)
          || (!platformPath(path) && apiConfig.organizationRevision !== scopeRevision)) {
          reject(sessionChanged())
          return
        }
        if (response.statusCode === 401 && retry && !path.startsWith('/auth/') && session && apiConfig.refreshToken) {
          try {
            await recoverSession(revision, session)
            if (!platformPath(path) && apiConfig.organizationRevision !== scopeRevision) throw sessionChanged()
            resolve(request<T>(method, path, body, false))
            return
          } catch (error) {
            // Surface temporary refresh failures without logging out.
            reject(error)
            return
          }
        }
        if (response.statusCode === 401 && !path.startsWith('/auth/') && session && apiConfig.accessToken === session) {
          apiConfig.onUnauthorized?.()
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

async function download(path: string, retry = true): Promise<string> {
  const initialRevision = apiConfig.sessionRevision
  const scopedHeader = await organizationHeader(path)
  if (initialRevision !== apiConfig.sessionRevision) throw sessionChanged()
  const session = apiConfig.accessToken
  const revision = apiConfig.sessionRevision
  const scopeRevision = apiConfig.organizationRevision
  return new Promise((resolve, reject) => uni.downloadFile({
    url: `${apiConfig.baseUrl}${path}`,
    header: { ...scopedHeader, ...(session ? { Authorization: `Bearer ${session}` } : {}) },
    success: async result => {
      if (apiConfig.sessionRevision !== revision || apiConfig.organizationRevision !== scopeRevision) return reject(sessionChanged())
      if (result.statusCode === 200 && result.tempFilePath) return resolve(result.tempFilePath)
      if (result.statusCode === 401 && retry && session && apiConfig.refreshToken) {
        try {
          await recoverSession(revision, session)
          if (apiConfig.organizationRevision !== scopeRevision) throw sessionChanged()
          return resolve(download(path, false))
        } catch (error) { return reject(error) }
      }
      reject(Object.assign(new Error('文件下载失败'), { statusCode: result.statusCode }))
    },
    fail: () => reject(new Error('文件下载失败'))
  }))
}

async function uploadImageFile<T>(path: string, filePath: string, formData?: Record<string, string>, retry = true): Promise<T> {
  const initialRevision = apiConfig.sessionRevision
  const scopedHeader = await organizationHeader(path)
  if (initialRevision !== apiConfig.sessionRevision) throw sessionChanged()
  const session = apiConfig.accessToken
  const revision = apiConfig.sessionRevision
  const scopeRevision = apiConfig.organizationRevision
  return new Promise((resolve, reject) => uni.uploadFile({
    url: `${apiConfig.baseUrl}${path}`,
    filePath,
    name: 'file',
    formData,
    header: { ...scopedHeader, ...(session ? { Authorization: `Bearer ${session}` } : {}) },
    success: async response => {
      if (apiConfig.sessionRevision !== revision || (!platformPath(path) && apiConfig.organizationRevision !== scopeRevision)) return reject(sessionChanged())
      if (response.statusCode === 401 && retry && session && apiConfig.refreshToken) {
        try {
          await recoverSession(revision, session)
          if (!platformPath(path) && apiConfig.organizationRevision !== scopeRevision) throw sessionChanged()
          return resolve(uploadImageFile<T>(path, filePath, formData, false))
        } catch (error) { return reject(error) }
      }
      let payload: ApiResponse<T> | undefined
      try { payload = JSON.parse(response.data) } catch { /* A proxy may return a non-JSON error body. */ }
      if (response.statusCode < 300 && payload?.success && payload.data != null) return resolve(payload.data)
      const error = new Error(payload?.message || '图片未上传，请检查图片大小或网络') as ApiError
      error.statusCode = response.statusCode
      error.code = payload?.code
      reject(error)
    },
    fail: () => reject(new Error('图片上传失败，请检查网络'))
  }))
}

export async function scopedMedia(value: string) {
  return /^\/public\/(market-images|avatars)\//.test(value) ? download(value) : value
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, body),
  delete: <T>(path: string) => request<T>('DELETE', path),
  download,
  uploadImage: (filePath: string) => uploadImageFile<{ id: string }>('/files/images', filePath),
  uploadProfileAvatar: <T>(filePath: string, fields: Record<string, string>) => uploadImageFile<T>('/users/me/with-avatar', filePath, fields)
}
