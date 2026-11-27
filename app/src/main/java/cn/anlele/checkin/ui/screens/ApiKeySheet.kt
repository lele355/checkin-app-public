package cn.anlele.checkin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
 * API 密钥管理弹层 —— 与网页「个人主页 → API 密钥」同一套规则（2026-11-27，红线 0.1 双端一致）：
 * 生成（命名 / 读写 / 数据范围勾选，敏感域单独分组）→ 明文一次性展示 → 吊销。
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
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                SecondaryButton("关闭", Modifier.weight(1f)) { onClose() }
                PrimaryButton("复制", Modifier.weight(1f)) {
                    clipboard.setText(AnnotatedString(fresh.key))
                    toast("已复制")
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
