package cn.anlele.checkin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.anlele.checkin.data.ApiException
import cn.anlele.checkin.data.ApiKeyCreateReq
import cn.anlele.checkin.data.ApiKeyCreated
import cn.anlele.checkin.data.ApiKeysWrap
import cn.anlele.checkin.data.Repo
import cn.anlele.checkin.ui.components.AppField
import cn.anlele.checkin.ui.components.ConfirmDialog
import cn.anlele.checkin.ui.components.EditSheet
import cn.anlele.checkin.ui.components.PrimaryButton
import cn.anlele.checkin.ui.components.SecondaryButton
import cn.anlele.checkin.ui.components.SheetDelete
import cn.anlele.checkin.ui.icons.AppIcons
import cn.anlele.checkin.ui.theme.chipShape
import cn.anlele.checkin.ui.theme.palette
import cn.anlele.checkin.util.Dates
import kotlinx.coroutines.launch

/**
 * API 密钥管理弹层 —— 与网页「个人主页 → API 密钥」同一套规则（2026-11-27，红线 0.1 双端一致）。
 *
 * 三步分层（2026-12-02 重排，站主反馈旧版「布局和操作逻辑都很差」）：
 *   列表（已生成的 Key）→ 新建（命名 / 读写 / 范围）→ 生成成功（明文 + 接入配置，一次性）。
 * 每一步只做一件事：以前列表、表单、结果堆在一条长滚动里，找按钮要滚半天，
 * 生成完还被卡在结果页回不去。现在标题随步骤换、返回箭头回到上一步，
 * 明文只在「生成成功」这一步存在，离开即丢。
 */

private const val STEP_LIST = 0
private const val STEP_FORM = 1
private const val STEP_DONE = 2

/**
 * MCP 端点的公开地址 —— 从 App 的接口基址推出来，换域名只改 build.gradle 一处。
 * （测试包走 10.0.2.2 时这段提示词也自动跟着指过去，不会给出一份连不上的配置）
 */
private val MCP_URL: String =
    cn.anlele.checkin.BuildConfig.API_BASE.removeSuffix("/api/v1").trimEnd('/') + "/api/mcp"

/**
 * 给 AI 助手的一整段接入配置。
 *
 * 站主的要求是「密钥导出时连着怎么用一起给」：用户拿到 cka1_… 之后不用再翻文档，
 * 把这段整段粘进 Claude / Cherry Studio / Cursor 的对话框，对方就能自己配好并开始调用。
 * 所以除了地址和鉴权，还要交代「这是什么数据」和「第一步先 tools/list」。
 */
private fun mcpGuide(key: String): String = buildString {
    appendLine("帮我接入「Checkin 生活管理站」的 MCP 服务（Streamable HTTP）。")
    appendLine()
    appendLine("地址：$MCP_URL")
    appendLine("认证：请求头 Authorization: Bearer $key")
    appendLine()
    appendLine("这是我自己的个人生活数据库：日程、备忘、习惯打卡、记账、课表、纪念日、心情、健康等。")
    appendLine("接好后先调用 tools/list 看看有哪些工具，再按需要查询或写入。")
    appendLine()
    appendLine("如果客户端要求 JSON 配置，用这段：")
    append("""{"mcpServers":{"checkin":{"type":"http","url":"$MCP_URL","headers":{"Authorization":"Bearer $key"}}}}""")
}

@Composable
fun ApiKeySheet(
    onClose: () -> Unit,
    toast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var step by remember { mutableStateOf(STEP_LIST) }
    var wrap by remember { mutableStateOf<ApiKeysWrap?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var readWrite by remember { mutableStateOf(false) }
    var adminKey by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var freshKey by remember { mutableStateOf<ApiKeyCreated?>(null) }
    /** 这枚 Key 的明文复制过没有 —— 没复制就离开要先问一句 */
    var copied by remember { mutableStateOf(false) }
    /** 待执行的「离开」动作（确认对话框放行后跑） */
    var pendingLeave by remember { mutableStateOf<(() -> Unit)?>(null) }

    /**
     * 离开「生成成功」的守门：明文只显示一次，误触关闭（点遮罩 / 返回 / 完成）就再也看不到了。
     * 复制过才放行；没复制就先弹一次确认（站主 2026-12-02 反馈）。
     */
    fun leave(action: () -> Unit) {
        if (step == STEP_DONE && !copied) pendingLeave = action else action()
    }

    suspend fun reload() {
        try {
            wrap = Repo.apiKeys()
            loadError = null
        } catch (e: ApiException) {
            loadError = e.message
        } catch (e: Exception) {
            loadError = "加载失败"
        }
    }

    LaunchedEffect(Unit) { reload() }

    /** 生成：校验 → 提交 → 进「生成成功」（明文只在那一步显示） */
    fun submit() {
        error = when {
            name.isBlank() -> "给这枚 Key 起个名字吧"
            !adminKey && picked.isEmpty() -> "至少勾选一项数据范围"
            else -> null
        }
        if (error != null) return
        saving = true
        scope.launch {
            try {
                freshKey = Repo.createApiKey(
                    ApiKeyCreateReq(
                        name = name.trim(),
                        access = if (readWrite || adminKey) "readwrite" else "read",
                        modules = picked.toList(),
                        isAdmin = adminKey,
                    )
                )
                copied = false
                step = STEP_DONE
                toast("Key 已生成，明文只显示这一次")
            } catch (e: ApiException) {
                error = e.message
            } catch (e: Exception) {
                error = "生成失败"
            } finally {
                saving = false
            }
        }
    }

    EditSheet(
        title = when (step) {
            STEP_FORM -> "新建 Key"
            STEP_DONE -> "生成成功"
            else -> "API 密钥"
        },
        onClose = { leave(onClose) },
        // 表单里能退回列表；「生成成功」不给返回 —— 明文只显示一次，退回去就再也看不到
        onBack = if (step == STEP_FORM) {
            { step = STEP_LIST; error = null }
        } else null,
        onSave = if (step == STEP_FORM) ::submit else null,
        saveText = "生成",
        saving = saving,
    ) {
        when (step) {
            STEP_DONE -> KeyDone(
                fresh = freshKey,
                clipboard = clipboard,
                toast = toast,
                onCopied = { copied = true },
                onAgain = { leave {
                    freshKey = null
                    name = ""
                    error = null
                    step = STEP_FORM
                } },
                onDone = { leave(onClose) },
            )

            STEP_FORM -> KeyForm(
                wrap = wrap,
                name = name,
                onName = { name = it; error = null },
                readWrite = readWrite,
                adminKey = adminKey,
                picked = picked,
                error = error,
                onAccess = { rw, admin -> readWrite = rw; adminKey = admin },
                onToggle = { code ->
                    picked = if (picked.contains(code)) picked - code else picked + code
                    error = null
                },
            )

            else -> KeyList(
                wrap = wrap,
                loadError = loadError,
                onCreate = { step = STEP_FORM },
                onRetry = { scope.launch { reload() } },
                onRevoke = { id ->
                    scope.launch {
                        try {
                            Repo.revokeApiKey(id)
                            toast("已吊销")
                            reload()
                        } catch (e: Exception) {
                            toast("吊销失败")
                        }
                    }
                },
            )
        }
    }

    // 明文没复制就想走：先问一句（点遮罩 / 返回 / 完成 / 再生成一枚都算「走」）
    pendingLeave?.let { act ->
        ConfirmDialog(
            title = "明文还没复制",
            message = "这枚 Key 只显示这一次，离开后就再也看不到了。",
            confirmText = "仍然离开",
            danger = true,
            onConfirm = { pendingLeave = null; act() },
            onDismiss = { pendingLeave = null },
        )
    }
}

// ==================== 列表：已生成的 Key ====================

@Composable
private fun KeyList(
    wrap: ApiKeysWrap?,
    loadError: String?,
    onCreate: () -> Unit,
    onRetry: () -> Unit,
    onRevoke: (Int) -> Unit,
) {
    val p = palette
    // 只留还活着的：吊销过的 Key 界面上不留「已吊销」占位 —— 站主 2026-12-02 明确要求，
    // 吊销即从列表消失（库里仍记着 revoked，防已流出的 Key 被复用）
    val items = wrap?.items.orEmpty()
        .filter { !it.revoked }
        .sortedByDescending { it.createdAt }

    if (loadError != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(loadError, fontSize = 12.sp, color = p.textWeak, modifier = Modifier.weight(1f))
            SecondaryButton("重试") { onRetry() }
        }
        Spacer(Modifier.height(10.dp))
    }

    if (items.isEmpty() && loadError == null) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("还没有生成过 Key", fontSize = 12.sp, color = p.textWeak)
        }
        Spacer(Modifier.height(10.dp))
    }

    items.forEach { k ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        k.name, fontSize = 13.5.sp,
                        color = p.text, fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            k.isAdmin -> "管理员"
                            k.access == "readwrite" -> "读写"
                            else -> "只读"
                        },
                        fontSize = 10.5.sp,
                        color = p.accent,
                        modifier = Modifier.background(p.accentSoft, chipShape())
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Text(
                    if (k.isAdmin) "全量数据" else k.moduleLabels.joinToString("、"),
                    fontSize = 11.sp, color = p.textWeak, maxLines = 2,
                )
                Text(
                    if (k.lastUsedAt.isNotBlank()) "用过 ${Dates.fmt(k.lastUsedAt, "MM-dd HH:mm")}"
                    else "${Dates.fmt(k.createdAt, "MM-dd")} 建",
                    fontSize = 10.5.sp, color = p.textWeak,
                )
            }
            SheetDelete(
                label = "吊销",
                confirmText = "确认吊销",
                icon = "x",
                onClick = { onRevoke(k.id) },
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    PrimaryButton("新建 Key", Modifier.fillMaxWidth(), icon = "plus") { onCreate() }
}

// ==================== 新建：命名 / 权限 / 数据范围 ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyForm(
    wrap: ApiKeysWrap?,
    name: String,
    onName: (String) -> Unit,
    readWrite: Boolean,
    adminKey: Boolean,
    picked: Set<String>,
    error: String?,
    onAccess: (readWrite: Boolean, admin: Boolean) -> Unit,
    onToggle: (String) -> Unit,
) {
    val p = palette

    if (error != null) {
        Text(error, fontSize = 12.sp, color = Color(0xFFD93025), modifier = Modifier.padding(bottom = 8.dp))
    }

    AppField("名称", name, onName, placeholder = "如：小爱同学")
    Spacer(Modifier.height(11.dp))

    Row(verticalAlignment = Alignment.CenterVertically) {
        ChipToggle("只读", !readWrite && !adminKey) { onAccess(false, false) }
        Spacer(Modifier.width(8.dp))
        ChipToggle("读写", readWrite && !adminKey) { onAccess(true, false) }
        if (wrap?.canAdmin == true) {
            Spacer(Modifier.width(8.dp))
            ChipToggle("管理员全数据", adminKey) { onAccess(true, !adminKey) }
        }
    }
    Spacer(Modifier.height(12.dp))

    // 数据范围：全部芯片平铺多列。旧版按「组标题一行 + 芯片一行」排，可大多数模块
    // 只有一项权限，组名和芯片文字还一模一样 —— 一行就一项、占两行高度
    // （站主 2026-12-02 反馈）。分组信息已经在芯片文字里了，敏感项单独一块就够。
    val allPerms = wrap?.scopeGroups.orEmpty().flatMap { it.perms }
    val normalPerms = allPerms.filter { !it.sensitive }
    val sensPerms = allPerms.filter { it.sensitive }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "数据范围",
            fontSize = 11.sp, color = p.textWeak, fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${allPerms.count { picked.contains(it.code) || adminKey }} / ${allPerms.size}",
            fontSize = 10.5.sp, color = p.textWeak,
        )
    }
    Spacer(Modifier.height(6.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        normalPerms.forEach { perm ->
            PickChip(perm.label, picked.contains(perm.code) || adminKey, enabled = !adminKey) { onToggle(perm.code) }
        }
    }

    if (sensPerms.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "敏感数据",
                fontSize = 11.sp, color = p.textWeak, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${sensPerms.count { picked.contains(it.code) || adminKey }} / ${sensPerms.size}",
                fontSize = 10.5.sp, color = p.textWeak,
            )
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            sensPerms.forEach { perm ->
                PickChip(perm.label, picked.contains(perm.code) || adminKey, enabled = !adminKey) { onToggle(perm.code) }
            }
        }
    }
}

/** 可勾选的小芯片：勾上 = 强调色描边 + 勾图标，比一列 checkbox 紧凑得多 */
@Composable
private fun PickChip(label: String, checked: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val p = palette
    Row(
        Modifier
            .clip(chipShape())
            .background(if (checked) p.accentSoft else p.card)
            .border(
                1.dp,
                if (checked) p.accent.copy(alpha = .5f) else p.borderStrong.copy(alpha = .25f),
                chipShape(),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checked) {
            Icon(AppIcons["check-plain"], null, Modifier.size(12.dp), tint = p.accent)
            Spacer(Modifier.width(4.dp))
        }
        Text(label, fontSize = 11.5.sp, color = if (checked) p.accent else p.text, maxLines = 1)
    }
}

// ==================== 生成成功：明文 + 接入配置（一次性） ====================

@Composable
private fun KeyDone(
    fresh: ApiKeyCreated?,
    clipboard: ClipboardManager,
    toast: (String) -> Unit,
    onCopied: () -> Unit,
    onAgain: () -> Unit,
    onDone: () -> Unit,
) {
    val p = palette
    val key = fresh?.key ?: ""

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "仅显示一次",
            fontSize = 10.5.sp, color = p.accent,
            modifier = Modifier.background(p.accentSoft, chipShape())
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(fresh?.name ?: "", fontSize = 13.sp, color = p.text, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(10.dp))

    // 点明文框也能复制（省得再找按钮），但下面两个按钮才是主操作，别把关键动作藏起来
    Text(
        key,
        fontSize = 12.sp, color = p.text, fontFamily = FontFamily.Monospace,
        modifier = Modifier
            .fillMaxWidth()
            .background(p.card, chipShape())
            .clickable {
                clipboard.setText(AnnotatedString(key))
                onCopied()
                toast("已复制 Key")
            }
            .padding(12.dp),
    )
    Spacer(Modifier.height(10.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("复制 Key", Modifier.weight(1f)) {
            clipboard.setText(AnnotatedString(key))
            onCopied()
            toast("已复制 Key")
        }
        PrimaryButton("复制给 AI", Modifier.weight(1.3f)) {
            clipboard.setText(AnnotatedString(mcpGuide(key)))
            onCopied()
            toast("整段配置已复制，粘给 AI 就能接上")
        }
    }

    // 接入配置：整段可读 —— 只给一串 cka1_… 用户还得翻文档才知道往哪填
    Spacer(Modifier.height(13.dp))
    Text("接入配置", fontSize = 11.sp, color = p.textWeak, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    Text(
        mcpGuide(key),
        fontSize = 10.5.sp, color = p.textSub, fontFamily = FontFamily.Monospace,
        lineHeight = 16.sp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 176.dp)
            .verticalScroll(rememberScrollState())
            .background(p.cardSoft, chipShape())
            .padding(11.dp),
    )

    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("再生成一枚", Modifier.weight(1f)) { onAgain() }
        PrimaryButton("完成", Modifier.weight(1f)) { onDone() }
    }
}

// ==================== 小件 ====================

/** 小号选择芯片（只读/读写/管理员） */
@Composable
private fun ChipToggle(text: String, selected: Boolean, onClick: () -> Unit) {
    val p = palette
    Text(
        text,
        fontSize = 12.sp,
        color = if (selected) p.accent else p.textWeak,
        modifier = Modifier
            .background(if (selected) p.accentSoft else p.card, chipShape())
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )

}
