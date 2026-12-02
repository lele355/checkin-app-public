package cn.anlele.checkin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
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
import cn.anlele.checkin.ui.components.EditSheet
import cn.anlele.checkin.ui.components.GroupHead
import cn.anlele.checkin.ui.components.PrimaryButton
import cn.anlele.checkin.ui.components.SecondaryButton
import cn.anlele.checkin.ui.components.SheetDelete
import cn.anlele.checkin.ui.theme.chipShape
import cn.anlele.checkin.ui.theme.palette
import cn.anlele.checkin.util.Dates
import kotlinx.coroutines.launch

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

/**
 * API 密钥管理弹层 —— 与网页「个人主页 → API 密钥」同一套规则（2026-11-27，红线 0.1 双端一致）：
 * 生成（命名 / 读写 / 数据范围勾选，敏感域单独分组）→ 明文 + 接入配置一次性展示 → 吊销。
 * 明文只在生成那一刻存在，之后再无处可查。
 */
@Composable
fun ApiKeySheet(
    onClose: () -> Unit,
    toast: (String) -> Unit,
) {
    val p = palette
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var wrap by remember { mutableStateOf<ApiKeysWrap?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var readWrite by remember { mutableStateOf(false) }
    var adminKey by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var freshKey by remember { mutableStateOf<ApiKeyCreated?>(null) }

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

    EditSheet(
        title = "API 密钥",
        onClose = onClose,
        saving = saving,
        saveText = "生成",
        onSave = if (freshKey == null) {
            {
                error = when {
                    name.isBlank() -> "给这枚 Key 起个名字吧"
                    !adminKey && picked.isEmpty() -> "至少勾选一项数据范围"
                    else -> null
                }
                if (error == null) {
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
                            toast("Key 已生成，明文只显示这一次")
                            name = ""
                            error = null
                        } catch (e: ApiException) {
                            error = e.message
                        } catch (e: Exception) {
                            error = "生成失败"
                        } finally {
                            saving = false
                        }
                    }
                }
            }
        } else null,
    ) {
        val fresh = freshKey
        if (fresh != null) {
            // ---------- 明文一次性展示（关掉就再也看不到） ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "仅显示一次",
                    fontSize = 10.5.sp, color = p.accent,
                    modifier = Modifier.background(p.accentSoft, chipShape())
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(fresh.name, fontSize = 13.sp, color = p.text, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                fresh.key,
                fontSize = 12.sp, color = p.text, fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.card, chipShape())
                    .padding(12.dp),
            )

            // ---------- 接入配置：整段可读、可一键复制 ----------
            // 只给一串 cka1_… 用户还得去翻文档才知道往哪填；这里把「地址 + 鉴权 + JSON」写成
            // 一段能直接发给 AI 的话，复制完粘过去就接上了（2026-12-02）。
            Spacer(Modifier.height(13.dp))
            Text("接入配置", fontSize = 11.sp, color = p.textWeak, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(
                mcpGuide(fresh.key),
                fontSize = 10.5.sp, color = p.textSub, fontFamily = FontFamily.Monospace,
                lineHeight = 16.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 176.dp)
                    .verticalScroll(rememberScrollState())
                    .background(p.cardSoft, chipShape())
                    .padding(11.dp),
            )

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                SecondaryButton("关闭", Modifier.weight(1f)) { onClose() }
                SecondaryButton("复制 Key", Modifier.weight(1f)) {
                    clipboard.setText(AnnotatedString(fresh.key))
                    toast("已复制")
                }
                PrimaryButton("复制给 AI", Modifier.weight(1.3f)) {
                    clipboard.setText(AnnotatedString(mcpGuide(fresh.key)))
                    toast("整段配置已复制，粘给 AI 就能接上")
                }
            }
            Spacer(Modifier.height(8.dp))
            return@EditSheet
        }

        loadError?.let {
            Text(it, fontSize = 12.sp, color = p.textWeak, modifier = Modifier.padding(bottom = 8.dp))
        }

        // ---------- 已有 Key 列表 ----------
        val items = wrap?.items.orEmpty()
        if (items.isNotEmpty()) {
            items.forEach { k ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(k.name, fontSize = 13.5.sp, color = p.text, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    k.revoked -> "已吊销"
                                    k.isAdmin -> "管理员"
                                    k.access == "readwrite" -> "读写"
                                    else -> "只读"
                                },
                                fontSize = 10.5.sp,
                                color = if (k.revoked) p.textWeak else p.accent,
                                modifier = Modifier.background(
                                    if (k.revoked) p.card else p.accentSoft, chipShape(),
                                ).padding(horizontal = 7.dp, vertical = 2.dp),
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
                    if (!k.revoked) {
                        SheetDelete {
                            scope.launch {
                                try {
                                    Repo.revokeApiKey(k.id)
                                    toast("已吊销")
                                    reload()
                                } catch (e: Exception) {
                                    toast("吊销失败")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            GroupHead("生成新 Key")
            Spacer(Modifier.height(4.dp))
        }

        // ---------- 生成表单 ----------
        error?.let {
            Text(it, fontSize = 12.sp, color = androidx.compose.ui.graphics.Color(0xFFD93025), modifier = Modifier.padding(bottom = 8.dp))
        }
        AppField("名称", name, { name = it; error = null }, placeholder = "如：小爱同学")
        Spacer(Modifier.height(11.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChipToggle("只读", !readWrite && !adminKey) { readWrite = false; adminKey = false }
            Spacer(Modifier.width(8.dp))
            ChipToggle("读写", readWrite && !adminKey) { readWrite = true; adminKey = false }
            if (wrap?.canAdmin == true) {
                Spacer(Modifier.width(8.dp))
                ChipToggle("管理员全数据", adminKey) {
                    adminKey = !adminKey
                    if (adminKey) readWrite = true
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        wrap?.scopeGroups.orEmpty().forEach { g ->
            Text(g.label, fontSize = 11.sp, color = p.textWeak, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            g.perms.forEach { perm ->
                val checked = picked.contains(perm.code) || adminKey
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !adminKey) {
                            picked = if (picked.contains(perm.code)) picked - perm.code else picked + perm.code
                        }
                        .padding(vertical = 1.dp),
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                        enabled = !adminKey,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    Text(perm.label, fontSize = 13.sp, color = p.text)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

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
