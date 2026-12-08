import { api, type ApiError } from './api'
import type { MembershipApplication } from '../stores/app'

export type RoleCode = 'MEMBER' | 'VICE_MINISTER' | 'MINISTER' | 'VICE_PRESIDENT' | 'PRESIDENT' | 'ADVISOR'
export type RoleOption = { code: RoleCode; name: string; assignable: boolean }
export type Member = { userId: string; memberNumber: string; displayName: string; nickname: string; roles: RoleCode[]; status?: string; canEditRole: boolean }
type MemberPage = { items: Member[]; page: number; hasMore: boolean; canManageRoles: boolean; canRestoreMembers: boolean }
type RoleEditor = { roles: RoleCode[]; assignableRoles: RoleCode[] }
export type ApplicationDetail = {
  id: string
  realName: string
  studentNumber: string
  college: string
  major: string
  grade: string
  phone: string
  reason?: string
  status: string
  reviewComment?: string
  duplicateStudentNumber?: boolean
}

export const roleName: Record<RoleCode, string> = {
  MEMBER: '普通成员', VICE_MINISTER: '副部长', MINISTER: '部长',
  VICE_PRESIDENT: '副会长', PRESIDENT: '会长', ADVISOR: '指导老师'
}

const jobOrder: RoleCode[] = ['ADVISOR', 'PRESIDENT', 'VICE_PRESIDENT', 'MINISTER', 'VICE_MINISTER']
export function jobNames(roles: string[] = []) {
  return jobOrder.filter(role => roles.includes(role)).map(role => roleName[role])
}

export function adminError(error: unknown, fallback: string) {
  const info = error as ApiError
  if (info.statusCode === 401) return '登录已失效，请重新登录'
  if (info.statusCode === 403) return '当前账号没有该操作权限'
  if (info.statusCode === 404) return '记录已不可用，请刷新列表'
  if (info.statusCode === 409) return '记录已被更新，请刷新后再操作'
  if (info.statusCode === 400) return '请检查填写的内容后再提交'
  return fallback
}

export const memberAdmin = {
  applications: () => api.get<MembershipApplication[]>('/admin/membership/applications'),
  applicationHistory: (status: 'APPROVED' | 'REJECTED') =>
    api.get<MembershipApplication[]>(`/admin/membership/applications/history?status=${status}`),
  withdrawApplication: (id: string) => api.post<MembershipApplication>(`/membership/applications/${id}/withdraw`),
  application: (id: string) => api.get<ApplicationDetail>(`/admin/membership/applications/${id}`),
  review: (id: string, approve: boolean, comment: string) =>
    api.post<void>(`/admin/membership/applications/${id}/${approve ? 'approve' : 'reject'}`, { comment }),
  members: (query: string, page: number, inactive = false) =>
    api.get<MemberPage>(`/admin/members?query=${encodeURIComponent(query)}&page=${page}&inactive=${inactive}`),
  catalog: () => api.get<RoleOption[]>('/organization/roles'),
  roles: (id: string) => api.get<RoleCode[]>(`/members/${id}/roles`),
  roleOptions: (id: string) => api.get<RoleEditor>(`/admin/members/${id}/role-options`),
  updateRoles: (id: string, roles: RoleCode[], expectedRoles: RoleCode[], reason: string) =>
    api.put<RoleCode[]>(`/admin/members/${id}/roles`, { roles, expectedRoles, reason }),
  remove: (id: string, reason: string) => api.post<void>(`/admin/members/${id}/remove`, { reason }),
  restore: (id: string, reason: string) => api.post<void>(`/admin/members/${id}/restore`, { reason })
}
