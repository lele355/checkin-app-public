package cn.anlele.checkin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.anlele.checkin.AppVm
import cn.anlele.checkin.data.bank.AnswerState
import cn.anlele.checkin.data.bank.BankManifest
import cn.anlele.checkin.data.bank.BankQuery
import cn.anlele.checkin.data.bank.BankRepo
import cn.anlele.checkin.data.bank.PracticeRepo
import cn.anlele.checkin.data.bank.PracticeStats
import cn.anlele.checkin.data.bank.QStat
import cn.anlele.checkin.data.bank.Question
import cn.anlele.checkin.ui.components.AppCard
import cn.anlele.checkin.ui.components.AppChip
import cn.anlele.checkin.ui.components.EmptyState
import cn.anlele.checkin.ui.components.HDivider
import cn.anlele.checkin.ui.components.PageHeader
import cn.anlele.checkin.ui.components.PrimaryButton
import cn.anlele.checkin.ui.components.SecondaryButton
import cn.anlele.checkin.ui.components.SectionTitle
import cn.anlele.checkin.ui.components.pressable
import cn.anlele.checkin.ui.theme.buttonShape
import cn.anlele.checkin.ui.theme.cardShape
import cn.anlele.checkin.ui.theme.chipShape
import cn.anlele.checkin.ui.theme.palette
import kotlinx.coroutines.launch

/**
 * 刷题模块（2026-12-02）。
 *
 * 题库以「整包」形式下载到本机，之后做题、判分、错题、统计全部离线完成 ——
 * 服务器只承担一次 90 KB 的包分发和一次 <1 KB 的版本探测。
 *
 * 页面：首页 → 组卷 → 答题 → 结果，另一条线是错题本。
 */
class PracticeSession(
    val questions: List<Question>,
    val label: String,
) {
    val answers = mutableStateMapOf<String, AnswerState>()
    var index by mutableStateOf(0)
    val startedAt = System.currentTimeMillis()
    var itemStart = System.currentTimeMillis()

    fun answerOf(qid: String): AnswerState = answers[qid] ?: AnswerState()
}

private const val PAGE_HOME = 0
private const val PAGE_SETUP = 1
private const val PAGE_RUN = 2
private const val PAGE_RESULT = 3
private const val PAGE_WRONG = 4

@Composable
fun PracticeScreen(vm: AppVm, setModuleBack: ((() -> Boolean)?) -> Unit = {}) {
    val p = palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var page by remember { mutableStateOf(PAGE_HOME) }
    var session by remember { mutableStateOf<PracticeSession?>(null) }

    var manifest by remember { mutableStateOf<BankManifest?>(null) }
    var remote by remember { mutableStateOf<BankManifest?>(null) }
    var installed by remember { mutableStateOf<String?>(null) }
    var questions by remember { mutableStateOf<List<Question>>(emptyList()) }
    var qstats by remember { mutableStateOf<Map<String, QStat>>(emptyMap()) }
    var stats by remember { mutableStateOf(PracticeStats()) }

    var installing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var progressText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }

    // 组卷条件
    var types by remember { mutableStateOf(setOf("choice", "blank", "judge", "essay")) }
    var yearPick by remember { mutableStateOf(0) }   // 0 全部 1 近5年 2 近3年
    var count by remember { mutableStateOf(20) }

    suspend fun reload() {
        installed = BankRepo.installedVersion(ctx)
        manifest = BankRepo.manifest(ctx)
        questions = BankRepo.questions(ctx)
        qstats = PracticeRepo.load(ctx)
        stats = PracticeRepo.stats(ctx)
        remote = BankRepo.remote()
        loading = false
    }

    LaunchedEffect(Unit) { reload() }

    LaunchedEffect(page) {
        setModuleBack {
            when (page) {
                PAGE_HOME -> false
                PAGE_RUN, PAGE_RESULT -> { page = PAGE_HOME; true }
                else -> { page = PAGE_HOME; true }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { setModuleBack(null) }
    }

    fun startSession(list: List<Question>, label: String) {
        if (list.isEmpty()) {
            vm.toast("这个范围里没有题目")
            return
        }
        session = PracticeSession(list, label)
        page = PAGE_RUN
    }

    fun buildList(scopeKind: BankQuery.Scope, random: Boolean): List<Question> {
        val maxYear = questions.maxOfOrNull { it.year } ?: 2021
        val minYear = when (yearPick) {
            1 -> maxYear - 4
            2 -> maxYear - 2
            else -> 0
        }
        var pool = questions.filter { it.type in types && it.year >= minYear && it.year <= maxYear }

        pool = when (scopeKind) {
            BankQuery.Scope.Wrong -> pool.filter { qstats[it.id]?.wrong == true }
            BankQuery.Scope.Starred -> pool.filter { qstats[it.id]?.starred == true }
            else -> pool
        }

        val ordered = if (random) {
            // 简答题最多占 1/5：不判分的题连着来会很累
            val (essay, other) = pool.partition { it.isEssay }
            val maxEssay = (count / 5).coerceAtLeast(1)
            val takeEssay = essay.shuffled().take(minOf(essay.size, maxEssay))
            (other.shuffled().take(count - takeEssay.size) + takeEssay).shuffled()
        } else {
            pool.sortedWith(compareBy({ it.year }, { it.no }))
        }

        return ordered.take(count)
    }

    suspend fun record(q: Question, st: AnswerState) {
        if (!q.graded) {
            PracticeRepo.markViewed(ctx, q.id)
        } else if (st.ok != null) {
            PracticeRepo.record(ctx, q.id, st.ok, st.picked, st.ms)
        }
        qstats = PracticeRepo.load(ctx)
        stats = PracticeRepo.stats(ctx)
    }

    fun install(m: BankManifest) {
        if (installing) return
        scope.launch {
            installing = true
            progress = 0f
            progressText = "准备下载"
            try {
                BankRepo.install(ctx, m) { f, text ->
                    progress = f
                    progressText = text
                }
                reload()
                vm.toast("题库已就绪，可以离线刷题了")
            } catch (e: Exception) {
                vm.toast(e.message ?: "下载失败，请重试")
            } finally {
                installing = false
                progress = 0f
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (page) {
            PAGE_HOME -> PracticeHome(
                loading = loading,
                manifest = manifest,
                remote = remote,
                installed = installed,
                stats = stats,
                wrongCount = qstats.count { it.value.wrong },
                starredCount = qstats.count { it.value.starred },
                totalCount = questions.size,
                installing = installing,
                progress = progress,
                progressText = progressText,
                onInstall = { m -> install(m) },
                onSetup = { page = PAGE_SETUP },
                onQuick = { scopeKind, random ->
                    val list = buildList(scopeKind, random)
                    val label = when (scopeKind) {
                        BankQuery.Scope.Wrong -> "错题重做"
                        BankQuery.Scope.Starred -> "收藏夹"
                        else -> if (random) "随机 $count 题" else "顺序刷"
                    }
                    startSession(list, label)
                },
                onWrongBook = { page = PAGE_WRONG },
            )

            PAGE_SETUP -> PracticeSetup(
                types = types,
                onTypes = { types = it },
                yearPick = yearPick,
                onYear = { yearPick = it },
                count = count,
                onCount = { count = it },
                hitCount = buildList(BankQuery.Scope.All, false).size,
                onBack = { page = PAGE_HOME },
                onStart = { startSession(buildList(BankQuery.Scope.All, true), "练习") },
            )

            PAGE_RUN -> {
                val s = session
                if (s == null) page = PAGE_HOME else PracticeRunScreen(
                    vm = vm,
                    session = s,
                    onExit = { page = PAGE_HOME },
                    onFinish = { page = PAGE_RESULT },
                    onAnswer = { q, st -> scope.launch { record(q, st) } },
                    onStar = { q, on -> scope.launch { PracticeRepo.setStar(ctx, q.id, on); qstats = PracticeRepo.load(ctx) } },
                )
            }

            PAGE_RESULT -> {
                val s = session
                if (s == null) page = PAGE_HOME else PracticeResultScreen(
                    session = s,
                    onAgain = { page = PAGE_SETUP },
                    onWrong = {
                        val wrong = s.questions.filter { it.graded && s.answerOf(it.id).ok == false }
                        startSession(wrong, "错题重做")
                    },
                    onHome = { page = PAGE_HOME },
                )
            }

            PAGE_WRONG -> PracticeWrongBook(
                questions = questions,
                qstats = qstats,
                onBack = { page = PAGE_HOME },
                onDismiss = { q ->
                    scope.launch {
                        PracticeRepo.dismiss(ctx, q.id)
                        qstats = PracticeRepo.load(ctx)
                        vm.toast("已移出错题本")
                    }
                },
                onRedo = { list -> startSession(list, "错题重做") },
            )
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在读取本地题库…", fontSize = 13.sp, color = p.textSub)
            }
        }
    }
}

// ---------------------------------------------------------------- 首页

@Composable
private fun PracticeHome(
    loading: Boolean,
    manifest: BankManifest?,
    remote: BankManifest?,
    installed: String?,
    stats: PracticeStats,
    wrongCount: Int,
    starredCount: Int,
    totalCount: Int,
    installing: Boolean,
    progress: Float,
    progressText: String,
    onInstall: (BankManifest) -> Unit,
    onSetup: () -> Unit,
    onQuick: (BankQuery.Scope, Boolean) -> Unit,
    onWrongBook: () -> Unit,
) {
    val p = palette
    val hasBank = installed != null && totalCount > 0
    val update = remote != null && installed != null && remote.version != installed

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            PageHeader(
                title = "刷题",
                subtitle = manifest?.title?.ifBlank { null } ?: "长安大学 809 机械设计",
            )
        }

        // ---------------- 题库卡 ----------------
        item {
            AppCard(padding = PaddingValues(16.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            manifest?.title ?: "长安大学 809 机械设计",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.text,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (hasBank) "已下载" else "待下载",
                            fontSize = 10.5.sp,
                            color = if (hasBank) p.accent else p.textWeak,
                            modifier = Modifier
                                .border(1.dp, if (hasBank) p.accent.copy(alpha = .45f) else p.border, p.chipShape())
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (manifest != null) {
                            "${manifest.questionCount} 题 · ${manifest.sizeText} · ${manifest.years.size} 年"
                        } else if (remote != null) {
                            "${remote.questionCount} 题 · ${remote.sizeText} · ${remote.years.size} 年"
                        } else {
                            "需要联网下载一次，之后可离线使用"
                        },
                        fontSize = 11.5.sp,
                        color = p.textWeak,
                    )

                    Spacer(Modifier.height(12.dp))
                    HDivider()
                    Spacer(Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "v${installed ?: remote?.version ?: "—"}",
                            fontSize = 11.5.sp,
                            color = p.textWeak,
                        )
                        Spacer(Modifier.weight(1f))
                        if (hasBank && !update) {
                            Text("已是最新", fontSize = 11.5.sp, color = p.textWeak)
                        }
                    }

                    if (installing) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = p.accent,
                            trackColor = p.border,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth()) {
                            Text(progressText, fontSize = 11.sp, color = p.textWeak)
                            Spacer(Modifier.weight(1f))
                            Text("${(progress * 100).toInt()}%", fontSize = 11.sp, color = p.accent)
                        }
                    } else if (!hasBank) {
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton(
                            text = remote?.let { "下载题库 · ${it.sizeText}" } ?: "下载题库",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = remote != null,
                        ) {
                            remote?.let(onInstall)
                        }
                        if (remote == null) {
                            Spacer(Modifier.height(8.dp))
                            Text("现在没有网络，连上网后这里会变成「下载」按钮", fontSize = 11.sp, color = p.textWeak)
                        }
                    } else if (update) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "有新版本 v${remote!!.version}" + (remote.changelog.takeIf { it.isNotBlank() }?.let { "：$it" } ?: ""),
                            fontSize = 11.5.sp,
                            color = p.textSub,
                        )
                        Spacer(Modifier.height(10.dp))
                        SecondaryButton(text = "更新题库", modifier = Modifier.fillMaxWidth()) { onInstall(remote) }
                    }
                }
            }
        }

        // ---------------- 快捷开始 ----------------
        item { SectionTitle("快捷开始") }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickTile(
                    title = "顺序刷",
                    hint = if (hasBank) "从 ${questionsFirstYear(manifest)} 年第 1 题" else "下载题库后可用",
                    enabled = hasBank,
                    modifier = Modifier.weight(1f),
                ) { onQuick(BankQuery.Scope.All, false) }

                QuickTile(
                    title = "随机 20 题",
                    hint = if (hasBank) "全题库随机抽取" else "下载题库后可用",
                    enabled = hasBank,
                    modifier = Modifier.weight(1f),
                ) { onQuick(BankQuery.Scope.All, true) }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickTile(
                    title = "错题重做",
                    hint = if (wrongCount > 0) "$wrongCount 道待消化" else "还没有错题",
                    enabled = hasBank && wrongCount > 0,
                    modifier = Modifier.weight(1f),
                ) { onQuick(BankQuery.Scope.Wrong, true) }

                QuickTile(
                    title = "收藏夹",
                    hint = if (starredCount > 0) "$starredCount 道重点题" else "还没有收藏",
                    enabled = hasBank && starredCount > 0,
                    modifier = Modifier.weight(1f),
                ) { onQuick(BankQuery.Scope.Starred, true) }
            }
        }

        item {
            SecondaryButton(text = "自定义组卷", modifier = Modifier.fillMaxWidth(), enabled = hasBank) { onSetup() }
        }

        // ---------------- 我的数据 ----------------
        item { SectionTitle("我的数据", trailing = {
            Text("近 7 天", fontSize = 11.sp, color = p.textWeak)
        }) }

        item {
            AppCard(padding = PaddingValues(16.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth()) {
                        StatCell("${stats.accuracy}%", "正确率", Modifier.weight(1f))
                        StatCell("${stats.attempts}", "累计做题", Modifier.weight(1f))
                        StatCell("${stats.wrong}", "错题", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(14.dp))
                    SparkBars(stats.last7)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text("连续 ${stats.streak} 天", fontSize = 11.sp, color = p.textWeak)
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (stats.attempts == 0) "从第一题开始" else "继续保持",
                            fontSize = 11.sp,
                            color = p.textWeak,
                        )
                    }
                }
            }
        }

        item {
            SecondaryButton(
                text = if (wrongCount > 0) "打开错题本 · $wrongCount" else "打开错题本",
                modifier = Modifier.fillMaxWidth(),
                enabled = hasBank,
            ) { onWrongBook() }
        }

        item { Spacer(Modifier.height(6.dp)) }
    }
}

private fun questionsFirstYear(m: BankManifest?): String =
    m?.years?.minOrNull()?.toString() ?: "2002"

@Composable
private fun QuickTile(
    title: String,
    hint: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = palette
    Column(
        modifier
            .background(p.card, p.cardShape())
            .border(1.dp, p.border, p.cardShape())
            .then(if (enabled) Modifier.pressable(onClick) else Modifier)
            .padding(14.dp),
    ) {
        Text(
            title,
            fontSize = 13.5.sp,
            color = if (enabled) p.text else p.textWeak,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(4.dp))
        Text(hint, fontSize = 11.sp, color = p.textWeak)
    }
}

@Composable
private fun StatCell(big: String, label: String, modifier: Modifier = Modifier) {
    val p = palette
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(big, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = p.text)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 10.5.sp, color = p.textWeak)
    }
}

@Composable
private fun SparkBars(days: List<Int>) {
    val p = palette
    val max = (days.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().height(26.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEachIndexed { i, v ->
            val h = if (v == 0) 2.dp else (6 + 20 * v / max).dp
            Box(
                Modifier
                    .weight(1f)
                    .height(h)
                    .background(
                        if (i == days.lastIndex && v > 0) p.accent else p.accent.copy(alpha = .28f),
                        p.chipShape(),
                    )
            )
        }
    }
}

// ---------------------------------------------------------------- 组卷

@Composable
private fun PracticeSetup(
    types: Set<String>,
    onTypes: (Set<String>) -> Unit,
    yearPick: Int,
    onYear: (Int) -> Unit,
    count: Int,
    onCount: (Int) -> Unit,
    hitCount: Int,
    onBack: () -> Unit,
    onStart: () -> Unit,
) {
    val p = palette

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("返回", fontSize = 13.sp, color = p.textSub, modifier = Modifier.pressable { onBack() })
            Spacer(Modifier.weight(1f))
            Text("组卷", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.weight(1f))
            Text("    ", fontSize = 13.sp)
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            SectionTitle("题型", trailing = { Text("已选 ${types.size}/4 · 命中 $hitCount 题", fontSize = 11.sp, color = p.textWeak) })
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TypeChip("选择", "choice", types, onTypes, Modifier.weight(1f))
                TypeChip("填空", "blank", types, onTypes, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TypeChip("判断", "judge", types, onTypes, Modifier.weight(1f))
                TypeChip("简答", "essay", types, onTypes, Modifier.weight(1f))
            }

            Spacer(Modifier.height(20.dp))
            SectionTitle("年份")
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("全部年份", "近 5 年", "近 3 年").forEachIndexed { i, label ->
                    AppChip(
                        text = label,
                        selected = yearPick == i,
                        onClick = { onYear(i) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionTitle("数量")
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(10, 20, 50).forEach { n ->
                    AppChip(
                        text = "$n",
                        selected = count == n,
                        onClick = { onCount(n) },
                        modifier = Modifier.weight(1f),
                    )
                }
                AppChip(
                    text = "全部",
                    selected = count == 9999,
                    onClick = { onCount(9999) },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "答完一题立刻判对错并展开解析；简答题只给参考答案，不计分。",
                fontSize = 11.5.sp,
                color = p.textWeak,
                lineHeight = 18.sp,
            )

            Spacer(Modifier.height(24.dp))
        }

        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            PrimaryButton(
                text = if (hitCount == 0) "该范围没有题目" else "开始 · ${minOf(hitCount, count)} 题",
                modifier = Modifier.fillMaxWidth(),
                enabled = hitCount > 0,
            ) { onStart() }
        }
    }
}

@Composable
private fun TypeChip(
    label: String,
    key: String,
    types: Set<String>,
    onTypes: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    AppChip(
        text = label,
        selected = key in types,
        modifier = modifier,
        onClick = {
            onTypes(if (key in types) types - key else types + key)
        },
    )
}

// ---------------------------------------------------------------- 错题本

@Composable
private fun PracticeWrongBook(
    questions: List<Question>,
    qstats: Map<String, QStat>,
    onBack: () -> Unit,
    onDismiss: (Question) -> Unit,
    onRedo: (List<Question>) -> Unit,
) {
    val p = palette
    var filter by remember { mutableStateOf("") }

    val wrongAll = questions.filter { qstats[it.id]?.wrong == true }
    val list = if (filter.isBlank()) wrongAll else wrongAll.filter { it.type == filter }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("返回", fontSize = 13.sp, color = p.textSub, modifier = Modifier.pressable { onBack() })
            Spacer(Modifier.weight(1f))
            Text("错题本", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.weight(1f))
            Text("    ", fontSize = 13.sp)
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppChip("全部 ${wrongAll.size}", filter.isBlank(), Modifier.weight(1f)) { filter = "" }
            AppChip("选择", filter == "choice", Modifier.weight(1f)) { filter = "choice" }
            AppChip("填空", filter == "blank", Modifier.weight(1f)) { filter = "blank" }
            AppChip("判断", filter == "judge", Modifier.weight(1f)) { filter = "judge" }
        }

        if (list.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = "check",
                    title = if (wrongAll.isEmpty()) "错题本是空的" else "这个题型没有错题",
                    hint = "答错的题会自动收进来，掌握后可以移出",
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list) { q ->
                    val st = qstats[q.id]
                    AppCard(padding = PaddingValues(14.dp)) {
                        Column {
                            Text(
                                q.brief,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                color = p.text,
                                fontFamily = FontFamily.Serif,
                                maxLines = 2,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "错 ${st?.attempts ?: 0} 次",
                                    fontSize = 11.sp,
                                    color = p.accent,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("${q.year} · ${q.typeLabel}", fontSize = 11.sp, color = p.textWeak)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "移出",
                                    fontSize = 11.sp,
                                    color = p.textSub,
                                    modifier = Modifier.pressable { onDismiss(q) }.padding(4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            PrimaryButton(
                text = if (list.isEmpty()) "重做全部错题" else "重做这些错题 · ${list.size}",
                modifier = Modifier.fillMaxWidth(),
                enabled = list.isNotEmpty(),
            ) { onRedo(list) }
        }
    }
}
