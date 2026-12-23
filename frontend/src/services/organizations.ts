import { api, type ApiError } from './api'

export const organizationKinds = { CLUB: '俱乐部', SCHOOL: '学校', COMPANY: '公司', OTHER: '其他' } as const
export const organizationRoles = { PRESIDENT: '会长', ADMIN: '管理员', MEMBER: '成员' } as const

export type OrgProfile = {
  name: string
  kind: keyof typeof organizationKinds
  region: string
  description: string
}
export type Organization = OrgProfile & {
  id: string
  legacy: boolean
  legacy_member: boolean
  role?: keyof typeof organizationRoles
  application_status?: 'PENDING' | 'REJECTED' | 'APPROVED' | 'CANCELLED'
  my_application_id?: string | null
  my_application_real_name?: string | null
  my_application_reason?: string | null
}
export type OrgMember = { user_id: string; nickname: string; role: keyof typeof organizationRoles }
export type OrgProvince = { name: string; cities: string[] }
export type OrgApplication = { id: string; nickname: string; real_name?: string | null; reason: string; created_at: string }
export type OrgTransfer = { to_user_id: string; recipient_nickname: string }

export const organizationStatus = (org: Organization) => org.legacy_member ? '已加入 · 原有组织'
  : org.role ? organizationRoles[org.role]
  : org.application_status === 'PENDING' ? '审核中'
  : org.application_status === 'REJECTED' ? '未通过'
  : org.application_status === 'CANCELLED' ? '已撤回' : org.legacy ? '原有组织' : ''

export const orgPath = (id?: string) => id ? '/organizations/' + encodeURIComponent(id) : '/organizations'
export const orgApi = {
  mine: () => api.get<Organization[]>(orgPath() + '/mine'),
  regions: () => api.get<OrgProvince[]>(orgPath() + '/regions'),
  search: (q: string, page: number) => api.get<{ items: Organization[]; hasMore: boolean }>(orgPath() + '?q=' + encodeURIComponent(q) + '&page=' + page),
  detail: (id: string) => api.get<Organization>(orgPath(id)),
  members: (id: string) => api.get<OrgMember[]>(orgPath(id) + '/members'),
  applications: (id: string) => api.get<OrgApplication[]>(orgPath(id) + '/applications'),
  transfer: (id: string) => api.get<OrgTransfer | null>(orgPath(id) + '/transfer')
}
export function orgError(error: unknown) {
  const result = error as ApiError
  return result?.statusCode === 401 ? '登录已失效，请重新登录。'
    : result?.statusCode && result.statusCode < 500 ? result.message : '暂时没能完成，请检查网络后重试。'
}
