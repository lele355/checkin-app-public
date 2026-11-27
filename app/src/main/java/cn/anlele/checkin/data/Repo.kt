package cn.anlele.checkin.data

import kotlinx.serialization.Serializable
import cn.anlele.checkin.push.NotifyPlanDto
import cn.anlele.checkin.push.NotifySettingsDto
import cn.anlele.checkin.push.NotifySettingsReq

/**
 * 接口门面：路径与请求体都集中在这里，界面层只调函数、不拼 URL。
 * 新增一个功能时，先在这里加一行，再写界面 —— 避免路径字符串散落各处。
 */
object Repo {

    // ---------- 请求体 ----------
    @Serializable data class LoginReq(val username: String, val password: String, val device: String = "android")
    @Serializable data class PrefsReq(
        val theme: String? = null,
        val accent: String? = null,
        val tone: String? = null,
        val navHidden: List<String>? = null,
        /** 工作台布局：{pinned,order,hidden} 序列化后的字符串，与网页端同一个字段、同一份数据 */
        val dashboardLayout: String? = null,
        val displayName: String? = null,
        val email: String? = null,
        val signature: String? = null,
    )
    @Serializable data class PasswordReq(val oldPassword: String, val newPassword: String)
    @Serializable data class ScheduleReq(
        val title: String,
        val description: String = "",
        val startAt: String,
        val endAt: String? = null,
        val allDay: Boolean = false,
    )
    @Serializable data class MemoReq(val title: String, val content: String = "", val pinned: Boolean = false)
    @Serializable data class HabitReq(val name: String, val icon: String = "🌱")
    @Serializable data class ExpenseReq(
        val amount: Double,
        val type: String = "out",
        val category: String = "其他",
        val occurDate: String,
        val note: String = "",
    )
    @Serializable data class CourseReq(
        val name: String,
        val teacher: String = "",
        val location: String = "",
        val weekday: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weeksText: String = "1-16",
        val category: String = "other",
        /** 色板键；空串 = 改回「自动按课程名分配」（服务端把空串当作合法意图，不是「没传」） */
        val color: String = "",
    )
    @Serializable data class SlotReq(val s: String, val e: String)
    @Serializable data class SemesterReq(val name: String = "", val startDate: String = "")
    @Serializable data class CourseSettingsReq(val semesterStart: String? = null, val periods: List<SlotReq>? = null)
    @Serializable data class AnnivReq(val title: String, val date: String, val repeatYearly: Boolean = true, val note: String = "")
    @Serializable data class ContentReq(val content: String)
    @Serializable data class CoupleReq(val title: String, val startDate: String)
    @Serializable data class PeriodReq(val startDate: String, val endDate: String? = null, val note: String = "", val userId: Int? = null)   // userId：归属人（可给对方记）
    @Serializable data class AiSendReq(val text: String = "", val image: String? = null)
    @Serializable data class ExecReq(val msgId: Int, val actIndex: Int)
    @Serializable data class AccountReq(
        val displayName: String = "",
        val address: String,
        val provider: String = "custom",
        val imapHost: String = "",
        val imapPort: Int = 0,
        val smtpHost: String = "",
        val smtpPort: Int = 0,
        val authCode: String = "",
        // 同步范围（天 / 封）。0 = 跟全局默认
        val syncDays: Int = 0,
        val syncCount: Int = 0,
    )
    @Serializable data class AdminUserReq(
        val username: String = "",
        val displayName: String = "",
        val email: String = "",
        val roleId: Int,
        val isActive: Boolean = true,
        val password: String = "",
    )
    @Serializable data class ResetReq(val newPassword: String = "")
    @Serializable data class RoleReq(val name: String = "", val description: String = "", val permissions: List<String> = emptyList())
    @Serializable data class InviteReq(val note: String = "", val roleId: Int, val validDays: Int = 7)

    private fun body(v: kotlinx.serialization.json.JsonElement) = v.toString()

    private inline fun <reified T> enc(value: T, serializer: kotlinx.serialization.KSerializer<T>) =
        Api.json.encodeToString(serializer, value)

    // ---------- 认证 ----------
    suspend fun login(username: String, password: String): LoginResult =
        Api.post("/auth/login", enc(LoginReq(username, password), LoginReq.serializer()))

    suspend fun logout() {
        runCatching { Api.exec("POST", "/auth/logout") }
    }

    suspend fun me(): MeDto = Api.get("/me")

    @Serializable private data class MeWrap(val user: MeDto = MeDto())
    @Serializable private data class RemovedDto(val removed: Int = 0)

    suspend fun savePrefs(req: PrefsReq): MeDto =
        Api.put<MeWrap>("/me/prefs", enc(req, PrefsReq.serializer())).user

    /// 单独存工作台布局。别复用 savePrefs 传一堆 null：
    /// 服务端对 `null` 的语义是「这一项不改」，只传 dashboardLayout 才是干净的局部更新。
    suspend fun saveDashboardLayout(json: String): MeDto =
        savePrefs(PrefsReq(dashboardLayout = json))

    suspend fun changePassword(old: String, new: String): MeDto =
        Api.post<MeWrap>("/me/password", enc(PasswordReq(old, new), PasswordReq.serializer())).user

    // ---------- API 密钥（MCP / 外部集成） ----------
    suspend fun apiKeys(): ApiKeysWrap = Api.get("/keys")

    suspend fun createApiKey(req: ApiKeyCreateReq): ApiKeyCreated =
        Api.post("/keys", enc(req, ApiKeyCreateReq.serializer()))

    suspend fun revokeApiKey(id: Int) {
        Api.exec("POST", "/keys/$id/revoke")
    }

    // ---------- 工作台 ----------
    suspend fun dashboard(): DashboardDto = Api.get("/dashboard")
    suspend fun clearSample(): Int = Api.post<RemovedDto>("/dashboard/clear-sample").removed
    suspend fun dashboardCheckin(id: Int) { Api.exec("POST", "/dashboard/checkin/$id") }

    // ---------- 日程 ----------
    suspend fun schedules(from: String, to: String): ListDto<ScheduleDto> =
        Api.get("/schedules?from=$from&to=$to")

    suspend fun createSchedule(req: ScheduleReq): IdDto =
        Api.post("/schedules", enc(req, ScheduleReq.serializer()))

    suspend fun updateSchedule(id: Int, req: ScheduleReq): IdDto =
        Api.put("/schedules/$id", enc(req, ScheduleReq.serializer()))

    suspend fun deleteSchedule(id: Int) { Api.exec("DELETE", "/schedules/$id") }

    // ---------- 备忘 ----------
    suspend fun memos(q: String = ""): ListDto<MemoDto> =
        Api.get(if (q.isBlank()) "/memos" else "/memos?q=$q")

    suspend fun createMemo(req: MemoReq): IdDto = Api.post("/memos", enc(req, MemoReq.serializer()))
    suspend fun updateMemo(id: Int, req: MemoReq): IdDto = Api.put("/memos/$id", enc(req, MemoReq.serializer()))
    suspend fun togglePin(id: Int) { Api.exec("POST", "/memos/$id/pin") }
    /** 完成/取消完成（2026-11-03 站主定） */
    suspend fun toggleDone(id: Int) { Api.exec("POST", "/memos/$id/done") }
    suspend fun deleteMemo(id: Int) { Api.exec("DELETE", "/memos/$id") }

    // ---------- 打卡 ----------
    suspend fun habits(): ListDto<HabitDto> = Api.get("/habits")
    suspend fun createHabit(req: HabitReq): IdDto = Api.post("/habits", enc(req, HabitReq.serializer()))
    suspend fun updateHabit(id: Int, req: HabitReq): IdDto = Api.put("/habits/$id", enc(req, HabitReq.serializer()))
    suspend fun deleteHabit(id: Int) { Api.exec("DELETE", "/habits/$id") }
    suspend fun checkin(id: Int): HabitStatDto = Api.post("/habits/$id/checkin")
    suspend fun undoCheckin(id: Int): HabitStatDto = Api.delete("/habits/$id/checkin")

    // ---------- 记账 ----------
    /**
     * 记账列表：
     *  · 给 month（yyyy-MM）= 按月（默认，与以前一致）
     *  · 给 from/to（yyyy-MM-dd，含首尾）= 自定义时间范围，优先于 month
     *  · 给 q = 跨全部月份搜备注/分类/条目名（搜索不受范围限制）
     */
    suspend fun expenses(month: String = "", q: String = "", from: String = "", to: String = ""): ExpensesPageDto {
        val params = mutableListOf<String>()
        if (from.isNotBlank() && to.isNotBlank()) {
            params += "from=$from"
            params += "to=$to"
        } else if (month.isNotBlank()) {
            params += "month=$month"
        }
        if (q.isNotBlank()) {
            params += "q=" + java.net.URLEncoder.encode(q, "UTF-8")
        }
        return Api.get("/expenses?" + params.joinToString("&"))
    }
    suspend fun createExpense(req: ExpenseReq): IdDto = Api.post("/expenses", enc(req, ExpenseReq.serializer()))
    suspend fun updateExpense(id: Int, req: ExpenseReq): IdDto = Api.put("/expenses/$id", enc(req, ExpenseReq.serializer()))
    suspend fun deleteExpense(id: Int) { Api.exec("DELETE", "/expenses/$id") }

    // ---------- 记账条目（把几笔合成一个「条目」）----------
    @Serializable data class ExpenseGroupReq(val name: String = "", val ids: List<Int> = emptyList())
    @Serializable data class ExpenseGroupCreatedDto(val id: Int = 0, val name: String = "", val count: Int = 0)

    /** 条目详情：**全量明细**（不限当月），管理弹层靠它列出并移出任意一笔 */
    @Serializable data class ExpenseGroupDetailDto(
        val id: Int = 0,
        val name: String = "",
        val count: Int = 0,
        val totalIn: Double = 0.0,
        val totalOut: Double = 0.0,
        val items: List<ExpenseDto> = emptyList(),
    )

    suspend fun expenseGroupDetail(id: Int): ExpenseGroupDetailDto = Api.get("/expenses/groups/$id")

    /** 合并：至少 2 笔，名字必填（服务端也会校验一遍） */
    suspend fun createExpenseGroup(name: String, ids: List<Int>): ExpenseGroupCreatedDto =
        Api.post("/expenses/groups", enc(ExpenseGroupReq(name, ids), ExpenseGroupReq.serializer()))

    suspend fun renameExpenseGroup(id: Int, name: String): ExpenseGroupCreatedDto =
        Api.put("/expenses/groups/$id", enc(ExpenseGroupReq(name), ExpenseGroupReq.serializer()))

    /** 往已有条目里追加几笔（本期界面还没入口，接口先备着） */
    suspend fun addToExpenseGroup(id: Int, ids: List<Int>): ExpenseGroupCreatedDto =
        Api.post("/expenses/groups/$id/items", enc(ExpenseGroupReq(ids = ids), ExpenseGroupReq.serializer()))

    /** 把几笔移出条目（明细保留，退回成普通一笔） */
    suspend fun removeFromExpenseGroup(id: Int, ids: List<Int>): Unit =
        Api.exec("POST", "/expenses/groups/$id/items/remove",
            enc(ExpenseGroupReq(ids = ids), ExpenseGroupReq.serializer()))

    /** 解散条目：明细全都留着，只是不再归在这个名字下 */
    suspend fun dissolveExpenseGroup(id: Int) { Api.exec("DELETE", "/expenses/groups/$id") }

    /** 记账自定义分类：提交的是**全量列表**（服务端会去重 / 限长 / 限量后回存） */
    @Serializable data class ExpenseCategoriesReq(val categories: List<String> = emptyList())
    @Serializable data class ExpenseCategoriesDto(
        val categories: List<String> = emptyList(),
        val defaults: List<String> = emptyList(),
        val maxCount: Int = 24,
        val maxLen: Int = 8,
    )
    suspend fun expenseCategories(): ExpenseCategoriesDto = Api.get("/expenses/categories")
    suspend fun saveExpenseCategories(list: List<String>): ExpenseCategoriesDto =
        Api.put("/expenses/categories",
            enc(ExpenseCategoriesReq(list), ExpenseCategoriesReq.serializer()))

    // ---------- 课程表 ----------
    suspend fun courses(): CoursesPageDto = Api.get("/courses")
    suspend fun createCourse(req: CourseReq): IdDto = Api.post("/courses", enc(req, CourseReq.serializer()))
    suspend fun updateCourse(id: Int, req: CourseReq): IdDto = Api.put("/courses/$id", enc(req, CourseReq.serializer()))
    suspend fun deleteCourse(id: Int) { Api.exec("DELETE", "/courses/$id") }
    // ---------- 学期 ----------
    suspend fun semesters(): SemesterListDto = Api.get("/courses/semesters")
    suspend fun createSemester(name: String, startDate: String): IdDto =
        Api.post("/courses/semesters", enc(SemesterReq(name, startDate), SemesterReq.serializer()))
    suspend fun updateSemester(id: Int, name: String, startDate: String): IdDto =
        Api.put("/courses/semesters/$id", enc(SemesterReq(name, startDate), SemesterReq.serializer()))
    suspend fun switchSemester(id: Int) { Api.exec("POST", "/courses/semesters/$id/switch") }
    suspend fun deleteSemester(id: Int) { Api.exec("DELETE", "/courses/semesters/$id") }

    suspend fun saveCourseSettings(req: CourseSettingsReq) {
        Api.exec("PUT", "/courses/settings", enc(req, CourseSettingsReq.serializer()))
    }

    // ---------- 统计 ----------
    suspend fun stats(): StatsDto = Api.get("/stats")

    // ---------- 纪念日 ----------
    suspend fun anniversaries(): ListDto<AnnivDto> = Api.get("/anniversaries")
    suspend fun createAnniv(req: AnnivReq): IdDto = Api.post("/anniversaries", enc(req, AnnivReq.serializer()))
    suspend fun updateAnniv(id: Int, req: AnnivReq): IdDto = Api.put("/anniversaries/$id", enc(req, AnnivReq.serializer()))
    suspend fun deleteAnniv(id: Int) { Api.exec("DELETE", "/anniversaries/$id") }

    // ---------- 留言板 ----------
    suspend fun board(before: Int = 0): BoardPageDto =
        Api.get(if (before > 0) "/board?before=$before" else "/board")

    suspend fun postBoard(text: String): IdDto = Api.post("/board", enc(ContentReq(text), ContentReq.serializer()))
    suspend fun deleteBoard(id: Int) { Api.exec("DELETE", "/board/$id") }

    // ---------- 情侣空间 ----------
    suspend fun couple(): CouplePageDto = Api.get("/couples")

    // ---- 情侣大类：心情 / 排便（2026-11-02 站主规划，双方互见） ----
    @Serializable data class MoodReq(val date: String? = null, val mood: Int, val note: String? = null, val userId: Int? = null)
    suspend fun moods(month: String): MoodListDto = Api.get("/couple/moods?month=$month")
    suspend fun setMood(req: MoodReq): IdDto = Api.put("/couple/mood", enc(req, MoodReq.serializer()))
    suspend fun deleteMood(date: String, userId: Int? = null) {
        Api.exec("DELETE", "/couple/mood?date=$date" + (userId?.let { "&userId=$it" } ?: ""))
    }
    @Serializable data class PoopReq(val at: String? = null, val note: String? = null, val userId: Int? = null)
    suspend fun poops(month: String): PoopListDto = Api.get("/couple/poops?month=$month")
    suspend fun tapPoop(req: PoopReq = PoopReq()): IdDto = Api.post("/couple/poop", enc(req, PoopReq.serializer()))
    suspend fun deletePoop(id: Int) { Api.exec("DELETE", "/couple/poop/$id") }
    @Serializable data class AskReq(val content: String, val toUserId: Int? = null)
    @Serializable data class AnswerReq(val content: String)
    suspend fun questions(status: String = "all", month: String? = null, page: Int = 1): QuestionListDto =
        Api.get("/couple/questions?status=$status" + (month?.let { "&month=$it" } ?: "") + "&page=$page")
    suspend fun ask(req: AskReq): IdDto = Api.post("/couple/question", enc(req, AskReq.serializer()))
    suspend fun answerQuestion(id: Int, req: AnswerReq): IdDto = Api.post("/couple/question/$id/answer", enc(req, AnswerReq.serializer()))
    suspend fun deleteQuestion(id: Int) { Api.exec("DELETE", "/couple/question/$id") }
    suspend fun summaries(): SummaryListDto = Api.get("/couple/summaries")
    suspend fun generateSummary(): IdDto = Api.post("/couple/summary", "")
    suspend fun saveCouple(req: CoupleReq) { Api.exec("PUT", "/couples/setting", enc(req, CoupleReq.serializer())) }
    suspend fun postNote(text: String): IdDto = Api.post("/couples/notes", enc(ContentReq(text), ContentReq.serializer()))
    suspend fun deleteNote(id: Int) { Api.exec("DELETE", "/couples/notes/$id") }

    // ---------- 经期 ----------
    suspend fun period(): PeriodPageDto = Api.get("/period")
    suspend fun createPeriod(req: PeriodReq): IdDto = Api.post("/period", enc(req, PeriodReq.serializer()))
    suspend fun updatePeriod(id: Int, req: PeriodReq): IdDto = Api.put("/period/$id", enc(req, PeriodReq.serializer()))
    suspend fun deletePeriod(id: Int) { Api.exec("DELETE", "/period/$id") }

    // ---------- 提醒 ----------
    suspend fun reminders(): RemindersDto = Api.get("/reminders")

    // ---------- AI ----------
    suspend fun aiMessages(): AiPageDto = Api.get("/ai/messages", cache = false)
    suspend fun aiSend(text: String, image: String? = null): AiPageDto =
        Api.post("/ai/send", enc(AiSendReq(text, image), AiSendReq.serializer()))
    suspend fun aiExecute(msgId: Int, index: Int): MsgDto =
        Api.post("/ai/execute", enc(ExecReq(msgId, index), ExecReq.serializer()))
    suspend fun aiDismiss(msgId: Int) { Api.exec("POST", "/ai/dismiss", enc(ExecReq(msgId, 0), ExecReq.serializer())) }
    suspend fun aiClear() { Api.exec("POST", "/ai/clear") }

    // ---------- 邮件 ----------
    suspend fun emailAccounts(): EmailAccountsDto = Api.get("/email/accounts")
    suspend fun emailProviders(): ProvidersDto = Api.get("/email/providers")
    suspend fun saveEmailAccount(req: AccountReq, id: Int = 0): IdDto =
        if (id == 0) Api.post("/email/accounts", enc(req, AccountReq.serializer()))
        else Api.put("/email/accounts/$id", enc(req, AccountReq.serializer()))
    suspend fun deleteEmailAccount(id: Int) { Api.exec("DELETE", "/email/accounts/$id") }
    @Serializable data class MarkAllReadReq(val accountId: Int = 0, val fromAddress: String = "")
    suspend fun emailGroups(account: Int = 0): EmailGroupListDto =
        Api.get("/email/messages/grouped?account=$account")
    suspend fun markAllEmailRead(account: Int = 0, from: String = "") {
        Api.exec("POST", "/email/messages/mark-all-read",
            enc(MarkAllReadReq(account, from), MarkAllReadReq.serializer()))
    }
    suspend fun emails(accountId: Int = 0, before: Int = 0): MailListDto {
        val qs = buildList {
            if (accountId > 0) add("account=$accountId")
            if (before > 0) add("before=$before")
        }
        return Api.get("/email/messages" + if (qs.isEmpty()) "" else "?" + qs.joinToString("&"))
    }
    suspend fun emailDetail(id: Int): MailDetailDto = Api.get("/email/messages/$id")
    suspend fun syncEmail(accountId: Int = 0): SyncAllDto =
        Api.post(if (accountId > 0) "/email/sync?account=$accountId" else "/email/sync")

    // ---------- 管理 ----------
    suspend fun adminUsers(): AdminUsersDto = Api.get("/admin/users")
    suspend fun createUser(req: AdminUserReq): IdDto = Api.post("/admin/users", enc(req, AdminUserReq.serializer()))
    suspend fun updateUser(id: Int, req: AdminUserReq): IdDto = Api.put("/admin/users/$id", enc(req, AdminUserReq.serializer()))
    suspend fun resetPassword(id: Int): PasswordDto =
        Api.post("/admin/users/$id/reset", enc(ResetReq(), ResetReq.serializer()))
    suspend fun deleteUser(id: Int) { Api.exec("DELETE", "/admin/users/$id") }

    suspend fun roles(): RolesDto = Api.get("/admin/roles")
    suspend fun createRole(req: RoleReq): IdDto = Api.post("/admin/roles", enc(req, RoleReq.serializer()))
    suspend fun updateRole(id: Int, req: RoleReq): IdDto = Api.put("/admin/roles/$id", enc(req, RoleReq.serializer()))
    suspend fun deleteRole(id: Int) { Api.exec("DELETE", "/admin/roles/$id") }

    suspend fun invites(): InvitesDto = Api.get("/admin/invitations")
    suspend fun createInvite(req: InviteReq): IdDto = Api.post("/admin/invitations", enc(req, InviteReq.serializer()))
    suspend fun revokeInvite(id: Int) { Api.exec("POST", "/admin/invitations/$id/revoke") }

    // ---------- 通知（本地提醒计划 + 设置） ----------
    suspend fun notifyPlan(days: Int = 14): NotifyPlanDto =
        Api.get("/notify/plan?days=$days", cache = false)

    suspend fun notifySettings(): NotifySettingsDto = Api.get("/notify/settings")

    suspend fun saveNotifySettings(req: NotifySettingsReq): NotifySettingsDto =
        Api.put("/notify/settings", Api.json.encodeToString(NotifySettingsReq.serializer(), req))

    // ---------- 导出 / 版本 ----------
    /**
     * 导出 JSON（存文件/分享）。
     *  · modules 为空 = 全部模块；给清单就只导勾选的（schedules/memos/habits/courses/
     *    expenses/anniversaries/period/board）
     *  · from/to 为空 = 不限时间；给了就按范围截（含首尾两天）
     * 服务端保证：只要导了记账，条目定义（expenseGroups）就跟着一起走，不会被时间范围切掉。
     */
    suspend fun exportAll(modules: List<String> = emptyList(), from: String = "", to: String = ""): ExportDto {
        val params = mutableListOf<String>()
        if (modules.isNotEmpty()) params += "modules=" + modules.joinToString(",")
        if (from.isNotBlank()) params += "from=$from"
        if (to.isNotBlank()) params += "to=$to"
        return Api.get("/export/all" + if (params.isEmpty()) "" else "?" + params.joinToString("&"), cache = false)
    }
    @Serializable data class RegisterReq(
        val code: String,
        val username: String,
        val displayName: String = "",
        val password: String,
    )
    /** 自助注册（App 内，不跳网页） */
    suspend fun register(req: RegisterReq): IdDto =
        Api.post("/auth/register", enc(req, RegisterReq.serializer()))

    // ---------- 小游戏（五子棋） ----------
    /**
     * 建房。side = 我执哪一方（1 黑先 / 2 白后）；
     * 后面四个是「这一局」的覆盖值，null = 用我账号里的默认设置。
     */
    @Serializable data class GameCreateReq(
        val side: Int = 1,
        val opponent: String = "friend",
        val aiLevel: Int? = null,
        val size: Int? = null,
        val forbidden: Boolean? = null,
        val moveTimeoutSec: Int? = null,
        val totalTimeoutSec: Int? = null,
        /** 军旗玩法：open=明棋 / dark=暗棋 / fanqi=翻棋（缺省 = dark 现状兼容） */
        val mode: String? = null,
    )
    @Serializable data class GameJoinReq(val code: String)
    @Serializable data class GameMoveReq(val x: Int, val y: Int)
    @Serializable data class GameFromToReq(val fx: Int, val fy: Int, val tx: Int, val ty: Int)
    @Serializable data class GameScoreReq(val score: Int)

    /** 单游戏杂项设置的响应：规则默认值 + 可选档位 */
    @Serializable
    data class GameRuleSettingsDto(
        val rules: GameRuleDefaultsDto = GameRuleDefaultsDto(),
        val sizeOptions: List<Int> = emptyList(),
        val moveTimeoutOptions: List<Int> = emptyList(),
        val totalTimeoutOptions: List<Int> = emptyList(),
        /** 军旗模式可选值：open=明棋 / dark=暗棋 / fanqi=翻棋 */
        val modeOptions: List<String> = emptyList(),
    )

    // ---------------- 游戏入口：目录 + 游戏总设置 ----------------
    /** 入口第一屏：有哪些小游戏 */
    suspend fun gameCatalog(): GameCatalogDto = Api.get("/games", cache = false)

    /** 游戏总设置（显示偏好）：不进房间、不上服务端判定 */
    suspend fun gameDisplay(): GameDisplayDto = Api.get("/games/settings", cache = false)

    suspend fun saveGameDisplay(d: GameDisplayDto): GameDisplayDto =
        Api.put("/games/settings", enc(d, GameDisplayDto.serializer()))

    // ---------------- 单游戏：杂项设置 / 大厅 / 对局 ----------------
    /** 这个游戏的规则默认值（建房时快照进房间） */
    suspend fun gameRules(gameKey: String = "gomoku"): GameRuleSettingsDto =
        Api.get("/games/$gameKey/settings", cache = false)

    suspend fun saveGameRules(gameKey: String, r: GameRuleDefaultsDto): GameRuleDefaultsDto =
        Api.put("/games/$gameKey/settings", enc(r, GameRuleDefaultsDto.serializer()))

    /** 可走提示按需（QA §3-P1）：选中单子才拉，{"x,y": [[tx,ty],…]} */
    suspend fun gameHints(gameKey: String, id: Int, fx: Int, fy: Int): Map<String, List<List<Int>>> =
        Api.get("/games/$gameKey/rooms/$id/hints?fx=$fx&fy=$fy", cache = false)

    /** 重建换房（走查表 §3）：ask 发起 / vote 表态 / execute 建新关旧 / cancel 取消 */
    @Serializable
    data class RebuildReq(val action: String, val accept: Boolean? = null, val newRoomId: Int? = null)

    @Serializable
    data class RebuildResp(
        val ready: Boolean? = null,
        val pending: Boolean? = null,
        val accepted: Boolean? = null,
        val canceled: Boolean? = null,
        val id: Int? = null,
    )

    suspend fun gameRebuild(gameKey: String, id: Int, req: RebuildReq): RebuildResp =
        Api.post("/games/$gameKey/rooms/$id/rebuild", enc(req, RebuildReq.serializer()))

    /** 大厅：等待中的房间 + 我参与的对局。**不吃离线快照** —— 过期局面比空列表更误导 */
    suspend fun gameLobby(gameKey: String = "gomoku"): GameLobbyDto =
        Api.get("/games/$gameKey/rooms", cache = false)

    suspend fun createGame(
        side: Int,
        opponent: String = "friend",
        aiLevel: Int? = null,
        size: Int? = null,
        forbidden: Boolean? = null,
        moveTimeoutSec: Int? = null,
        totalTimeoutSec: Int? = null,
        gameKey: String = "gomoku",
        mode: String? = null,
    ): GameCreateDto = Api.post(
        "/games/$gameKey/rooms",
        enc(
            GameCreateReq(side, opponent, aiLevel, size, forbidden, moveTimeoutSec, totalTimeoutSec, mode),
            GameCreateReq.serializer(),
        ),
    )

    suspend fun joinGameByCode(code: String): IdDto =
        Api.post("/games/join", enc(GameJoinReq(code), GameJoinReq.serializer()))

    suspend fun joinGame(id: Int, gameKey: String = "gomoku"): IdDto =
        Api.post("/games/$gameKey/rooms/$id/join")

    /** 轮询用：1.2 秒一次，绝不能走快照（会每轮写一次磁盘） */
    suspend fun game(id: Int, gameKey: String = "gomoku"): GameRoomDto =
        Api.get("/games/$gameKey/rooms/$id", cache = false)

    suspend fun gameMove(id: Int, x: Int, y: Int, gameKey: String = "gomoku"): GameRoomDto =
        Api.post("/games/$gameKey/rooms/$id/move", enc(GameMoveReq(x, y), GameMoveReq.serializer()))

    /** 象棋/斗兽棋/军旗：起点+终点两段式走子 */
    suspend fun gameMoveFromTo(id: Int, fx: Int, fy: Int, tx: Int, ty: Int, gameKey: String): GameRoomDto =
        Api.post("/games/$gameKey/rooms/$id/move", enc(GameFromToReq(fx, fy, tx, ty), GameFromToReq.serializer()))

    // ---------------- 军旗明棋布阵 ----------------
    @Serializable data class GameDeployPieceReq(val x: Int = 0, val y: Int = 0, val rank: String = "")
    @Serializable data class GameDeployReq(val random: Boolean = false, val pieces: List<GameDeployPieceReq>? = null)

    /** 军旗明棋布阵提交：{random:true} 或 {pieces:[{x,y,rank}×25]} */
    suspend fun deployGame(id: Int, req: GameDeployReq, gameKey: String = "armychess"): GameRoomDto =
        Api.post("/games/$gameKey/rooms/$id/deploy", enc(req, GameDeployReq.serializer()))

    suspend fun gameResign(id: Int, gameKey: String = "gomoku"): GameRoomDto =
        Api.post("/games/$gameKey/rooms/$id/resign")

    suspend fun gameRematch(id: Int, gameKey: String = "gomoku"): GameRoomDto =
        Api.post("/games/$gameKey/rooms/$id/rematch")

    suspend fun gameLeave(id: Int, gameKey: String = "gomoku") {
        Api.exec("POST", "/games/$gameKey/rooms/$id/leave")
    }

    /** 教程正文：[{title, paras[]}] */
    @Serializable data class GameTutorialSection(val title: String = "", val paras: List<String> = emptyList())
    suspend fun gameTutorial(gameKey: String): List<GameTutorialSection> =
        Api.get("/games/$gameKey/tutorial", cache = false)

    /** 单机记分：上报最高分（服务端幂等 max），返回 bestScore/rank */
    suspend fun submitScore(gameKey: String, score: Int): GameScoreDto =
        Api.post("/games/$gameKey/score", enc(GameScoreReq(score), GameScoreReq.serializer()))

    /** 排行榜：前 10 + 我的最高分/名次 */
    suspend fun leaderboard(gameKey: String): LeaderboardDto =
        Api.get("/games/$gameKey/leaderboard", cache = false)

    suspend fun version(): VersionDto = Api.get("/app/version")
    suspend fun changelog(): ChangelogDto = Api.get("/app/changelog")

    // ---------- 健康（mi-health-bridge 接入，2026-11-21） ----------
    suspend fun healthBindings(): List<HealthBindingDto> =
        Api.get<HealthBindingsWrap>("/health/bindings", cache = false).items

    suspend fun healthStartBind(): HealthQrDto = Api.post("/health/bindings/qr")

    suspend fun healthBindStatus(id: Int): HealthBindStatusDto =
        Api.get("/health/bindings/$id/status", cache = false)

    suspend fun healthRename(id: Int, displayName: String?, ownerName: String?) {
        Api.exec("PATCH", "/health/bindings/$id",
            Api.json.encodeToString(HealthRenameReq.serializer(), HealthRenameReq(displayName, ownerName)))
    }

    suspend fun healthUnbind(id: Int) { Api.exec("DELETE", "/health/bindings/$id") }

    suspend fun healthDaily(from: String, to: String, binding: Int? = null): HealthDailyWrap {
        val b = binding?.let { "&binding=$it" } ?: ""
        return Api.get("/health/daily?from=$from&to=$to$b", cache = false)
    }

    suspend fun healthSync() { Api.exec("POST", "/health/sync") }

    suspend fun healthHourly(date: String, binding: Int? = null): HealthHourlyWrap {
        val b = binding?.let { "&binding=$it" } ?: ""
        return Api.get("/health/hourly?date=$date$b", cache = false)
    }

    suspend fun healthWeights(from: String, to: String): HealthWeightWrap =
        Api.get("/health/weight?from=$from&to=$to", cache = false)

    suspend fun healthWeightSave(date: String, weightKg: Double) {
        Api.exec("POST", "/health/weight",
            Api.json.encodeToString(HealthWeightReq.serializer(), HealthWeightReq(date, weightKg)))
    }
}

@Serializable
data class HealthRenameReq(val displayName: String? = null, val ownerName: String? = null)

@Serializable
data class HealthWeightReq(val date: String = "", val weightKg: Double = 0.0)
