package com.pushdeer.os.ui.compose.page.main

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pushdeer.os.R
import com.pushdeer.os.MainActivity
import com.pushdeer.os.data.api.data.response.UserInfo
import com.pushdeer.os.holder.RequestHolder
import com.pushdeer.os.ui.compose.componment.SettingItem
import com.pushdeer.os.ui.navigation.Page
import com.pushdeer.os.ui.theme.MBlue
import com.pushdeer.os.ui.theme.MainBlue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@ExperimentalMaterialApi
@Composable
fun SettingPage(requestHolder: RequestHolder) {
    MainPageFrame(
        titleStringId = Page.Settings.labelStringId,
        showSideIcon = false
    ) {
        var showLoginMethod by remember {
            mutableStateOf(false)
        }

        // 两个分组的展开状态提到最外层：列表滚动时 item 会被回收，放在 item 里会莫名收起
        var keepAliveExpanded by remember { mutableStateOf(false) }
        var otherExpanded by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            requestHolder.coroutineScope.launch {
                delay(300)
                showLoginMethod = true
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // 底部导航栏是覆盖在内容上的，留出 80dp 才能把最后一项滑到导航栏上方
            contentPadding = PaddingValues(bottom = 80.dp)
        ) {
            item {
                Card(
                    elevation = 5.dp,
                    modifier = Modifier.padding(bottom = 16.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MainBlue)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                    ) {
                        SettingItem(
                            text = "${stringResource(id = R.string.main_setting_user_hi)} ${requestHolder.pushDeerViewModel.userInfo.name} !",
                            buttonString = stringResource(id = R.string.main_setting_user_logout),
                            paddingValues = PaddingValues(bottom = 0.dp),
                            onItemClick = {}
                        ) {
                            requestHolder.pushDeerViewModel.deviceList
                                .filter { it.device_id == requestHolder.settingStore.thisDeviceId }
                                .forEach { requestHolder.device.deviceRemove(it) }
                            requestHolder.settingStore.userToken = ""
                            requestHolder.pushDeerViewModel.token = ""  // 同时清空内存登录态，否则重新登录会被旧token短路
                            requestHolder.globalNavController.navigate("login") {
                                requestHolder.globalNavController.popBackStack()
                                requestHolder.pushDeerViewModel.userInfo = UserInfo()
                            }
                            requestHolder.alert.alert(
                                title = R.string.global_alert_title_alert,
                                content = R.string.main_setting_alert_logout,
                                onOk = {}
                            )
                        }
                        AnimatedVisibility(
                            visible = showLoginMethod,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {

                            // LoginMethod Row
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp, start = 6.dp, end = 6.dp, top = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                // wx 登陆按钮
                                Row(
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(0.5F)
                                        .clickable {
                                            if (requestHolder.pushDeerViewModel.userInfo.isWeChatLogin) {
                                                requestHolder.alert.alert(
                                                    title = "Hey",
                                                    content = "你已经通过 微信账号 成功登陆咯！",
                                                    onOk = {})
                                            } else {
                                                requestHolder.alert.alert(
                                                    title = "绑定或迁移由 微信账号 创建的账号",
                                                    content = "请注意，如果你将要登陆的 微信账号 已经在此登陆过，其设备列表将会与当前账号合并， PushKey 将会在合并时丢失。",
                                                    onOk = requestHolder.weChatLogin.login
                                                )
                                            }
                                        }
                                ) {
                                    LoginMethod(
                                        isLogin = requestHolder.pushDeerViewModel.userInfo.isWeChatLogin,
                                        id = R.drawable.ic_wechat_colored
                                    )

                                }

                                // apple 登陆按钮
                                Row(
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(0.5F)
                                        .clickable {
                                            if (requestHolder.pushDeerViewModel.userInfo.isAppleLogin) {
                                                requestHolder.alert.alert(
                                                    title = "Hey",
                                                    content = "你已经通过 Apple Id 成功登陆咯！",
                                                    onOk = {})
                                            } else {
                                                requestHolder.alert.alert(
                                                    title = "绑定或迁移由 Apple Id 创建的账号",
                                                    content = "请注意，如果你将要用来登陆 PushDeer 的 Apple Id 已经在此登陆过，其设备列表将会与当前账号合并， PushKey 将会在合并时丢失。",
                                                    onOk = requestHolder.appleLogin.login
                                                )
                                            }
                                        }
                                ) {
                                    LoginMethod(
                                        isLogin = requestHolder.pushDeerViewModel.userInfo.isAppleLogin,
                                        id = R.drawable.ic_apple_colored
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }

            // ===== Server酱 转发开关（独立一项，放在保活增强上面） =====
            item {
                Column {
                    var forwardEnabled by remember {
                        mutableStateOf(requestHolder.settingStore.serverChanEnabled)
                    }
                    var showKeyDialog by remember { mutableStateOf(false) }

                    SettingToggleRow(
                        label = "关闭通知启用Server酱",
                        checked = forwardEnabled,
                        onChange = { enabled ->
                            if (enabled && requestHolder.settingStore.serverChanKey.trim().isEmpty()) {
                                // 还没填 SendKey，先弹输入框；保存成功后开关才真正打开
                                showKeyDialog = true
                            } else {
                                forwardEnabled = enabled
                                requestHolder.settingStore.serverChanEnabled = enabled
                            }
                        }
                    )

                    // 打开开关后才展开 SendKey 设置
                    AnimatedVisibility(
                        visible = forwardEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(8.dp))

                            val hasServerChanKey =
                                requestHolder.settingStore.serverChanKey.trim().isNotEmpty()
                            SettingChoiceRow(
                                text = if (hasServerChanKey) {
                                    "推送地址：已设置 · 点击修改"
                                } else {
                                    "推送地址：未设置 · 点击填写"
                                }
                            ) { showKeyDialog = true }

                            val forwardErr = requestHolder.settingStore.lastForwardError
                            Text(
                                text = if (forwardErr.isEmpty()) {
                                    "开启后不再弹系统通知，改为发到微信（Server酱 免费版每天 5 条）；关闭则照常本地通知。"
                                } else {
                                    "上次转发失败：$forwardErr"
                                },
                                fontSize = 13.sp,
                                color = Color(0xFF888888),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                            )
                        }
                    }

                    if (showKeyDialog) {
                        var keyText by remember {
                            mutableStateOf(requestHolder.settingStore.serverChanKey)
                        }
                        AlertDialog(
                            onDismissRequest = { showKeyDialog = false },
                            title = { Text("推送地址 / SendKey") },
                            text = {
                                Column {
                                    OutlinedTextField(
                                        value = keyText,
                                        onValueChange = { keyText = it },
                                        singleLine = true,
                                        label = { Text("SendKey 或完整 URL") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "两种填法：\n① 只填 SendKey（SCT 开头）→ 走 Server酱 Turbo（微信）\n② 填完整 URL → 走 Server酱³ 或自建 webhook，例如\n   https://<uid>.push.ft07.com/send/<sctp…>.send\nServer酱³ 的 uid 与 sendkey 在 sc3.ft07.com 控制台。",
                                        fontSize = 12.sp,
                                        color = Color(0xFF888888),
                                        modifier = Modifier.padding(top = 8.dp)
                                    )

                                    // 两个官网链接（链接文字就是 URL），和上面的灰色说明左对齐
                                    Spacer(modifier = Modifier.height(12.dp))
                                    DialogLinkLine(
                                        label = "Server酱",
                                        smallSuffix = "³",
                                        url = "https://sc3.ft07.com",
                                        onClick = {
                                            openUrl(requestHolder.myActivity, "https://sc3.ft07.com")
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    DialogLinkLine(
                                        label = "Server酱",
                                        smallSuffix = "Turbo",
                                        url = "https://sct.ftqq.com",
                                        onClick = {
                                            openUrl(requestHolder.myActivity, "https://sct.ftqq.com")
                                        }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val trimmed = keyText.trim()
                                    requestHolder.settingStore.serverChanKey = trimmed
                                    requestHolder.settingStore.serverChanEnabled = trimmed.isNotEmpty()
                                    forwardEnabled = trimmed.isNotEmpty()
                                    showKeyDialog = false
                                }) {
                                    Text("保存", color = Color(0xFF3B4789))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showKeyDialog = false }) {
                                    Text("取消", color = Color(0xFF3B4789))
                                }
                            }
                        )
                    }
                }
            }


            item {
                Spacer(modifier = Modifier.height(16.dp))
            }

            // ===== 分组一：保活增强（内含「开机自启/网络自愈」与「隐藏最近任务」） =====
            item {
                Column {
                    SettingGroupHeader(
                        title = "保活增强",
                        expanded = keepAliveExpanded,
                        onToggle = { keepAliveExpanded = !keepAliveExpanded }
                    )
                    AnimatedVisibility(
                        visible = keepAliveExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(8.dp))

                            var keepAliveEnabled by remember {
                                mutableStateOf(requestHolder.settingStore.keepAliveEnabled)
                            }
                            SettingToggleRow(
                                label = "开机自启 / 网络自愈",
                                checked = keepAliveEnabled,
                                onChange = { enabled ->
                                    keepAliveEnabled = enabled
                                    requestHolder.settingStore.keepAliveEnabled = enabled
                                }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            var hideFromRecents by remember {
                                mutableStateOf(requestHolder.settingStore.hideFromRecents)
                            }
                            SettingToggleRow(
                                label = "隐藏最近任务",
                                checked = hideFromRecents,
                                onChange = { enabled ->
                                    hideFromRecents = enabled
                                    requestHolder.settingStore.hideFromRecents = enabled
                                    // 即时应用最近任务隐藏（参考 gkd 方案）
                                    (requestHolder.myActivity as? MainActivity)
                                        ?.applyExcludeFromRecents(enabled)
                                }
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }

            // ===== 分组二：其他设置（内含「轮询间隔」与「失败提醒」） =====
            item {
                Column {
                    SettingGroupHeader(
                        title = "其他设置",
                        expanded = otherExpanded,
                        onToggle = { otherExpanded = !otherExpanded }
                    )
                    AnimatedVisibility(
                        visible = otherExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(8.dp))

                            // 原版自带的开关，挪进「其他设置」
                            var useInnerWebView by remember {
                                mutableStateOf(requestHolder.settingStore.useInnerWebView)
                            }
                            SettingToggleRow(
                                label = "Use Inner WebView",
                                checked = useInnerWebView,
                                onChange = { enabled ->
                                    useInnerWebView = enabled
                                    requestHolder.settingStore.useInnerWebView = enabled
                                }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            // 轮询间隔
                            var intervalSec by remember {
                                mutableStateOf(requestHolder.settingStore.pollIntervalSeconds)
                            }
                            var showIntervalDialog by remember { mutableStateOf(false) }
                            val intervalOptions = listOf(
                                30 to "30秒", 60 to "1分钟", 180 to "3分钟", 300 to "5分钟",
                                600 to "10分钟", 1800 to "30分钟", 3600 to "1小时",
                                10800 to "3小时", 21600 to "6小时"
                            )
                            val currentLabel = intervalOptions
                                .firstOrNull { it.first == intervalSec }?.second ?: "${intervalSec}秒"
                            SettingChoiceRow(text = "轮询间隔：$currentLabel") {
                                showIntervalDialog = true
                            }
                            if (showIntervalDialog) {
                                AlertDialog(
                                    onDismissRequest = { showIntervalDialog = false },
                                    title = { Text("轮询间隔") },
                                    text = {
                                        Column {
                                            intervalOptions.forEach { (sec, label) ->
                                                Text(
                                                    text = if (sec == intervalSec) "$label ✓" else label,
                                                    fontSize = 18.sp,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            intervalSec = sec
                                                            requestHolder.settingStore.pollIntervalSeconds = sec
                                                            showIntervalDialog = false
                                                        }
                                                        .padding(vertical = 12.dp)
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {},
                                    dismissButton = {
                                        TextButton(onClick = { showIntervalDialog = false }) {
                                            Text("取消", color = Color(0xFF3B4789))
                                        }
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // 失败提醒
                            var remindHours by remember {
                                mutableStateOf(requestHolder.settingStore.failureRemindHours)
                            }
                            var showRemindDialog by remember { mutableStateOf(false) }
                            val remindOptions = listOf(
                                0 to "关闭",
                                -1 to "1分钟（测试用 费电）",
                                1 to "1小时", 3 to "3小时", 6 to "6小时"
                            )
                            val remindLabel = remindOptions
                                .firstOrNull { it.first == remindHours }?.second ?: "${remindHours}小时"
                            SettingChoiceRow(text = "失败提醒：$remindLabel") {
                                showRemindDialog = true
                            }
                            if (showRemindDialog) {
                                AlertDialog(
                                    onDismissRequest = { showRemindDialog = false },
                                    title = { Text("失败提醒") },
                                    text = {
                                        Column {
                                            remindOptions.forEach { (hours, label) ->
                                                Text(
                                                    text = if (hours == remindHours) "$label ✓" else label,
                                                    fontSize = 18.sp,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            remindHours = hours
                                                            requestHolder.settingStore.failureRemindHours = hours
                                                            showRemindDialog = false
                                                        }
                                                        .padding(vertical = 12.dp)
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {},
                                    dismissButton = {
                                        TextButton(onClick = { showRemindDialog = false }) {
                                            Text("取消", color = Color(0xFF3B4789))
                                        }
                                    }
                                )
                            }

                            // 电池优化豁免：Doze 会掐断夜间网络，导致半夜的推送早上才出现
                            Spacer(modifier = Modifier.height(8.dp))
                            val batteryCtx = requestHolder.myActivity
                            val ignoring = isIgnoringBatteryOptimizations(batteryCtx)
                            SettingChoiceRow(
                                text = if (ignoring) {
                                    "电池优化：已忽略（推荐）"
                                } else {
                                    "电池优化：未忽略 · 点击去设置"
                                }
                            ) {
                                openBatteryOptimizationSettings(batteryCtx)
                            }

                            Text(
                                text = "「未忽略」时系统会在夜间进入 Doze，切断后台网络，导致推送要等解锁手机后才补上。允许忽略电池优化后不再受限制。",
                                fontSize = 13.sp,
                                color = Color(0xFF888888),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                            )

                            Text(
                                text = "收到含「失败」「失效」的推送后，按上面的间隔重复提醒；收到含「成功」的推送自动停止。",
                                fontSize = 14.sp,
                                color = Color(0xFF888888),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 诊断信息：上次轮询时间 / 最近一次失败原因（判断是否被 Doze 冻住）
            item {
                // 每 30 秒刷新一次，"x 秒前 / x 分钟前"才会跟着走
                var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(30_000)
                        nowTick = System.currentTimeMillis()
                    }
                }
                Text(
                    text = buildPollStatusText(
                        requestHolder.settingStore.lastPollAt,
                        requestHolder.settingStore.lastPollError,
                        nowTick
                    ),
                    fontSize = 13.sp,
                    color = Color(0xFF888888),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }

            // ===== 原版条目：喜欢 PushDeer 吗 / LogDog 移到底部 =====
            item {
                SettingItem(
                    text = stringResource(id = R.string.main_setting_douyoulike),
                    buttonString = stringResource(id = R.string.main_setting_btn_like)
                ) {
                    val uri = Uri.parse("market://details?id=com.pushdeer.os")
                    Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }.let {
                        try {
                            requestHolder.myActivity.startActivity(it)
                        } catch (e: Exception) {
                            Log.d("WH_", "SettingPage: ${e.localizedMessage}")
                        }
                    }
                }
            }

            item {
                SettingItem(
                    text = stringResource(id = R.string.main_setting_logdog),
                    buttonString = stringResource(id = R.string.main_setting_logdog_open)
                ) {
                    requestHolder.globalNavController.navigate("logdog")
                }
            }
        }
    }
}

/**
 * 当前 App 是否已被排除在电池优化之外（M 以下没有 Doze，视为已忽略）。
 */
private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    return try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    } catch (e: Exception) {
        false
    }
}

/**
 * 打开"是否允许忽略电池优化"的系统弹窗；个别 ROM 没有直达入口时退回电池优化列表。
 */
private fun openBatteryOptimizationSettings(context: Context) {
    try {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${context.packageName}"))
        direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(direct)
        return
    } catch (e: Exception) {
        Log.d("WH_", "direct battery dialog failed: ${e.localizedMessage}")
    }
    try {
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        list.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(list)
    } catch (e: Exception) {
        Log.d("WH_", "battery settings list failed: ${e.localizedMessage}")
    }
}

/**
 * 底部诊断文字：上次轮询时间 + 距今多久 + 最近一次失败原因。
 * now 由界面每 30 秒刷新一次，避免"x 分钟前"一直不动。
 */
private fun buildPollStatusText(lastAt: Long, error: String, now: Long): String {
    if (lastAt <= 0L) {
        return if (error.isEmpty()) "上次轮询：暂无记录" else "上次轮询失败：$error"
    }
    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lastAt))
    val seconds = ((now - lastAt) / 1000L).coerceAtLeast(0L)
    val ago = when {
        seconds < 60 -> "$seconds 秒前"
        seconds < 3600 -> "${seconds / 60} 分钟前"
        seconds < 24 * 3600 -> "${seconds / 3600} 小时前"
        else -> "${seconds / (24 * 3600)} 天前"
    }
    val tail = if (error.isEmpty()) "状态正常" else "最近失败：$error"
    return "上次轮询：$time（$ago）· $tail"
}

/**
 * 分组标题行：点一下展开 / 收起下面的内容。
 */
@Composable
private fun SettingGroupHeader(title: String, expanded: Boolean, onToggle: () -> Unit) {
    // 展开时整行变成"开关打开"的深色样式（蓝底白字），收起时是蓝框空心
    val bg by animateColorAsState(
        targetValue = if (expanded) MaterialTheme.colors.MBlue else MaterialTheme.colors.surface
    )
    val bd by animateColorAsState(
        targetValue = if (!expanded) MainBlue else Color.Transparent
    )
    val fg by animateColorAsState(
        targetValue = if (expanded) Color.White else MaterialTheme.colors.MBlue
    )
    // 用 Card 包一层，和原版 SettingItem 一样有 5dp 投影（elevation）
    Card(
        elevation = 5.dp,
        shape = RoundedCornerShape(8.dp),
        backgroundColor = bg,
        border = BorderStroke(1.dp, bd)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clickable { onToggle() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = fg,
                fontSize = 18.sp,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            )
            Text(
                text = if (expanded) "▲" else "▼",
                color = fg,
                fontSize = 14.sp,
                modifier = Modifier.padding(end = 16.dp)
            )
        }
    }
}

/**
 * 开关行：沿用 App 原有的样式（蓝底 + 对勾 / 空框 + 叉号）。
 */
@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val bg by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colors.MBlue else Color.Transparent
    )
    val bd by animateColorAsState(targetValue = if (!checked) MainBlue else Color.Transparent)
    val fg by animateColorAsState(targetValue = if (checked) Color.White else MaterialTheme.colors.MBlue)
    Card(
        elevation = 5.dp,
        shape = RoundedCornerShape(8.dp),
        backgroundColor = MaterialTheme.colors.surface,
        border = BorderStroke(1.dp, bd)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clickable { onChange(!checked) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(0.7F)
                    .height(60.dp)
                    .background(color = bg, shape = RoundedCornerShape(8.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(text = label, color = fg, fontSize = 18.sp)
                AnimatedVisibility(visible = checked) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "",
                        tint = fg
                    )
                }
            }
            AnimatedVisibility(visible = !checked) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "",
                    tint = fg,
                    modifier = Modifier.padding(horizontal = 22.dp)
                )
            }
        }
    }
}

/**
 * 选择行：右侧值由调用方拼进 label，点一下弹选择框。
 */
@Composable
private fun SettingChoiceRow(text: String, onClick: () -> Unit) {
    Card(
        elevation = 5.dp,
        shape = RoundedCornerShape(8.dp),
        backgroundColor = MaterialTheme.colors.surface,
        border = BorderStroke(1.dp, MainBlue)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clickable { onClick() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                color = MaterialTheme.colors.MBlue,
                fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
fun IconYes() {
    Icon(
        painter = painterResource(id = R.drawable.ic_okok2),
        contentDescription = "",
        tint = MainBlue,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
fun IconNo() {
    Icon(
        painter = painterResource(id = R.drawable.ic_okok2),
        contentDescription = "",
        tint = Color.Gray,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
fun LoginMethod(isLogin: Boolean, @DrawableRes id: Int) {
    Row(
        modifier = Modifier.width(70.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isLogin)
            IconYes()
        else
            IconNo()
        Image(
            painter = painterResource(id = id),
            contentDescription = "",
            modifier = Modifier
                .padding(vertical = 12.dp)
                .size(35.dp),
        )
    }
}
/**
 * 弹窗里的小链接（带下划线），用于跳转 Server酱³ / Turbo 首页。
 */
@Composable
private fun DialogLinkLine(label: String, smallSuffix: String, url: String, onClick: () -> Unit) {
    val linkColor = Color(0xFF3B4789)
    val annotated = buildAnnotatedString {
        withStyle(SpanStyle(color = linkColor, fontSize = 14.sp)) { append(label) }
        // 小字后缀：³ 本来就是上标字符，Turbo 用更小字号模仿上标效果
        withStyle(SpanStyle(color = linkColor, fontSize = 9.sp)) { append(smallSuffix) }
        withStyle(SpanStyle(color = linkColor, fontSize = 12.sp)) { append("：") }
        withStyle(
            SpanStyle(color = linkColor, fontSize = 12.sp, textDecoration = TextDecoration.Underline)
        ) { append(url) }
    }
    Text(
        text = annotated,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    )
}

/**
 * 用系统浏览器打开网页。
 */
private fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Log.d("WH_", "openUrl failed: ${e.localizedMessage}")
    }
}
