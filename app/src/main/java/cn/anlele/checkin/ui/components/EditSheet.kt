package cn.anlele.checkin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.anlele.checkin.ui.icons.AppIcons
import cn.anlele.checkin.ui.theme.LocalPalette
import cn.anlele.checkin.ui.theme.palette
import cn.anlele.checkin.ui.theme.popShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 通用「弹出卡片」编辑层 —— 对应网页里点「新建/编辑」弹出的那个 dialog。
 *
 * 为什么用底部弹层而不是新页面：新建一条日程不该把整个列表推走再拉回来，
 * 弹层停在原地、保存即关，手感和网页版一致，也是原生 App 更常见的形式。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(
    title: String,
    onClose: () -> Unit,
    onSave: (() -> Unit)? = null,
    saveText: String = "保存",
    saving: Boolean = false,
    destructive: (@Composable () -> Unit)? = null,
    /** 标题左侧的返回箭头：给了就显示（弹层内的二级步进用，比如「新建」里返回列表） */
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = palette
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = {
            onClose()
            // onClose 不一定真把弹层移除 —— 比如「明文还没复制」的二次确认把它拦下了。
            // 这时候弹层可能已经被下滑/点遮罩收起，拉回展开，别让用户对着空白点确认。
            scope.launch { runCatching { sheet.expand() } }
        },
        sheetState = sheet,
        containerColor = p.card,
        // 浮层外圆角走 radiusPop（与网页 dialog.app-modal 的 --radius-pop 对齐）
        shape = p.popShape(),
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(p.borderStrong.copy(alpha = .35f)))
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (onBack != null) {
                    Icon(
                        AppIcons["arrow-left"], "返回",
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBack),
                        tint = p.textSub,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
                if (destructive != null) destructive()
            }
            Spacer(Modifier.height(16.dp))
            // 内容区限高 + 内滚：以前整列外滚，长表单会把弹层一直顶到状态栏底下
            // （站主 2026-12-02 反馈「弹窗顶的太高」）——现在内容再长也留一块天，
            // 底部按钮固定不动，不用滚到底才够得着。
            val maxBody = LocalConfiguration.current.screenHeightDp.dp * 0.62f
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBody)
                    .verticalScroll(rememberScrollState()),
            ) {
                // modal 对同心圆角：弹层外框 radiusPop，弹层内输入框组用 radiusIn
                // （与网页 dialog.app-modal 内 .field 用 --radius-in-modal 同一对公式）。
                // 用 LocalPalette 覆盖 radiusField，弹层里的 AppField / DateField 自动跟随，页面上的仍是 radiusField。
                CompositionLocalProvider(LocalPalette provides p.copy(radiusField = p.radiusIn)) {
                    content()
                }
            }
            if (onSave != null) {
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("取消", Modifier.weight(1f)) { onClose() }
                    PrimaryButton(saveText, Modifier.weight(1f), loading = saving) { onSave() }
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

/**
 * 弹层底部的小号删除按钮。
 *
 * 一次点击不会直接删：先就地变成「确认删除」，3.5 秒内没有再点就退回。
 * 与网页端 `data-confirm` 是同一套做法 —— 不弹对话框、不打断流程，
 * 确认放在用户本来就要点的地方。
 */
@Composable
fun SheetDelete(
    label: String = "删除",
    confirmText: String = "确认$label",
    icon: String = "trash-2",
    onClick: () -> Unit,
) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(3500)
            armed = false
        }
    }
    TinyAction(
        text = if (armed) confirmText else label,
        icon = icon,
        danger = true,
        onClick = { if (armed) onClick() else armed = true },
    )
}
