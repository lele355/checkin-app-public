package cn.anlele.checkin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.anlele.checkin.AppVm
import cn.anlele.checkin.data.bank.AnswerState
import cn.anlele.checkin.data.bank.Question
import cn.anlele.checkin.ui.components.AppCard
import cn.anlele.checkin.ui.components.EmptyState
import cn.anlele.checkin.ui.components.PrimaryButton
import cn.anlele.checkin.ui.components.SecondaryButton
import cn.anlele.checkin.ui.components.pressable
import cn.anlele.checkin.ui.theme.buttonShape
import cn.anlele.checkin.ui.theme.cardShape
import cn.anlele.checkin.ui.theme.chipShape
import cn.anlele.checkin.ui.theme.palette
import kotlinx.coroutines.delay

/**
 * 答题页（2026-12-02）。
 *
 * 只有练习模式：点完即判、立刻给解析。
 * 四种题型的作答方式刻意不同 ——
 *   选择/判断：点一下就有对错；
 *   填空：题干里的 ____ 挖成输入框，逐空比对（忽略空格/中英标点）；
 *   简答：只给参考答案，不输入、不评分（不计入正确率、不进错题本）。
 */
@Composable
fun PracticeRunScreen(
    vm: AppVm,
    session: PracticeSession,
    onExit: () -> Unit,
    onFinish: () -> Unit,
    onAnswer: (Question, AnswerState) -> Unit,
    onStar: (Question, Boolean) -> Unit,
) {
    val p = palette
    val listState = rememberLazyListState()

    // 计时：整场用时 + 本题用时
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    val q = session.questions.getOrNull(session.index) ?: return
    val a = session.answerOf(q.id)

    fun go(delta: Int) {
        val next = session.index + delta
        if (next in session.questions.indices) {
            session.index = next
            session.itemStart = System.currentTimeMillis()
        }
    }

    Column(Modifier.fillMaxSize()) {

        // ---------------- 顶栏 ----------------
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "关闭",
                fontSize = 13.sp,
                color = p.textSub,
                modifier = Modifier.pressable { onExit() }.padding(4.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${session.index + 1} / ${session.questions.size}",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.text,
            )
            Spacer(Modifier.weight(1f))
            Text(elapsedText(session.startedAt, now), fontSize = 13.sp, color = p.textSub)
        }

        // 进度条
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.border)) {
            Box(
                Modifier
                    .fillMaxWidth((session.index + 1f) / session.questions.size.coerceAtLeast(1))
                    .height(2.dp)
                    .background(p.accent)
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${q.year}", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.Medium)
                    Dot(p)
                    Text(q.typeLabel, fontSize = 12.sp, color = p.textSub)
                    Dot(p)
                    Text(if (q.graded) "计分" else "不计分", fontSize = 12.sp, color = p.textWeak)
                }
            }

            item {
                Text(
                    q.stem,
                    fontSize = 18.sp,
                    lineHeight = 30.sp,
                    color = p.text,
                    fontFamily = FontFamily.Serif,
                )
            }

            if (q.quality == "low") {
                item {
                    Text(
                        "题面 OCR 存疑，答案以原卷为准",
                        fontSize = 11.sp,
                        color = p.textWeak,
                    )
                }
            }

            // ---------------- 按题型作答 ----------------
            when {
                q.isChoice -> {
                    items(q.options.orEmpty().size) { i ->
                        val text = q.options.orEmpty()[i]
                        ChoiceRow(
                            letter = ('A' + i).toString(),
                            text = text,
                            state = when {
                                a.picked == null -> 0        // 未选
                                i == a.picked && a.ok == false -> 2  // 选错了
                                i == q.answerIndex -> 1      // 正确项
                                i == a.picked -> 1
                                else -> 3                    // 压暗
                            },
                            onClick = {
                                if (a.picked != null) return@ChoiceRow
                                val ok = i == (q.answerIndex ?: -1)
                                val st = a.copy(
                                    picked = i,
                                    ok = ok,
                                    ms = System.currentTimeMillis() - session.itemStart,
                                )
                                session.answers[q.id] = st
                                onAnswer(q, st)
                            },
                        )
                    }
                }

                q.isJudge -> {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            JudgeButton(
                                "正确",
                                "✓",
                                selected = a.picked == 1,
                                wrong = a.picked == 1 && a.ok == false,
                                enabled = a.picked == null,
                                modifier = Modifier.weight(1f),
                            ) {
                                val ok = q.answerBool == true
                                val st = a.copy(picked = 1, ok = ok, ms = System.currentTimeMillis() - session.itemStart)
                                session.answers[q.id] = st
                                onAnswer(q, st)
                            }
                            JudgeButton(
                                "错误",
                                "✕",
                                selected = a.picked == 0,
                                wrong = a.picked == 0 && a.ok == false,
                                enabled = a.picked == null,
                                modifier = Modifier.weight(1f),
                            ) {
                                val ok = q.answerBool == false
                                val st = a.copy(picked = 0, ok = ok, ms = System.currentTimeMillis() - session.itemStart)
                                session.answers[q.id] = st
                                onAnswer(q, st)
                            }
                        }
                    }
                }

                q.isBlank && !q.reciteOnly -> {
                    item {
                        BlankInputs(
                            q = q,
                            filled = a.filled,
                            judged = a.picked != null,
                            ok = a.ok,
                            onChange = { list ->
                                session.answers[q.id] = a.copy(filled = list)
                            },
                        )
                    }
                    item {
                        SecondaryButton(
                            text = if (a.picked == null) "对答案" else "已对答案",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = a.picked == null,
                        ) {
                            val ok = judgeBlanks(q, a.filled)
                            val st = a.copy(
                                picked = 1,
                                ok = ok,
                                ms = System.currentTimeMillis() - session.itemStart,
                            )
                            session.answers[q.id] = st
                            onAnswer(q, st)
                        }
                    }
                }

                else -> {
                    // 简答题 / 背诵卡：只给答案
                    item {
                        if (!a.viewed) {
                            PrimaryButton(
                                text = "看参考答案",
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                session.answers[q.id] = a.copy(
                                    viewed = true,
                                    ms = System.currentTimeMillis() - session.itemStart,
                                )
                                onAnswer(q, session.answers[q.id] ?: a)
                            }
                        } else {
                            AnswerCard(q)
                        }
                    }
                }
            }

            // ---------------- 判定与解析 ----------------
            if (a.ok != null) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (a.ok) "回答正确" else "回答错误",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (a.ok) p.accent else p.textSub,
                        )
                        if (!a.ok) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "正确答案：${correctText(q)}",
                                fontSize = 12.sp,
                                color = p.textSub,
                            )
                        }
                    }
                }
            }

            if (a.picked != null && q.isBlank) {
                item {
                    Text(
                        "正确答案：${q.blanks.orEmpty().joinToString(" ｜ ")}",
                        fontSize = 12.5.sp,
                        color = p.textSub,
                    )
                }
            }

            q.explain?.takeIf { it.isNotBlank() }?.let { ex ->
                if (a.ok != null || a.viewed) {
                    item {
                        AppCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                            Column {
                                Text("解析", fontSize = 11.sp, color = p.accent, letterSpacing = 1.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(ex, fontSize = 13.sp, lineHeight = 21.sp, color = p.textSub)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }

        // ---------------- 底栏 ----------------
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SecondaryButton(
                text = "上一题",
                modifier = Modifier.width(96.dp),
                enabled = session.index > 0,
            ) { go(-1) }

            val last = session.index == session.questions.size - 1
            PrimaryButton(
                text = if (last) "交卷" else "下一题",
                modifier = Modifier.weight(1f),
            ) {
                if (last) onFinish() else go(1)
            }
        }
    }
}

// ---------------------------------------------------------------- 组件

@Composable
private fun Dot(p: cn.anlele.checkin.ui.theme.Palette) {
    Text("  ·  ", fontSize = 12.sp, color = p.textWeak)
}

/** 选择题的一行：0 未选 / 1 正确 / 2 错选 / 3 压暗 */
@Composable
private fun ChoiceRow(letter: String, text: String, state: Int, onClick: () -> Unit) {
    val p = palette
    val shape = p.cardShape()
    val bg = when (state) {
        2 -> p.accent.copy(alpha = .10f)
        1 -> p.accent.copy(alpha = .06f)
        else -> p.card
    }
    val borderColor = when (state) {
        2 -> p.accent.copy(alpha = .55f)
        1 -> p.accent.copy(alpha = .45f)
        else -> p.border
    }
    val alpha = if (state == 3) .38f else 1f

    Row(
        Modifier
            .fillMaxWidth()
            .background(bg, shape)
            .border(1.dp, borderColor, shape)
            .then(if (state == 0) Modifier.pressable(onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .size(24.dp)
                .border(1.dp, if (state == 0) p.borderStrong else borderColor, p.chipShape()),
            contentAlignment = Alignment.Center,
        ) {
            Text(letter, fontSize = 12.sp, color = if (state >= 1) p.accent.copy(alpha = alpha) else p.textSub)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text,
            fontSize = 14.5.sp,
            lineHeight = 22.sp,
            color = p.text.copy(alpha = alpha),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun JudgeButton(
    label: String,
    mark: String,
    selected: Boolean,
    wrong: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = palette
    val shape = p.buttonShape()
    val tint = when {
        wrong -> p.accent
        selected -> p.accent
        else -> p.textSub
    }
    Column(
        modifier
            .height(78.dp)
            .background(if (selected || wrong) p.accent.copy(alpha = .08f) else p.card, shape)
            .border(1.dp, if (selected || wrong) p.accent.copy(alpha = .5f) else p.border, shape)
            .then(if (enabled) Modifier.pressable(onClick) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(mark, fontSize = 22.sp, color = tint)
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 13.sp, color = tint)
    }
}

/**
 * 填空题：把题干按 ____ 拆开，文本与输入框行内混排。
 * 用 FlowRow 让长题干自然换行，输入框跟着文字走。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BlankInputs(
    q: Question,
    filled: List<String>,
    judged: Boolean,
    ok: Boolean?,
    onChange: (List<String>) -> Unit,
) {
    val p = palette
    val parts = q.stem.split("____")

    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        parts.forEachIndexed { i, part ->
            if (part.isNotEmpty()) {
                Text(
                    part,
                    fontSize = 17.sp,
                    lineHeight = 28.sp,
                    color = p.text,
                    fontFamily = FontFamily.Serif,
                )
            }
            if (i < parts.size - 1) {
                val idx = i
                val value = filled.getOrNull(idx).orEmpty()
                val right = if (judged) matches(value, q.blanks?.getOrNull(idx).orEmpty()) else false
                BasicTextField(
                    value = value,
                    onValueChange = { v ->
                        val list = filled.toMutableList()
                        while (list.size <= idx) list.add("")
                        list[idx] = v
                        onChange(list)
                    },
                    enabled = !judged,
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontSize = 16.sp,
                        color = when {
                            !judged -> p.text
                            right -> p.accent
                            else -> p.textSub
                        },
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier
                        .width(92.dp)
                        .padding(horizontal = 2.dp)
                        .background(
                            if (judged) {
                                if (right) p.accent.copy(alpha = .10f) else p.accent.copy(alpha = .06f)
                            } else p.cardSoft,
                            p.chipShape(),
                        )
                        .border(
                            1.dp,
                            when {
                                !judged -> p.borderStrong
                                right -> p.accent.copy(alpha = .5f)
                                else -> p.accent.copy(alpha = .35f)
                            },
                            p.chipShape(),
                        )
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (value.isEmpty() && !judged) {
                                Text("＿＿", fontSize = 12.sp, color = p.textWeak)
                            }
                            inner()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AnswerCard(q: Question) {
    val p = palette
    AppCard(padding = androidx.compose.foundation.layout.PaddingValues(15.dp)) {
        Column {
            Text("参考答案", fontSize = 11.sp, color = p.accent, letterSpacing = 1.sp)
            Spacer(Modifier.height(9.dp))
            Text(
                q.answer.orEmpty().ifBlank { "（原卷未给出答案）" },
                fontSize = 13.5.sp,
                lineHeight = 22.sp,
                color = p.textSub,
            )
        }
    }
}

// ---------------------------------------------------------------- 结果页

@Composable
fun PracticeResultScreen(
    session: PracticeSession,
    onAgain: () -> Unit,
    onWrong: () -> Unit,
    onHome: () -> Unit,
) {
    val p = palette
    val graded = session.questions.filter { it.graded }
    val correct = graded.count { session.answerOf(it.id).ok == true }
    val acc = if (graded.isEmpty()) 0 else correct * 100 / graded.size
    val wrongList = graded.filter { session.answerOf(it.id).ok == false }
    val viewedEssay = session.questions.count { !it.graded && session.answerOf(it.id).viewed }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { acc / 100f },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 6.dp,
                        color = p.accent,
                        trackColor = p.border,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$acc%", fontSize = 38.sp, fontWeight = FontWeight.Medium, color = p.text)
                        Text("$correct / ${graded.size} 客观题", fontSize = 11.sp, color = p.textWeak)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "本组 ${session.questions.size} 题" +
                        if (viewedEssay > 0) " · 简答已看 $viewedEssay" else "",
                    fontSize = 12.sp,
                    color = p.textSub,
                )
            }
        }

        // 分题型
        item {
            AppCard(padding = androidx.compose.foundation.layout.PaddingValues(15.dp)) {
                Column {
                    ValLabel("分题型")
                    Spacer(Modifier.height(10.dp))
                    listOf("choice" to "选择题", "blank" to "填空题", "judge" to "判断题", "essay" to "简答题")
                        .forEach { (type, label) ->
                            val list = session.questions.filter { it.type == type }
                            if (list.isNotEmpty()) {
                                val g = list.filter { it.graded }
                                val okN = g.count { session.answerOf(it.id).ok == true }
                                TypeBar(
                                    label = label,
                                    left = if (g.isEmpty()) "已看 ${list.count { session.answerOf(it.id).viewed }} / ${list.size}"
                                           else "$okN / ${g.size}",
                                    ratio = if (g.isEmpty()) 1f else okN.toFloat() / g.size,
                                    muted = g.isEmpty(),
                                )
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                }
            }
        }

        if (wrongList.isNotEmpty()) {
            item { ValLabel("本组错题 ${wrongList.size} 题") }
            items(wrongList) { q ->
                AppCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                    Column {
                        Text(
                            q.brief,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = p.text,
                            fontFamily = FontFamily.Serif,
                            maxLines = 2,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${q.year} · ${q.typeLabel} · 正确答案 ${correctText(q)}",
                            fontSize = 11.sp,
                            color = p.textWeak,
                        )
                    }
                }
            }
        } else {
            item {
                EmptyState(icon = "check", title = "全对了", hint = "这组没有错题，可以再来一组")
            }
        }

        item { Spacer(Modifier.height(6.dp)) }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(text = "返回", modifier = Modifier.weight(1f)) { onHome() }
                if (wrongList.isNotEmpty()) {
                    PrimaryButton(text = "错题重做 · ${wrongList.size}", modifier = Modifier.weight(1.4f)) { onWrong() }
                } else {
                    PrimaryButton(text = "再来一组", modifier = Modifier.weight(1.4f)) { onAgain() }
                }
            }
        }
    }
}

@Composable
private fun ValLabel(text: String) {
    val p = palette
    Text(text, fontSize = 12.sp, color = p.textSub, letterSpacing = 0.6.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun TypeBar(label: String, left: String, ratio: Float, muted: Boolean) {
    val p = palette
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, fontSize = 12.sp, color = p.textSub)
            Spacer(Modifier.weight(1f))
            Text(left, fontSize = 12.sp, color = p.text)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().height(4.dp)
                .background(p.border, p.chipShape())
        ) {
            Box(
                Modifier
                    .fillMaxWidth(ratio.coerceIn(0f, 1f))
                    .height(4.dp)
                    .background(if (muted) p.textWeak else p.accent, p.chipShape())
            )
        }
    }
}

// ---------------------------------------------------------------- 判分工具

/** 归一化：去空格、统一中英标点、忽略大小写。 */
private fun normalize(s: String): String = buildString {
    for (ch in s) {
        if (ch.isWhitespace() || ch == '\u3000') continue
        append(
            when (ch) {
                '，', '、' -> ','
                '。' -> '.'
                '；' -> ';'
                '：' -> ':'
                '（' -> '('
                '）' -> ')'
                '＝' -> '='
                else -> ch
            }
        )
    }
}.lowercase()

/** 答案是「基本额定，10转（原文 OCR 如此…）」时，括号里的说明不参与比对。 */
private fun answerCore(s: String): String =
    s.substringBefore('（').substringBefore('(').trim()

private fun matches(input: String, answer: String): Boolean {
    if (answer.isBlank()) return false
    val a = normalize(answerCore(answer))
    val i = normalize(input)
    if (i.isEmpty()) return false
    return i == a || a.contains(i) || i.contains(a)
}

private fun judgeBlanks(q: Question, filled: List<String>): Boolean {
    val answers = q.blanks.orEmpty()
    if (answers.isEmpty()) return false
    var all = true
    answers.forEachIndexed { i, ans ->
        val input = filled.getOrNull(i).orEmpty()
        if (!matches(input, ans)) all = false
    }
    return all
}

/** 正确答案的可读文本（选择题转成 A/B/C/D）。 */
fun correctText(q: Question): String = when {
    q.isChoice -> q.answerIndex?.let { if (it in 0..25) ('A' + it).toString() else "—" } ?: "—"
    q.isJudge -> if (q.answerBool == true) "正确" else "错误"
    q.isBlank -> q.blanks.orEmpty().joinToString(" ｜ ").ifBlank { q.answer.orEmpty() }
    else -> q.answer.orEmpty()
}

private fun elapsedText(start: Long, now: Long): String {
    val sec = ((now - start) / 1000).coerceAtLeast(0)
    val m = sec / 60
    val s = sec % 60
    return "%02d:%02d".format(m, s)
}
