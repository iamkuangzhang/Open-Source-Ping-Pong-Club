import { defineStore } from 'pinia'
import { api, apiConfig, type ApiError } from '../services/api'
import { notifyRefresh } from '../utils/live-refresh'

export type User = {
  id: string
  account: string
  status: string
  nickname: string
  realName?: string
  avatarUrl?: string
  college?: string
  major?: string
  grade?: string
  bio?: string
}

export type Competition = {
  id: string
  title: string
  description?: string
  competition_type?: 'DAILY' | 'EXAM' | 'RATED'
  type?: 'DAILY' | 'EXAM' | 'RATED'
  format?: 'SINGLE_ELIMINATION' | 'ROUND_ROBIN'
  status: string
  location?: string
  registration_end?: string
  registration_start?: string
  start_time?: string
  created_at?: string
  max_participants?: number
  best_of?: number
}

export type CompetitionEntry = {
  id: string
  user_id: string
  status: string
  nickname?: string
  real_name?: string
  seed_number?: number
  registered_at?: string
  approved_at?: string
}

export type ArrangePreviewMatch = {
  round: number
  match: number
  playerA?: string | null
  playerB?: string | null
  bye?: boolean
  nextMatch?: number | null
}

export type ArrangePreview = {
  format: string
  seed: number
  participantCount: number
  matches: ArrangePreviewMatch[]
}

export type ArrangeResult = {
  expected: number
  actual: number
  consistent: boolean
  mismatches: number
}

function arrangementKey(round: number, match: number | undefined, playerA?: string | null, playerB?: string | null): string {
  return `${round}|${match ?? ''}|${playerA ?? '-'}|${playerB ?? '-'}`
}

export type AppNotification = {
  id: string
  title: string
  content: string
  read_at?: string
  created_at?: string
  notification_type?: string
}

export type Match = {
  id: string
  round_number: number
  match_number: number
  group_id?: string
  status: 'PENDING' | 'READY' | 'PLAYING' | 'COMPLETED'
  player_a_user_id?: string
  player_b_user_id?: string
  winner_user_id?: string
  result_type?: string
  player_a_games?: number
  player_b_games?: number
  best_of: number
  version: number
}

export type RatingAccount = {
  user_id: string
  current_rating: number
  highest_rating: number
  rated_matches: number
  wins: number
  losses: number
}

export type RatingLedger = {
  id: string
  reason: string
  before_rating?: number
  after_rating?: number
  delta?: number
  rating_before?: number
  rating_after?: number
  rating_delta?: number
  created_at: string
}

export type Post = {
  id: string
  title: string
  content: string
  status?: string
  visibility?: string
  participant_count?: number
  max_participants?: number
  created_at?: string
  event_time?: string
  location?: string
  contact?: string
  price?: string
  min_rating?: number
  max_rating?: number
  author_user_id?: string
  joined?: number | boolean
  image_url?: string
}

export type MembershipApplication = {
  id: string
  status: string
  realName?: string
  real_name?: string
  nickname?: string
  account?: string
}

export type ForumPost = {
  id: string
  author_user_id?: string
  category?: string
  title: string
  content: string
  status?: 'PUBLISHED' | 'HIDDEN' | 'DELETED'
  created_at?: string
  updated_at?: string
}

export type ForumComment = {
  id: string
  post_id: string
  author_user_id: string
  content: string
  created_at?: string
}

export type ForumReportStatus = 'PENDING' | 'HIDDEN' | 'DISMISSED'

export type ForumReport = {
  id: string
  post_id: string
  reporter_user_id?: string
  reason: string
  status: ForumReportStatus
  created_at?: string
  reviewed_by?: string
  reviewed_at?: string
  review_note?: string
  appeal_status?: 'NONE' | 'PENDING' | 'APPROVED' | 'REJECTED'
  appeal_reason?: string
  appealed_at?: string
  appeal_review_note?: string
  appeal_reviewed_at?: string
  post_title?: string
  post_content?: string
  post_status?: string
}

export type PageResult<T> = {
  items: T[]
  page: number
  size: number
  total: number
  pages: number
}

const COMMENT_PAGE_SIZE = 20
const FORUM_PAGE_SIZE = 20

export type SectionStatus = 'idle' | 'loading' | 'success' | 'empty' | 'error'

function messageOf(error: unknown) {
  const apiError = error as ApiError
  const businessMessages: Record<string, string> = {
    COMPETITION_ALREADY_REGISTERED: '你已经报名该赛事，无需重复提交',
    COMPETITION_FULL: '已通过人数已达赛事人数上限，无法再通过新的报名',
    COMPETITION_REGISTRATION_CLOSED: '当前不在报名时间内，报名入口已关闭',
    ENTRY_NOT_FOUND: '未找到你的报名记录，可能已被赛事方移除',
    COMPETITION_INSUFFICIENT_PARTICIPANTS: '已通过审核的选手不足两人，暂时无法关闭报名',
    PLAY_ALREADY_JOINED: '你已经加入该约球',
    PLAY_POST_FULL: '当前约球名额已满，请看看其他约球',
    PLAY_POST_RATING_RANGE_INVALID: '最低积分不能高于最高积分，请检查水平范围',
    AVATAR_TYPE_NOT_SUPPORTED: '头像仅支持 JPG、PNG 或 WebP 图片',
    AVATAR_TOO_LARGE: '头像文件不能超过 2MB',
    IMAGE_TYPE_NOT_SUPPORTED: '图片仅支持 JPG、PNG 或 WebP 格式',
    IMAGE_TOO_LARGE: '图片不能超过 2MB',
    NETWORK_ERROR: '网络连接失败，请检查网络后重试'
  }
  if (apiError.code && businessMessages[apiError.code]) return businessMessages[apiError.code]
  if (apiError.statusCode === 401) return '登录状态已过期，请重新登录'
  if (apiError.statusCode === 403) return '当前账号没有执行该操作的权限'
  if (apiError.statusCode === 409) return '当前状态已发生变化，请刷新后重试'
  if (apiError.statusCode === 422) return '提交内容不符合业务规则，请检查后重试'
  if (apiError.statusCode && apiError.statusCode >= 500) return '服务暂时不可用，请稍后重试'
  return '暂时无法完成操作，请稍后重试'
}

function forumMessageOf(error: unknown) {
  const apiError = error as ApiError
  if (apiError.code === 'FORUM_REPORT_DUPLICATE') return '你已经举报过该帖子，处理结果会显示在这里'
  if (apiError.code === 'FORUM_REPORT_ALREADY_REVIEWED') return '该举报已被处理，请刷新列表'
  if (apiError.code === 'FORUM_REPORT_NOT_REVIEWED') return '该举报尚未处理完成，暂不能申诉'
  if (apiError.code === 'FORUM_APPEAL_DUPLICATE') return '该举报已提交申诉，请等待处理结果'
  if (apiError.code === 'FORUM_APPEAL_NOT_PENDING') return '该申诉已处理'
  if (apiError.code === 'FORUM_POST_NOT_FOUND') return '帖子已被隐藏或删除'
  if (apiError.code === 'FORUM_COMMENT_NOT_FOUND') return '该评论已不存在'
  return messageOf(error)
}

function readSession(name: string): string {
  // #ifdef H5
  try {
    return sessionStorage.getItem(name) || ''
  } catch {
    return ''
  }
  // #endif
  // #ifndef H5
  try {
    return String(uni.getStorageSync(name) || '')
  } catch {
    return ''
  }
  // #endif
}

function writeSession(name: string, value: string) {
  // #ifdef H5
  try {
    sessionStorage.setItem(name, value)
  } catch {
    // 隐私模式下 sessionStorage 不可用时保持内存态登录。
  }
  // #endif
  // #ifndef H5
  uni.setStorageSync(name, value)
  // #endif
}

function removeSession(name: string) {
  // #ifdef H5
  try {
    sessionStorage.removeItem(name)
  } catch {
    // 隐私模式下 sessionStorage 不可用时仅清除内存态。
  }
  // #endif
  // #ifndef H5
  uni.removeStorageSync(name)
  // #endif
}

function loadToken(name: string) {
  return readSession(name)
}

function loadStringList(name: string) {
  try {
    const value = uni.getStorageSync(name)
    return Array.isArray(value) ? value.map(String) : []
  } catch {
    return []
  }
}

function nowIso(offsetMs = 0) {
  return new Date(Date.now() + offsetMs).toISOString()
}

function compactUser(id?: string) {
  return id ? id.slice(0, 8) : '待定'
}

export const useAppStore = defineStore('app', {
  state: () => ({
    accessToken: loadToken('accessToken'),
    refreshToken: loadToken('refreshToken'),
    me: null as User | null,
    rating: null as RatingAccount | null,
    ratingHistory: [] as RatingLedger[],
    application: null as MembershipApplication | null,
    adminApplications: [] as MembershipApplication[],
    competitions: [] as Competition[],
    joinedCompetitionIds: loadStringList('joinedCompetitionIds'),
    selectedCompetitionId: '',
    selectedCompetition: null as Competition | null,
    entries: [] as CompetitionEntry[],
    myEntry: null as CompetitionEntry | null,
    schedule: [] as Match[],
    leaderboard: [] as RatingAccount[],
    announcements: [] as Post[],
    playPosts: [] as Post[],
    marketPosts: [] as Post[],
    notifications: [] as AppNotification[],
    qr: null as { token: string; expiresIn: number } | null,
    adminAccess: false,
    arrangePreview: null as ArrangePreview | null,
    arrangePreviewStatus: 'idle' as SectionStatus,
    arrangeSeed: 0,
    arrangeResult: null as ArrangeResult | null,
    entriesStatus: 'idle' as SectionStatus,
    notificationsStatus: 'idle' as SectionStatus,
    forumPosts: [] as ForumPost[],
    forumPostsPage: 1,
    forumPostsPages: 1,
    forumPost: null as ForumPost | null,
    forumPostStatus: 'idle' as SectionStatus,
    forumComments: [] as ForumComment[],
    forumCommentsPage: 1,
    forumCommentsPages: 1,
    forumCommentsTotal: 0,
    forumCommentsStatus: 'idle' as SectionStatus,
    forumCommentSubmitting: false,
    forumReport: null as ForumReport | null,
    forumReports: [] as ForumReport[],
    forumReportsFilter: 'PENDING' as ForumReportStatus,
    forumReportsPage: 1,
    forumReportsPages: 1,
    forumReportsTotal: 0,
    forumReportsStatus: 'idle' as SectionStatus,
    forumReportCounts: { PENDING: 0, HIDDEN: 0, DISMISSED: 0 } as Record<ForumReportStatus, number>,
    forumModerateAccess: false,
    forumModerateChecked: false,
    forumModerateError: '' as '' | 'FORBIDDEN' | 'UNAUTHORIZED' | 'NETWORK',
    competitionsStatus: 'idle' as SectionStatus,
    leaderboardStatus: 'idle' as SectionStatus,
    announcementsStatus: 'idle' as SectionStatus,
    playPostsStatus: 'idle' as SectionStatus,
    marketPostsStatus: 'idle' as SectionStatus,
    forumPostsStatus: 'idle' as SectionStatus,
    profileStatus: 'idle' as SectionStatus,
    ratingSummaryStatus: 'idle' as SectionStatus,
    health: 'idle' as 'idle' | 'loading' | 'ready' | 'error',
    loading: false,
    error: '',
    success: ''
  }),
  getters: {
    signedIn: (state) => Boolean(state.accessToken),
    isMember: (state) => Boolean(state.rating),
    canManage: (state) => state.adminAccess,
    ratingText: (state) => state.rating ? String(state.rating.current_rating) : '—',
    winRate: (state) => {
      if (!state.rating || state.rating.rated_matches === 0) return '—'
      return `${Math.round((state.rating.wins / state.rating.rated_matches) * 100)}%`
    },
    selectedStatus: (state) => state.selectedCompetition?.status || '未选择',
    completedMatches: (state) => state.schedule.filter(item => item.status === 'COMPLETED').length,
    playableMatches: (state) => state.schedule.filter(item => item.status === 'READY' || item.status === 'PLAYING'),
    canModerateForum: (state) => state.forumModerateAccess,
    unreadNotificationCount: (state) => state.notifications.filter(item => !item.read_at).length,
    approvedEntryCount: (state) => state.entries.filter(item => item.status === 'APPROVED').length,
    pendingEntryCount: (state) => state.entries.filter(item => item.status === 'PENDING').length,
    rejectedEntryCount: (state) => state.entries.filter(item => item.status === 'REJECTED').length,
    arrangePreviewRounds: (state) => state.arrangePreview && state.arrangePreview.matches.length
      ? Math.max(...state.arrangePreview.matches.map(item => item.round))
      : 0,
    arrangePreviewByes: (state) => state.arrangePreview ? state.arrangePreview.matches.filter(item => item.bye).length : 0,
    userLabel: () => compactUser
  },
  actions: {
    initApi() {
      apiConfig.accessToken = this.accessToken
      apiConfig.refreshToken = this.refreshToken
      apiConfig.onTokenChange = (access, refresh) => this.setTokens(access, refresh)
      apiConfig.onUnauthorized = () => this.logoutLocal()
    },
    setTokens(accessToken: string, refreshToken: string) {
      this.accessToken = accessToken
      this.refreshToken = refreshToken
      apiConfig.accessToken = accessToken
      apiConfig.refreshToken = refreshToken
      writeSession('accessToken', accessToken)
      writeSession('refreshToken', refreshToken)
    },
    logoutLocal() {
      this.accessToken = ''
      this.refreshToken = ''
      this.me = null
      this.rating = null
      this.ratingHistory = []
      this.application = null
      this.adminApplications = []
      this.myEntry = null
      this.entries = []
      this.adminAccess = false
      this.forumModerateAccess = false
      this.forumModerateChecked = false
      this.forumModerateError = ''
      this.forumReports = []
      this.forumReportsStatus = 'idle'
      this.forumReportCounts = { PENDING: 0, HIDDEN: 0, DISMISSED: 0 }
      this.forumReport = null
      this.forumPost = null
      this.forumPostStatus = 'idle'
      this.forumComments = []
      this.forumCommentsStatus = 'idle'
      this.notifications = []
      this.notificationsStatus = 'idle'
      this.arrangePreview = null
      this.arrangePreviewStatus = 'idle'
      this.arrangeResult = null
      this.qr = null
      this.profileStatus = 'idle'
      this.ratingSummaryStatus = 'idle'
      apiConfig.accessToken = ''
      apiConfig.refreshToken = ''
      removeSession('accessToken')
      removeSession('refreshToken')
    },
    async run<T>(task: () => Promise<T>, success = '') {
      this.loading = true
      this.error = ''
      this.success = ''
      try {
        const result = await task()
        if (success) this.success = success
        return result
      } catch (error) {
        this.error = messageOf(error)
        throw error
      } finally {
        this.loading = false
      }
    },
    async bootstrap() {
      this.initApi()
      await Promise.allSettled([
        this.loadPublic(),
        this.accessToken ? this.loadPrivate() : Promise.resolve()
      ])
    },
    async loadPublic() {
      this.health = 'loading'
      const results = await Promise.allSettled([
        this.loadCompetitions(),
        this.loadLeaderboard(),
        this.loadAnnouncements(),
        this.loadPlayPosts(),
        this.loadMarketPosts()
      ])
      this.health = results.every(item => item.status === 'rejected') ? 'error' : 'ready'
    },
    async loadCompetitions() {
      this.competitionsStatus = 'loading'
      try {
        const competitions = await api.get<Competition[]>('/competitions')
        this.competitions = competitions || []
        if (this.competitions.length) {
          const details = await Promise.all(this.competitions.map(item => api.get<Competition>(`/competitions/${item.id}`).catch(() => item)))
          this.competitions = details.map((detail, index) => ({ ...this.competitions[index], ...detail }))
        }
        this.competitionsStatus = this.competitions.length ? 'success' : 'empty'
        if (!this.selectedCompetitionId && this.competitions[0]) this.selectedCompetitionId = this.competitions[0].id
      } catch (error) {
        this.competitionsStatus = 'error'
        console.error('[competitions] load failed', error)
        throw error
      }
    },
    async loadLeaderboard() {
      this.leaderboardStatus = 'loading'
      try {
        this.leaderboard = await api.get<Array<RatingAccount & { nickname?: string }>>('/ratings/leaderboard') || []
        this.leaderboardStatus = this.leaderboard.length ? 'success' : 'empty'
      } catch (error) {
        this.leaderboardStatus = 'error'
        console.error('[leaderboard] load failed', error)
        throw error
      }
    },
    async loadAnnouncements() {
      this.announcementsStatus = 'loading'
      try {
        this.announcements = await api.get<Post[]>('/announcements') || []
        this.announcementsStatus = this.announcements.length ? 'success' : 'empty'
      } catch (error) {
        this.announcementsStatus = 'error'
        console.error('[announcements] load failed', error)
        throw error
      }
    },
    async loadPlayPosts(silent = false) {
      if (!silent || !this.playPosts.length) this.playPostsStatus = 'loading'
      try {
        this.playPosts = await api.get<Post[]>('/play-posts') || []
        this.playPostsStatus = this.playPosts.length ? 'success' : 'empty'
      } catch (error) {
        if (!silent || !this.playPosts.length) this.playPostsStatus = 'error'
        console.error('[play-posts] load failed', error)
        throw error
      }
    },
    async loadMarketPosts() {
      this.marketPostsStatus = 'loading'
      try {
        this.marketPosts = await api.get<Post[]>('/market-posts') || []
        this.marketPostsStatus = this.marketPosts.length ? 'success' : 'empty'
      } catch (error) {
        this.marketPostsStatus = 'error'
        console.error('[market-posts] load failed', error)
        throw error
      }
    },
    async loadPrivate() {
      this.profileStatus = 'loading'
      this.ratingSummaryStatus = 'loading'
      try {
        this.me = await api.get<User>('/users/me')
        this.profileStatus = 'success'
      } catch (error) {
        this.profileStatus = 'error'
        console.error('[profile] load failed', error)
        throw error
      }
      const [ratingResult, historyResult, notificationsResult, applicationResult] = await Promise.allSettled([
        api.get<RatingAccount | null>('/ratings/me'),
        api.get<RatingLedger[]>('/ratings/me/history'),
        api.get<AppNotification[]>('/notifications'),
        api.get<MembershipApplication>('/membership/applications/me')
      ])
      if (ratingResult.status === 'fulfilled') {
        this.rating = ratingResult.value
        this.ratingSummaryStatus = this.rating ? 'success' : 'empty'
      } else {
        const apiError = ratingResult.reason as ApiError
        this.rating = null
        this.ratingSummaryStatus = [403, 404].includes(apiError.statusCode || 0) ? 'empty' : 'error'
        if (this.ratingSummaryStatus === 'error') console.error('[rating-summary] load failed', ratingResult.reason)
      }
      this.ratingHistory = historyResult.status === 'fulfilled' ? historyResult.value || [] : []
      this.notifications = notificationsResult.status === 'fulfilled' ? notificationsResult.value || [] : []
      this.notificationsStatus = notificationsResult.status === 'fulfilled'
        ? (this.notifications.length ? 'success' : 'empty')
        : 'error'
      this.application = applicationResult.status === 'fulfilled' ? applicationResult.value : null
      try {
        this.adminApplications = await api.get<MembershipApplication[]>('/admin/membership/applications')
        this.adminAccess = true
      } catch {
        this.adminApplications = []
        this.adminAccess = false
      }
      await this.loadForumModerateAccess()
    },
    async register(account: string, password: string, nickname: string) {
      await this.run(async () => {
        const tokens = await api.post<{ accessToken: string; refreshToken: string; expiresIn: number }>('/auth/register', { account, password, nickname })
        this.setTokens(tokens.accessToken, tokens.refreshToken)
        await this.loadPrivate()
      }, '注册成功，已登录')
    },
    async login(account: string, password: string) {
      await this.run(async () => {
        const tokens = await api.post<{ accessToken: string; refreshToken: string; expiresIn: number }>('/auth/login', { account, password })
        this.setTokens(tokens.accessToken, tokens.refreshToken)
        await this.loadPrivate()
      }, '登录成功')
    },
    async logout() {
      const refreshToken = this.refreshToken
      this.logoutLocal()
      if (refreshToken) await api.post('/auth/logout', { refreshToken }).catch(() => undefined)
      this.success = '已退出登录'
    },
    async uploadAvatar(filePath: string) {
      this.error = ''
      try {
        const result = await api.upload<{ avatarUrl: string }>('/users/me/avatar', filePath)
        return result.avatarUrl
      } catch (error) {
        this.error = messageOf(error)
        throw error
      }
    },
    async uploadPostImage(filePath: string) {
      this.error = ''
      try {
        const result = await api.upload<{ imageUrl: string }>('/images', filePath)
        return result.imageUrl
      } catch (error) {
        this.error = messageOf(error)
        throw error
      }
    },
    async updateProfile(payload: { nickname: string; realName?: string; avatarUrl?: string; college?: string; major?: string; grade?: string; bio?: string }) {
      await this.run(async () => {
        this.me = await api.put<User>('/users/me', payload)
      }, '资料已保存')
    },
    async applyMembership(payload?: { realName: string; studentNumber: string; college: string; major: string; grade: string; phone: string; reason?: string }) {
      await this.run(async () => {
        this.application = await api.post('/membership/applications', payload || {
          realName: this.me?.realName || this.me?.nickname || '开源乓协用户',
          studentNumber: `LOCAL${Date.now().toString().slice(-6)}`,
          college: '开源乓协',
          major: '乒乓球爱好者',
          grade: '2026',
          phone: '13000000000',
          reason: '希望加入开源乓协参与活动'
        })
        await this.loadPrivate()
        notifyRefresh('membership', { source: 'apply' })
      }, '已提交加入申请')
    },
    async reviewApplication(id: string, approve = true) {
      await this.run(async () => {
        await api.post(`/admin/membership/applications/${id}/${approve ? 'approve' : 'reject'}`, { comment: '移动端审核' })
        await this.loadPrivate()
        notifyRefresh('membership', { source: 'admin-review', id })
      }, approve ? '已审核通过' : '已拒绝申请')
    },
    // 轻量刷新成员状态：供各页面收到通知/切回前台时调用，不触发全量引导。
    async refreshMembership() {
      const tasks: Promise<unknown>[] = [
        api.get<MembershipApplication | null>('/membership/applications/me')
          .then((value) => { this.application = value })
          .catch(() => undefined)
      ]
      if (this.accessToken) {
        tasks.push(
          api.get<RatingAccount | null>('/ratings/me')
            .then((value) => {
              this.rating = value
              this.ratingSummaryStatus = value ? 'success' : 'empty'
            })
            .catch(() => undefined)
        )
        tasks.push(
          api.get<AppNotification[]>('/notifications')
            .then((value) => {
              this.notifications = value || []
              this.notificationsStatus = this.notifications.length ? 'success' : 'empty'
            })
            .catch(() => undefined)
        )
      }
      await Promise.allSettled(tasks)
    },
    async refreshAdminApplications() {
      if (!this.accessToken) return
      try {
        this.adminApplications = await api.get<MembershipApplication[]>('/admin/membership/applications')
        this.adminAccess = true
      } catch {
        this.adminApplications = []
        this.adminAccess = false
      }
    },
    async generateQr() {
      await this.run(async () => {
        this.qr = await api.post('/membership/me/qr')
      }, '成员二维码已生成，60 秒内有效')
    },
    async createCompetition(format: 'SINGLE_ELIMINATION' | 'ROUND_ROBIN' = 'SINGLE_ELIMINATION', payload?: Record<string, unknown>) {
      await this.run(async () => {
        const created = await api.post<{ id: string }>('/admin/competitions', payload || {
          title: `开源乓协${format === 'ROUND_ROBIN' ? '循环赛' : '积分赛'} ${new Date().getMonth() + 1}/${new Date().getDate()}`,
          description: '移动端创建的真实赛事',
          type: format === 'ROUND_ROBIN' ? 'DAILY' : 'RATED',
          format,
          scope: 'PUBLIC',
          review: false,
          maxParticipants: format === 'ROUND_ROBIN' ? 6 : 8,
          bestOf: 3,
          location: '开源乓协球台',
          registrationStart: nowIso(-5 * 60_000),
          registrationEnd: nowIso(60 * 60_000),
          startTime: nowIso(2 * 60 * 60_000)
        })
        await this.loadCompetitions().catch(() => undefined)
        this.selectedCompetitionId = created.id
        await this.loadCompetitionDetail(created.id)
      }, '比赛已创建')
    },
    async updateCompetition(id: string, payload: Record<string, unknown>) {
      await this.run(async () => {
        await api.put(`/admin/competitions/${id}`, payload)
        await this.loadCompetitionDetail(id)
        await this.loadCompetitions().catch(() => undefined)
      }, '赛事资料已保存')
    },
    async reviewCompetitionEntry(entryId: string, approve: boolean) {
      await this.run(async () => {
        await api.post(`/admin/competition-entries/${entryId}/${approve ? 'approve' : 'reject'}`)
        await this.loadCompetitionDetail()
      }, approve ? '报名已通过' : '报名已拒绝')
    },
    async loadCompetitionEntries(id?: string) {
      const targetId = id || this.selectedCompetitionId
      if (!targetId) return
      this.entriesStatus = 'loading'
      try {
        this.entries = await api.get<CompetitionEntry[]>(`/admin/competitions/${targetId}/entries`) || []
        this.entriesStatus = this.entries.length ? 'success' : 'empty'
      } catch (error) {
        this.entries = []
        this.entriesStatus = 'error'
        this.error = messageOf(error)
        throw error
      }
    },
    async loadArrangePreview(id?: string, seed = Date.now()) {
      const targetId = id || this.selectedCompetitionId
      if (!targetId) return
      this.arrangePreviewStatus = 'loading'
      this.arrangeSeed = seed
      this.error = ''
      try {
        this.arrangePreview = await api.get<ArrangePreview>(`/admin/competitions/${targetId}/arrangement-preview?seed=${seed}`)
        this.arrangePreviewStatus = this.arrangePreview?.matches?.length ? 'success' : 'empty'
      } catch (error) {
        this.arrangePreview = null
        this.arrangePreviewStatus = 'error'
        this.error = messageOf(error)
        throw error
      }
    },
    async confirmArrangement(id?: string) {
      const targetId = id || this.selectedCompetitionId
      if (!targetId) return
      const previewMatches = this.arrangePreview?.matches || []
      const expected = previewMatches.length
      this.arrangeResult = null
      await this.run(async () => {
        await api.post(`/admin/competitions/${targetId}/arrange`, { seed: this.arrangeSeed })
        const schedule = await api.get<Match[]>(`/competitions/${targetId}/schedule`)
        this.schedule = schedule || []
        // 逐场核对轮次、场次与双方选手，避免仅凭场次数判定预览与确认一致
        const remaining = new Map<string, number>()
        for (const match of previewMatches) {
          const key = arrangementKey(match.round, match.match, match.playerA, match.playerB)
          remaining.set(key, (remaining.get(key) || 0) + 1)
        }
        let mismatches = 0
        for (const match of this.schedule) {
          const key = arrangementKey(match.round_number, match.match_number, match.player_a_user_id, match.player_b_user_id)
          const count = remaining.get(key) || 0
          if (count > 0) remaining.set(key, count - 1)
          else mismatches++
        }
        for (const count of remaining.values()) mismatches += count
        this.arrangeResult = {
          expected,
          actual: this.schedule.length,
          consistent: mismatches === 0 && expected === this.schedule.length,
          mismatches
        }
        this.selectedCompetition = await api.get<Competition>(`/competitions/${targetId}`)
        await this.loadCompetitions().catch(() => undefined)
        await this.loadCompetitionEntries(targetId).catch(() => undefined)
      }, '正式赛程已生成')
    },
    async selectCompetition(id: string) {
      this.selectedCompetitionId = id
      await this.loadCompetitionDetail(id)
    },
    async loadCompetitionDetail(id?: string) {
      const targetId = id || this.selectedCompetitionId
      if (!targetId) return
      const [detail, schedule, entriesResult, myEntry] = await Promise.all([
        api.get<Competition>(`/competitions/${targetId}`),
        api.get<Match[]>(`/competitions/${targetId}/schedule`).catch(() => []),
        api.get<CompetitionEntry[]>(`/admin/competitions/${targetId}/entries`)
          .then(items => ({ ok: true as const, items: items || [] }))
          .catch(() => ({ ok: false as const, items: [] as CompetitionEntry[] })),
        this.signedIn ? api.get<CompetitionEntry | null>(`/competitions/${targetId}/entries/me`).catch(() => null) : Promise.resolve(null)
      ])
      this.selectedCompetition = detail
      this.schedule = schedule || []
      this.entries = entriesResult.items
      this.entriesStatus = !entriesResult.ok ? 'error' : this.entries.length ? 'success' : 'empty'
      this.myEntry = myEntry || null
      this.syncJoinedIds(targetId, Boolean(this.myEntry))
      this.selectedCompetitionId = targetId
    },
    /** 以服务端返回的本人报名记录为准，同步本地用于列表渲染的收藏式状态。 */
    syncJoinedIds(id: string, joined: boolean) {
      const contained = this.joinedCompetitionIds.includes(id)
      if (joined && !contained) this.joinedCompetitionIds = [...this.joinedCompetitionIds, id]
      if (!joined && contained) this.joinedCompetitionIds = this.joinedCompetitionIds.filter(item => item !== id)
      uni.setStorageSync('joinedCompetitionIds', this.joinedCompetitionIds)
    },
    async competitionCommand(action: 'publish' | 'close-registration' | 'arrange' | 'start' | 'enter-result-confirming' | 'finalize', seed?: number) {
      const id = this.selectedCompetitionId
      if (!id) return
      await this.run(async () => {
        const body = action === 'arrange' ? { seed: seed ?? Date.now() } : undefined
        await api.post(`/admin/competitions/${id}/${action}`, body)
        await this.loadCompetitionDetail(id)
        await this.loadCompetitions().catch(() => undefined)
        if (action === 'finalize') await this.loadPrivate()
      }, {
        publish: '已发布赛事',
        'close-registration': '报名已关闭',
        arrange: '赛程已生成',
        start: '赛事已开始',
        'enter-result-confirming': '已进入最终确认',
        finalize: '赛事已完成并结算'
      }[action])
    },
    async joinCompetition(id: string) {
      await this.run(async () => {
        await api.post(`/competitions/${id}/entries`)
        await this.loadCompetitionDetail(id).catch(() => this.syncJoinedIds(id, true))
      }, '报名成功，当前状态以赛事方审核结果为准')
    },
    async leaveCompetition(id: string) {
      await this.run(async () => {
        await api.delete(`/competitions/${id}/entries/me`)
        await this.loadCompetitionDetail(id).catch(() => this.syncJoinedIds(id, false))
      }, '已退出报名')
    },
    async scoreMatch(match: Match, games?: Array<{ a: number; b: number }>) {
      await this.run(async () => {
        if (match.status === 'READY') {
          await api.post(`/admin/matches/${match.id}/start`)
          const fresh = await api.get<Match>(`/matches/${match.id}`)
          match = fresh
        }
        const winsNeeded = Math.floor(match.best_of / 2) + 1
        await api.put(`/admin/matches/${match.id}/score`, {
          version: match.version,
          games: games || Array.from({ length: winsNeeded }, () => ({ a: 11, b: 7 }))
        })
        await this.loadCompetitionDetail()
      }, '比分已录入并自动晋级')
    },
    async publishAnnouncement(payload?: { title: string; content: string; visibility: string }) {
      await this.run(async () => {
        await api.post('/admin/announcements', payload || {
          title: '开源乓协活动提醒',
          content: '本公告来自移动端真实 API。',
          visibility: 'PUBLIC'
        })
        await this.loadAnnouncements().catch(() => undefined)
      }, '公告已发布')
    },
    async createPlayPost(payload?: Record<string, unknown>) {
      await this.run(async () => {
        await api.post('/play-posts', payload || {
          title: '今晚约球，单打练习',
          content: '轻松练球，欢迎报名。',
          visibility: 'PUBLIC',
          maxParticipants: 4,
          location: '开源乓协球台',
          contact: '站内通知',
          eventTime: nowIso(4 * 60 * 60_000)
        })
        await this.loadPlayPosts().catch(() => undefined)
        notifyRefresh('play-list', { source: 'create' })
      }, '约球已发布')
    },
    async joinPlayPost(id: string) {
      const previous = this.playPosts
      this.playPosts = this.playPosts.map(item => item.id === id
        ? { ...item, joined: 1, participant_count: Number(item.participant_count || 0) + 1 }
        : item)
      uni.$emit('play-posts:changed', { id, joined: true })
      this.error = ''
      this.success = ''
      try {
        await api.post(`/play-posts/${id}/participants`)
        this.success = '已加入约球'
      } catch (error) {
        this.playPosts = previous
        uni.$emit('play-posts:changed', { id, joined: false })
        this.error = messageOf(error)
        throw error
      }
      void this.loadPlayPosts(true).catch(() => undefined)
    },
    async leavePlayPost(id: string) {
      const previous = this.playPosts
      this.playPosts = this.playPosts.map(item => item.id === id
        ? { ...item, joined: 0, participant_count: Math.max(0, Number(item.participant_count || 0) - 1) }
        : item)
      uni.$emit('play-posts:changed', { id, joined: false })
      this.error = ''
      this.success = ''
      try {
        await api.delete(`/play-posts/${id}/participants/me`)
        this.success = '已退出约球'
      } catch (error) {
        this.playPosts = previous
        uni.$emit('play-posts:changed', { id, joined: true })
        this.error = messageOf(error)
        throw error
      }
      void this.loadPlayPosts(true).catch(() => undefined)
    },
    async createMarketPost(payload?: Record<string, unknown>) {
      await this.run(async () => {
        await api.post('/market-posts', payload || {
          title: '出一块闲置球拍',
          content: '仅信息展示，交易自行核实。',
          visibility: 'PUBLIC',
          price: '面议',
          contact: '站内通知'
        })
        await this.loadMarketPosts().catch(() => undefined)
      }, '二手信息已发布')
    },
    async markMarketSold(id: string) {
      await this.run(async () => {
        await api.post(`/market-posts/${id}/mark-sold`)
        this.marketPosts = this.marketPosts.map(item => item.id === id ? { ...item, status: 'SOLD' } : item)
        uni.$emit('market-posts:changed', { id, status: 'SOLD' })
        await this.loadMarketPosts().catch(() => undefined)
      }, '已标记售出')
    },
    async deleteMarketPost(id: string) {
      await this.run(async () => {
        await api.delete(`/market-posts/${id}`)
        this.marketPosts = this.marketPosts.filter(item => item.id !== id)
        uni.$emit('market-posts:changed', { id, status: 'DELETED' })
      }, '二手信息已删除')
    },
    async loadForumPosts(page = 1, append = false) {
      if (!append) this.forumPostsStatus = 'loading'
      try {
        const result = await api.get<PageResult<ForumPost>>(`/forum/posts?page=${page}&size=${FORUM_PAGE_SIZE}`)
        const items = result?.items || []
        this.forumPosts = append ? [...this.forumPosts, ...items] : items
        this.forumPostsPage = result?.page || page
        this.forumPostsPages = Math.max(1, result?.pages || 1)
        this.forumPostsStatus = this.forumPosts.length ? 'success' : 'empty'
      } catch (error) {
        if (!append) this.forumPostsStatus = 'error'
        console.error('[forum-posts] load failed', error)
        throw error
      }
    },
    async loadForumPost(postId: string) {
      this.forumPostStatus = 'loading'
      this.forumPost = null
      this.forumReport = null
      this.forumComments = []
      this.forumCommentsPage = 1
      this.forumCommentsPages = 1
      this.forumCommentsTotal = 0
      this.forumCommentsStatus = 'idle'
      try {
        this.forumPost = await api.get<ForumPost>(`/forum/posts/${postId}`)
        this.forumPostStatus = 'success'
      } catch (error) {
        const apiError = error as ApiError
        this.forumPostStatus = apiError.statusCode === 404 ? 'empty' : 'error'
        console.error('[forum-post] load failed', error)
        if (apiError.statusCode !== 404) throw error
      }
    },
    async loadMyForumReport(postId: string) {
      if (!this.signedIn) {
        this.forumReport = null
        return
      }
      try {
        this.forumReport = await api.get<ForumReport | null>(`/forum/posts/${postId}/reports/me`)
      } catch (error) {
        this.forumReport = null
        console.error('[forum-report] my report load failed', error)
      }
    },
    async loadForumComments(postId: string, page = 1, append = false) {
      if (!append) this.forumCommentsStatus = 'loading'
      try {
        const result = await api.get<PageResult<ForumComment>>(`/forum/posts/${postId}/comments?page=${page}&size=${COMMENT_PAGE_SIZE}`)
        const items = result?.items || []
        this.forumComments = append ? [...this.forumComments, ...items] : items
        this.forumCommentsPage = result?.page || page
        this.forumCommentsPages = Math.max(1, result?.pages || 1)
        this.forumCommentsTotal = result?.total || 0
        this.forumCommentsStatus = this.forumComments.length ? 'success' : 'empty'
      } catch (error) {
        if (!append) this.forumCommentsStatus = 'error'
        console.error('[forum-comments] load failed', error)
        throw error
      }
    },
    async loadForumCommentsTail(postId: string) {
      const probe = await api.get<PageResult<ForumComment>>(`/forum/posts/${postId}/comments?page=1&size=1`)
      const lastPage = Math.max(1, Math.ceil((probe?.total || 0) / COMMENT_PAGE_SIZE))
      await this.loadForumComments(postId, lastPage, false)
    },
    async publishForumComment(postId: string, content: string) {
      this.forumCommentSubmitting = true
      this.error = ''
      this.success = ''
      try {
        await api.post<{ id: string }>(`/forum/posts/${postId}/comments`, { content: content.trim() })
        this.success = '评论已发布'
        await this.loadForumCommentsTail(postId)
      } catch (error) {
        this.error = forumMessageOf(error)
        throw error
      } finally {
        this.forumCommentSubmitting = false
      }
    },
    async removeForumComment(postId: string, commentId: string) {
      this.error = ''
      this.success = ''
      try {
        await api.delete(`/forum/posts/${postId}/comments/${commentId}`)
        this.success = '评论已删除'
        const currentPage = this.forumCommentsPage
        try {
          // 重新拉取当前页，使 total / pages 与服务端一致，避免分页游标错位
          await this.loadForumComments(postId, currentPage, false)
          if (!this.forumComments.length && currentPage > 1) {
            await this.loadForumComments(postId, currentPage - 1, false)
          }
        } catch (reloadError) {
          // 重载失败时退化为本地移除，保证界面与已完成的删除操作一致
          console.error('[forum-comments] reload after delete failed', reloadError)
          this.forumComments = this.forumComments.filter(item => item.id !== commentId)
          this.forumCommentsTotal = Math.max(0, this.forumCommentsTotal - 1)
          this.forumCommentsStatus = this.forumComments.length ? 'success' : 'empty'
        }
      } catch (error) {
        this.error = forumMessageOf(error)
        throw error
      }
    },
    canDeleteForumComment(comment: ForumComment) {
      if (!this.signedIn) return false
      return comment.author_user_id === this.me?.id || this.forumModerateAccess
    },
    async reportForumPost(postId: string, reason: string) {
      this.error = ''
      this.success = ''
      try {
        const created = await api.post<{ id: string }>(`/forum/posts/${postId}/reports`, { reason: reason.trim() })
        this.forumReport = await api.get<ForumReport>(`/forum/reports/${created.id}`)
        notifyRefresh('forum-reports', { id: created.id, postId })
        notifyRefresh('forum-posts', { id: postId })
        this.success = '举报已提交，可在本页查看处理状态'
      } catch (error) {
        this.error = forumMessageOf(error)
        throw error
      }
    },
    async appealForumReport(postId: string, reason: string) {
      this.error = ''
      this.success = ''
      try {
        await api.post(`/forum/posts/${postId}/reports/appeal`, { reason: reason.trim() })
        await this.loadMyForumReport(postId)
        this.success = '申诉已提交，管理员处理后会更新处理结果'
      } catch (error) {
        this.error = forumMessageOf(error)
        throw error
      }
    },
    async reviewForumAppeal(reportId: string, action: 'APPROVE' | 'REJECT', note: string) {
      this.error = ''
      this.success = ''
      try {
        await api.put(`/admin/forum/reports/${reportId}/appeal`, { action, note: note.trim() })
        this.success = action === 'APPROVE' ? '申诉已通过，内容已恢复' : '申诉已驳回'
        notifyRefresh('forum-reports', { id: reportId, source: 'admin-review' })
        notifyRefresh('forum-posts', { source: 'admin-review' })
      } catch (error) {
        this.error = forumMessageOf(error)
        throw error
      }
    },
    async loadForumReports(status?: ForumReportStatus, page = 1) {
      const targetStatus = status || this.forumReportsFilter
      this.forumReportsFilter = targetStatus
      this.forumReportsStatus = 'loading'
      try {
        const result = await api.get<PageResult<ForumReport>>(`/admin/forum/reports?status=${targetStatus}&page=${page}&size=${FORUM_PAGE_SIZE}`)
        this.forumReports = result?.items || []
        this.forumReportsPage = result?.page || page
        this.forumReportsPages = Math.max(1, result?.pages || 1)
        this.forumReportsTotal = result?.total || 0
        this.forumReportsStatus = this.forumReports.length ? 'success' : 'empty'
        this.forumModerateAccess = true
        this.forumModerateChecked = true
        this.forumModerateError = ''
      } catch (error) {
        const apiError = error as ApiError
        this.forumReports = []
        this.forumReportsStatus = 'error'
        this.forumModerateAccess = false
        this.forumModerateChecked = true
        this.forumModerateError = apiError.statusCode === 403 ? 'FORBIDDEN'
          : apiError.statusCode === 401 ? 'UNAUTHORIZED' : 'NETWORK'
        console.error('[forum-reports] load failed', error)
        throw error
      }
    },
    async loadForumReportSummary() {
      try {
        const counts = await api.get<Record<ForumReportStatus, number>>('/admin/forum/reports/summary')
        this.forumReportCounts = {
          PENDING: Number(counts?.PENDING || 0),
          HIDDEN: Number(counts?.HIDDEN || 0),
          DISMISSED: Number(counts?.DISMISSED || 0)
        }
      } catch (error) {
        console.error('[forum-reports] summary load failed', error)
      }
    },
    async reviewForumReport(reportId: string, action: 'HIDE' | 'DISMISS', note: string) {
      this.error = ''
      this.success = ''
      try {
        await api.put(`/admin/forum/reports/${reportId}`, { action, note: note.trim() })
        this.success = action === 'HIDE' ? '已隐藏该内容，公开页面不再展示' : '已驳回该举报'
        notifyRefresh('forum-reports', { id: reportId, source: 'admin-review' })
        notifyRefresh('forum-posts', { source: 'admin-review' })
      } catch (error) {
        this.error = forumMessageOf(error)
        throw error
      }
    },
    async loadForumModerateAccess() {
      if (!this.accessToken) {
        this.forumModerateAccess = false
        this.forumModerateChecked = true
        this.forumModerateError = 'UNAUTHORIZED'
        return
      }
      try {
        await api.get<PageResult<ForumReport>>('/admin/forum/reports?size=1')
        this.forumModerateAccess = true
        this.forumModerateError = ''
      } catch (error) {
        const apiError = error as ApiError
        this.forumModerateAccess = false
        this.forumModerateError = apiError.statusCode === 403 ? 'FORBIDDEN'
          : apiError.statusCode === 401 ? 'UNAUTHORIZED' : 'NETWORK'
      } finally {
        this.forumModerateChecked = true
      }
    },
    async readNotification(id: string) {
      this.error = ''
      this.success = ''
      try {
        await api.post(`/notifications/${id}/read`)
        const target = this.notifications.find(item => item.id === id)
        if (target) target.read_at = new Date().toISOString()
        this.notificationsStatus = this.notifications.length ? 'success' : 'empty'
        this.success = '已标记为已读'
      } catch (error) {
        this.error = messageOf(error)
        throw error
      }
    },
    async readAllNotifications() {
      this.error = ''
      this.success = ''
      try {
        await api.post('/notifications/read-all')
        const now = new Date().toISOString()
        this.notifications = this.notifications.map(item => item.read_at ? item : { ...item, read_at: now })
        this.success = '通知已全部标记为已读'
      } catch (error) {
        this.error = messageOf(error)
        throw error
      }
    }
  }
})
