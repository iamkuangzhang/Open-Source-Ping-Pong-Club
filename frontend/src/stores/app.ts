import { defineStore } from 'pinia'
import { api, apiConfig, type ApiError } from '../services/api'
import { appendById } from '../utils/list'
import { useForumStore } from './forum'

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

export type MemberIdentity = { status: 'ACTIVE' | 'LEFT' | 'REMOVED'; memberNumber: string; roles: string[]; verifiedName?: string | null }
export type AccountAccess = { membership: MemberIdentity | null; roles: string[]; permissions: string[] }

export type Competition = {
  id: string
  version?: number
  title: string
  description?: string
  cancel_reason?: string
  competition_type?: 'DAILY' | 'EXAM' | 'RATED'
  type?: 'DAILY' | 'EXAM' | 'RATED'
  format?: 'SINGLE_ELIMINATION' | 'ROUND_ROBIN'
  status: string
  location?: string
  registration_end?: string
  registration_start?: string
  registration_scope?: 'PUBLIC' | 'MEMBERS_ONLY'
  registration_requires_review?: boolean
  participant_count?: number
  start_time?: string
  created_at?: string
  max_participants?: number
  best_of?: number
  can_export_exam?: boolean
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
  group?: string
  round: number
  match: number
  playerA?: string | null
  playerB?: string | null
  bye?: boolean
  nextMatch?: number | null
}

export type ArrangePreview = {
  fingerprint?: string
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
  related_type?: 'PLAY' | 'COMPETITION' | 'MEMBERSHIP'
  related_id?: string
  id: string
  title: string
  content: string
  read_at?: string
  created_at?: string
  notification_type?: string
}

export type Match = {
  games?: Array<{ game_number: number; player_a_score: number; player_b_score: number }>
  id: string
  round_number: number
  match_number: number
  group_id?: string
  status: 'PENDING' | 'READY' | 'PLAYING' | 'COMPLETED'
  player_a_user_id?: string
  player_b_user_id?: string
  player_a_name?: string
  player_b_name?: string
  competition_status?: string
  competition_start_time?: string
  winner_user_id?: string
  next_match_id?: string
  winner_to_slot?: 'A' | 'B'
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
  source_type?: 'INITIAL' | 'MATCH' | 'CORRECTION'
  match_id?: string
  result?: 'WIN' | 'LOSS'
  competition_title?: string
  opponent_name?: string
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
  minimum_rating?: number | null
  maximum_rating?: number | null
  id: string
  title: string
  content: string
  status?: string
  participant_count?: number
  max_participants?: number
  created_at?: string
  event_time?: string
  location?: string
  contact?: string
  price?: string
  author_user_id?: string
  joined?: boolean
  image_url?: string
  pinned_at?: string
  expires_at?: string
  visibility?: 'PUBLIC' | 'MEMBERS_ONLY'
}

export type MembershipApplication = {
  createdAt?: string
  reviewedAt?: string
  reviewComment?: string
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
  if (apiError.code === 'COMPETITION_FULL') {
    // 同一错误码在报名（409）与管理员审核（422）两处使用，提示语必须分开，
    // 否则报名者会看到「已通过人数」这类审核口径的文案，无法判断自己该做什么。
    return apiError.statusCode === 422
      ? '已通过人数已达赛事人数上限，无法再通过新的报名'
      : '报名名额已满，暂时无法提交报名'
  }
  const businessMessages: Record<string, string> = {
    AUTH_INVALID_CREDENTIALS: '账号或密码不正确',
    AUTH_ACCOUNT_DISABLED: '该账号已停用，请联系管理人员',
    AUTH_ACCOUNT_EXISTS: '账号已存在，请直接登录或更换账号',
    AUTH_NICKNAME_EXISTS: '这个昵称已被使用，请换一个',
    SESSION_CHANGED: '账号已切换，请重新操作',
    COMPETITION_VERSION_CONFLICT: '赛事已被其他人更新，请先核对最新资料再保存',
    COMPETITION_ALREADY_REGISTERED: '你已经报名该赛事，无需重复提交',
    COMPETITION_REGISTRATION_CLOSED: '当前不在报名时间内，报名入口已关闭',
    ENTRY_NOT_FOUND: '未找到你的报名记录，可能已被赛事方移除',
    COMPETITION_INSUFFICIENT_PARTICIPANTS: '已通过审核的选手不足两人，暂时无法关闭报名'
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
  if (apiError.code === 'FORUM_POST_NOT_FOUND') return '帖子已被隐藏或删除'
  if (apiError.code === 'FORUM_COMMENT_NOT_FOUND') return '该评论已不存在'
  return messageOf(error)
}

function loadToken(name: string) {
  try {
    return String(uni.getStorageSync(name) || '')
  } catch {
    return ''
  }
}

function loadStringList(name: string) {
  try {
    const value = uni.getStorageSync(name)
    return Array.isArray(value) ? value.map(String) : []
  } catch {
    return []
  }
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
    access: null as AccountAccess | null,
    accessStatus: 'idle' as SectionStatus,
    accessRevision: 0,
    sessionRevision: 0,
    privateRequestRevision: 0,
    ratingHistory: [] as RatingLedger[],
    application: null as MembershipApplication | null,
    applicationStatus: 'idle' as SectionStatus,
    applicationRevision: 0,
    adminApplications: [] as MembershipApplication[],
    competitions: [] as Competition[],
    joinedCompetitionIds: loadStringList('joinedCompetitionIds'),
    selectedCompetitionId: '',
    selectedCompetition: null as Competition | null,
    entries: [] as CompetitionEntry[],
    myEntry: null as CompetitionEntry | null,
    myEntryStatus: 'idle' as SectionStatus,
    scheduleStatus: 'idle' as SectionStatus,
    competitionDetailRevision: 0,
    competitionsRevision: 0,
    ratingHistoryStatus: 'idle' as SectionStatus,
    schedule: [] as Match[],
    leaderboard: [] as RatingAccount[],
    announcements: [] as Post[],
    playPosts: [] as Post[],
    marketPosts: [] as Post[],
    notifications: [] as AppNotification[],
    qr: null as { token: string; expiresIn: number } | null,
    arrangePreview: null as ArrangePreview | null,
    arrangePreviewStatus: 'idle' as SectionStatus,
    arrangeSeed: 0,
    arrangeOptions: { groupCount: 1, method: 'RANDOM' },
    arrangeResult: null as ArrangeResult | null,
    entriesStatus: 'idle' as SectionStatus,
    notificationsStatus: 'idle' as SectionStatus,
    forumPosts: [] as ForumPost[],
    forumPostsPage: 1,
    forumPostsPages: 1,
    forumPostsLoadingMore: false,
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
    membership: (state) => state.access?.membership ?? null,
    isMember: (state) => state.accessStatus === 'success' && state.access?.membership?.status === 'ACTIVE',
    hasPermission: (state) => (permission: string) =>
      state.accessStatus === 'success' && (state.access?.permissions.includes(permission) ?? false),
    canManage: (state) => state.accessStatus === 'success' &&
      (state.access?.permissions.includes('COMPETITION_MANAGE') ?? false),
    canOpenAdmin: (state) => state.accessStatus === 'success' && (state.access?.permissions.length ?? 0) > 0,
    canApply: (state) => state.accessStatus === 'success' && !!state.access &&
      state.access.membership === null && state.access.roles.length === 0,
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
      uni.setStorageSync('accessToken', accessToken)
      uni.setStorageSync('refreshToken', refreshToken)
    },
    clearOrganizationState() {
      this.accessRevision++
      this.applicationRevision++
      this.privateRequestRevision++
      this.competitionDetailRevision++
      this.competitionsRevision++
      this.$patch({
        rating: null, ratingHistory: [], ratingSummaryStatus: 'idle', ratingHistoryStatus: 'idle',
        access: null, accessStatus: 'idle', application: null, applicationStatus: 'idle', adminApplications: [],
        competitions: [], competitionsStatus: 'idle', joinedCompetitionIds: [], selectedCompetition: null,
        selectedCompetitionId: '', entries: [], entriesStatus: 'idle', myEntry: null, myEntryStatus: 'idle',
        schedule: [], scheduleStatus: 'idle', arrangePreview: null, arrangePreviewStatus: 'idle', arrangeResult: null,
        leaderboard: [], leaderboardStatus: 'idle', qr: null,
        announcements: [], announcementsStatus: 'idle', playPosts: [], playPostsStatus: 'idle',
        marketPosts: [], marketPostsStatus: 'idle', notifications: [], notificationsStatus: 'idle',
        forumPosts: [], forumPostsStatus: 'idle', forumPostsPage: 1, forumPostsPages: 1, forumPostsLoadingMore: false,
        forumPost: null, forumPostStatus: 'idle', forumComments: [], forumCommentsStatus: 'idle',
        forumReport: null, forumModerateAccess: false, forumModerateChecked: false, forumModerateError: '',
        forumReports: [], forumReportsStatus: 'idle', forumReportCounts: { PENDING: 0, HIDDEN: 0, DISMISSED: 0 },
        error: '', success: ''
      })
      uni.removeStorageSync('joinedCompetitionIds')
      const forum = useForumStore()
      const revisions = { listRevision: forum.listRevision + 1, detailRevision: forum.detailRevision + 1,
        commentsRevision: forum.commentsRevision + 1 }
      forum.$reset()
      forum.$patch(revisions)
    },
    logoutLocal() {
      this.sessionRevision++
      apiConfig.sessionRevision++
      this.clearOrganizationState()
      this.accessToken = ''
      this.refreshToken = ''
      this.me = null
      this.profileStatus = 'idle'
      apiConfig.accessToken = ''
      apiConfig.refreshToken = ''
      uni.removeStorageSync('accessToken')
      uni.removeStorageSync('refreshToken')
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
    async loadCompetitions(quiet = false) {
      const revision = ++this.competitionsRevision
      if (!quiet) this.competitionsStatus = 'loading'
      try {
        const competitions = await api.get<Competition[]>('/competitions')
        if (revision !== this.competitionsRevision) return
        this.competitions = competitions || []
        this.competitionsStatus = this.competitions.length ? 'success' : 'empty'
        if (!this.selectedCompetitionId && this.competitions[0]) this.selectedCompetitionId = this.competitions[0].id
      } catch (error) {
        if (revision !== this.competitionsRevision || quiet) return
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
    async loadPlayPosts() {
      this.playPostsStatus = 'loading'
      try {
        this.playPosts = await api.get<Post[]>('/play-posts') || []
        this.playPostsStatus = this.playPosts.length ? 'success' : 'empty'
      } catch (error) {
        this.playPostsStatus = 'error'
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
    async loadAccess() {
      this.initApi()
      if (!this.signedIn) return
      const revision = ++this.accessRevision
      this.accessStatus = 'loading'
      try {
        const path = await apiConfig.resolveMemberAccessPath?.() ?? '/membership/me/access'
        const result = await api.get<AccountAccess>(path)
        if (revision !== this.accessRevision) return
        if (!result || !Array.isArray(result.roles) || !Array.isArray(result.permissions) || !('membership' in result)) {
          throw new Error('Invalid account access response')
        }
        this.access = result
        this.accessStatus = 'success'
        if (!this.isMember) this.qr = null
        this.forumModerateAccess = result.permissions.includes('FORUM_MODERATE')
      } catch {
        if (revision !== this.accessRevision) return
        this.access = null
        this.qr = null
        this.accessStatus = 'error'
        this.forumModerateAccess = false
      }
    },
    async loadApplication() {
      if (!this.signedIn) return
      const revision = ++this.applicationRevision
      this.applicationStatus = 'loading'
      try {
        const result = await api.get<MembershipApplication>('/membership/applications/me')
        if (revision !== this.applicationRevision) return
        this.application = result
        this.applicationStatus = result ? 'success' : 'empty'
      } catch (error) {
        if (revision !== this.applicationRevision) return
        this.application = null
        this.applicationStatus = (error as ApiError).code === 'MEMBERSHIP_APPLICATION_NOT_FOUND' ? 'empty' : 'error'
      }
    },
    async loadPrivate() {
      this.initApi()
      if (!this.signedIn) return
      const session = this.sessionRevision
      const revision = ++this.privateRequestRevision
      const current = () => session === this.sessionRevision && revision === this.privateRequestRevision
      this.profileStatus = 'loading'
      this.ratingSummaryStatus = 'loading'
      this.ratingHistoryStatus = 'loading'
      this.notificationsStatus = 'loading'
      await Promise.allSettled([
        this.loadAccess(),
        api.get<User>('/users/me').then(result => {
          if (!current()) return
          this.me = result
          this.profileStatus = 'success'
        }, () => { if (current()) this.profileStatus = 'error' }),
        api.get<RatingAccount | null>('/ratings/me').then(result => {
          if (!current()) return
          this.rating = result
          this.ratingSummaryStatus = result ? 'success' : 'empty'
        }, error => {
          if (!current()) return
          this.rating = null
          this.ratingSummaryStatus = (error as ApiError).statusCode === 404 ? 'empty' : 'error'
        }),
        api.get<RatingLedger[]>('/ratings/me/history').then(rows => {
          if (!current()) return
          this.ratingHistory = rows || []
          this.ratingHistoryStatus = this.ratingHistory.length ? 'success' : 'empty'
        }, () => { if (current()) this.ratingHistoryStatus = 'error' }),
        api.get<AppNotification[]>('/notifications').then(rows => {
          if (!current()) return
          this.notifications = rows || []
          this.notificationsStatus = this.notifications.length ? 'success' : 'empty'
        }, () => { if (current()) this.notificationsStatus = 'error' }),
      ])
      if (current() && this.canApply) await this.loadApplication()
    },
    async register(phone: string, password: string, nickname: string) {
      await this.run(async () => {
        const tokens = await api.post<{ accessToken: string; refreshToken: string; expiresIn: number }>('/auth/register', { phone, password, nickname })
        this.logoutLocal()
        this.setTokens(tokens.accessToken, tokens.refreshToken)
      }, '注册成功，已登录')
    },
    async login(identifier: string, password: string) {
      await this.run(async () => {
        const tokens = await api.post<{ accessToken: string; refreshToken: string; expiresIn: number }>('/auth/login', { identifier, password })
        this.logoutLocal()
        this.setTokens(tokens.accessToken, tokens.refreshToken)
      }, '登录成功')
    },
    async logout() {
      const refreshToken = this.refreshToken
      this.logoutLocal()
      if (refreshToken) await api.post('/auth/logout', { refreshToken }).catch(() => undefined)
      this.success = '已退出登录'
    },
    async updateProfile(payload: { nickname: string; bio: string }, photoPath?: string) {
      await this.run(async () => {
        this.me = photoPath ? await api.uploadProfileAvatar<User>(photoPath, payload) : await api.put<User>('/users/me', payload)
      }, '资料已保存')
    },
    async applyMembership(payload: { realName: string; reason?: string }) {
      await this.run(async () => {
        const revision = ++this.applicationRevision
        const result = await api.post<MembershipApplication>('/membership/applications', payload)
        if (revision !== this.applicationRevision) return
        this.application = result
        this.applicationStatus = 'success'
      }, '已提交加入申请')
    },
    async generateQr() {
      await this.run(async () => {
        this.qr = await api.post('/membership/me/qr')
      }, '成员二维码已生成，60 秒内有效')
    },
    async createCompetition(payload: Record<string, unknown>) {
      this.initApi()
      return this.run(() => api.post<{ id: string }>('/admin/competitions', payload), '赛事草稿已保存')
    },
    async updateCompetition(id: string, payload: Record<string, unknown>) {
      await this.run(async () => {
        await api.put(`/admin/competitions/${id}`, payload)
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
    async loadArrangePreview(id?: string, seed = Date.now(), options = { groupCount: 1, method: 'RANDOM' }) {
      const targetId = id || this.selectedCompetitionId
      if (!targetId) return
      this.arrangePreviewStatus = 'loading'
      this.arrangeSeed = seed
      this.arrangeOptions = { ...options }
      this.error = ''
      try {
        this.arrangePreview = await api.get<ArrangePreview>(`/admin/competitions/${targetId}/arrangement-preview?seed=${seed}&groupCount=${options.groupCount}&method=${encodeURIComponent(options.method)}`)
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
        await api.post(`/admin/competitions/${targetId}/arrange`, { seed: this.arrangeSeed,
          ...this.arrangeOptions, fingerprint: this.arrangePreview?.fingerprint })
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
    async selectCompetition(id: string, management = false) {
      this.selectedCompetitionId = id
      await this.loadCompetitionDetail(id, management)
    },
    async loadCompetitionDetail(id?: string, management = false) {
      const targetId = id || this.selectedCompetitionId
      if (!targetId) return
      const revision = ++this.competitionDetailRevision
      const signedIn = this.signedIn
      const managesEntries = this.canManage || management
      this.scheduleStatus = 'loading'
      this.entriesStatus = managesEntries ? 'loading' : 'idle'
      this.myEntryStatus = signedIn ? 'loading' : 'idle'
      const [detail, schedule, entriesResult, myEntry] = await Promise.allSettled([
        api.get<Competition>(`${management ? '/admin' : ''}/competitions/${targetId}`),
        api.get<Match[]>(`/competitions/${targetId}/schedule`),
        managesEntries ? api.get<CompetitionEntry[]>(`/admin/competitions/${targetId}/entries`) : Promise.resolve([]),
        signedIn ? api.get<CompetitionEntry | null>(`/competitions/${targetId}/entries/me`) : Promise.resolve(null)
      ])
      if (revision !== this.competitionDetailRevision) return
      if (detail.status === 'rejected') {
        // The detail request is the anchor of this page: without it every sub-section is unusable,
        // so drop the previous competition and move the dependent sections into a retryable error,
        // otherwise they would stay on "loading" forever and block actions such as closing registration.
        this.selectedCompetition = null
        this.schedule = []
        this.entries = []
        this.myEntry = null
        this.scheduleStatus = 'error'
        this.entriesStatus = managesEntries ? 'error' : 'idle'
        this.myEntryStatus = signedIn ? 'error' : 'idle'
        throw detail.reason
      }
      this.selectedCompetition = detail.value
      this.schedule = schedule.status === 'fulfilled' ? schedule.value || [] : []
      this.scheduleStatus = schedule.status === 'rejected' ? 'error' : this.schedule.length ? 'success' : 'empty'
      this.entries = entriesResult.status === 'fulfilled' ? entriesResult.value || [] : []
      this.entriesStatus = entriesResult.status === 'rejected' ? 'error' : this.entries.length ? 'success' : 'empty'
      this.myEntry = myEntry.status === 'fulfilled' ? myEntry.value || null : null
      this.myEntryStatus = myEntry.status === 'rejected' ? 'error' : this.myEntry ? 'success' : 'empty'
      if (signedIn && myEntry.status === 'fulfilled') this.syncJoinedIds(targetId, ['APPROVED', 'PENDING'].includes(this.myEntry?.status || ''))
      this.selectedCompetitionId = targetId
    },
    /** 以服务端返回的本人报名记录为准，同步本地用于列表渲染的收藏式状态。 */
    syncJoinedIds(id: string, joined: boolean) {
      const contained = this.joinedCompetitionIds.includes(id)
      if (joined && !contained) this.joinedCompetitionIds = [...this.joinedCompetitionIds, id]
      if (!joined && contained) this.joinedCompetitionIds = this.joinedCompetitionIds.filter(item => item !== id)
      uni.setStorageSync('joinedCompetitionIds', this.joinedCompetitionIds)
    },
    async competitionCommand(action: 'publish' | 'close-registration' | 'arrange' | 'start' | 'enter-result-confirming' | 'finalize' | 'cancel', seed?: number, reason?: string) {
      const id = this.selectedCompetitionId
      if (!id) return
      await this.run(async () => {
        const body = action === 'arrange' ? { seed: seed ?? Date.now() } : action === 'cancel' ? { reason } : undefined
        await api.post(`/admin/competitions/${id}/${action}`, body)
        await this.loadCompetitionDetail(id, true).catch(() => undefined)
        await this.loadCompetitions().catch(() => undefined)
        if (action === 'finalize') await this.loadPrivate().catch(() => undefined)
      }, {
        publish: '已发布赛事',
        'close-registration': '报名已关闭',
        arrange: '赛程已生成',
        start: '赛事已开始',
        'enter-result-confirming': '已进入最终确认',
        finalize: '赛事已完成并结算',
        cancel: '赛事已取消'
      }[action])
    },
    async joinCompetition(id: string, examIdentity?: { realName: string; studentNumber: string }) {
      try {
        await this.run(async () => {
          await api.post(`/competitions/${id}/entries`, examIdentity)
          await this.loadCompetitionDetail(id).catch(() => this.syncJoinedIds(id, true))
        }, '报名成功，当前状态以赛事方审核结果为准')
      } catch (error) {
        // 服务端判定本人已有报名记录时，刷新本人报名状态，
        // 避免提示「你已经报名」的同时按钮仍停在「立即报名」。
        if ((error as ApiError).code === 'COMPETITION_ALREADY_REGISTERED') {
          const message = this.error
          await this.loadCompetitionDetail(id).catch(() => undefined)
          this.error = message
        }
        throw error
      }
    },
    async leaveCompetition(id: string) {
      await this.run(async () => {
        await api.delete(`/competitions/${id}/entries/me`)
        await this.loadCompetitionDetail(id).catch(() => this.syncJoinedIds(id, false))
      }, '已退出报名')
    },
    async createPlayPost(payload: Record<string, unknown>) {
      return this.run(async () => {
        const created = await api.post<{ id: string }>('/play-posts', payload)
        void this.loadPlayPosts().catch(() => undefined)
        return created
      }, '约球已发布')
    },
    async joinPlayPost(id: string) {
      await this.run(async () => {
        await api.post(`/play-posts/${id}/participants`)
        await this.loadPlayPosts().catch(() => undefined)
      }, '已加入约球')
    },
    async leavePlayPost(id: string) {
      await this.run(async () => {
        await api.delete(`/play-posts/${id}/participants/me`)
        await this.loadPlayPosts().catch(() => undefined)
      }, '已退出约球')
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
        await this.loadMarketPosts().catch(() => undefined)
      }, '已标记售出')
    },
    async loadForumPosts(page = 1, append = false) {
      if (append && this.forumPostsLoadingMore) return
      if (!append) this.forumPostsStatus = 'loading'
      else this.forumPostsLoadingMore = true
      try {
        const result = await api.get<PageResult<ForumPost>>(`/forum/posts?page=${page}&size=${FORUM_PAGE_SIZE}`)
        const items = result?.items || []
        this.forumPosts = append ? appendById(this.forumPosts, items) : items
        this.forumPostsPage = result?.page || page
        this.forumPostsPages = Math.max(1, result?.pages || 1)
        this.forumPostsStatus = this.forumPosts.length ? 'success' : 'empty'
      } catch (error) {
        if (!append) this.forumPostsStatus = 'error'
        console.error('[forum-posts] load failed', error)
        throw error
      } finally {
        this.forumPostsLoadingMore = false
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
        this.success = '举报已提交，可在本页查看处理状态'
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
        await this.loadForumReports(this.forumReportsFilter, this.forumReportsPage)
        await this.loadForumReportSummary()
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
