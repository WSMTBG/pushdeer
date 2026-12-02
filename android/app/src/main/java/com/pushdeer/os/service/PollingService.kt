package com.pushdeer.os.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.pushdeer.os.App
import com.pushdeer.os.MainActivity
import com.pushdeer.os.data.api.PushDeerApi
import com.pushdeer.os.data.api.data.response.Message
import com.pushdeer.os.data.repository.MessageRepository
import com.pushdeer.os.store.SettingStore
import com.pushdeer.os.util.NotificationUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 后台轮询服务：定时拉取 PushDeer 消息列表，
 * 发现新消息后用安卓系统通知弹出。
 * 替代已废弃的小米推送通道。
 */
class PollingService : Service() {

    companion object {
        private const val TAG = "PollingService"
        private const val SERVICE_NOTIFICATION_ID = 1001
        private const val FAILURE_REMIND_NOTIFICATION_ID = 1003
        private const val SERVICE_CHANNEL_ID = "polling_service"

        // 每条消息用独立通知 ID，避免后到的把先到的顶掉（只留最新一条）
        // 基准值避开上面三个固定 ID，取模防止极端情况下溢出
        private const val MESSAGE_NOTIFICATION_ID_BASE = 2000
        private const val MESSAGE_NOTIFICATION_ID_RANGE = 100_000

        // 同组通知，系统会把多条折叠成一堆显示，点开展开
        private const val MESSAGE_GROUP_KEY = "pushdeer_messages"

        // 失败提醒的检查节拍（60 秒一次，与轮询间隔无关，保证提醒按小时准点）
        private const val FAILURE_CHECK_INTERVAL_MS = 60_000L

        // 等待轮询的切片：每 5 秒看一次设置，改了间隔能立刻生效
        private const val POLL_WAIT_SLICE_MS = 5_000L

        // 服务重启后最多补发几条停机期间的消息，避免一次炸一堆
        private const val MAX_STARTUP_CATCHUP = 5

        // 关键字：命中失败词进入失败状态；命中成功词退出
        private val FAILURE_KEYWORDS = listOf("失败", "失效")
        private const val SUCCESS_KEYWORD = "成功"

        fun start(context: Context) {
            val intent = Intent(context, PollingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var api: PushDeerApi
    private lateinit var settingStore: SettingStore
    private lateinit var messageRepository: MessageRepository
    private var lastMaxId: Int = -1
    private var consecutiveFailures = 0
    private var lastInvalidNotifiedToken = ""

    override fun onCreate() {
        super.onCreate()
        val app = application as App
        api = app.apiService
        settingStore = app.storeKeeper.settingStore
        messageRepository = app.repositoryKeeper.messageRepository

        NotificationUtil.setupChannel(this)
        createServiceChannel()
        startForeground(SERVICE_NOTIFICATION_ID, buildServiceNotification())

        scope.launch {
            // 首次拉取：用"上次处理过的消息 id"判断哪些还没通知过。
            // 首次安装（没有记录）→ 只记录、不补发历史；服务重启 → 把停机期间到的补发出来（最多 5 条）
            try {
                val first = api.messageList(settingStore.userToken)
                val all = first.content?.messages.orEmpty()
                all.forEach { messageRepository.insert(it) }
                val maxId = all.maxOfOrNull { it.id } ?: -1
                val lastSeen = settingStore.lastSeenMessageId
                if (lastSeen > 0) {
                    val pending = all.filter { it.id > lastSeen }
                        .sortedBy { it.id }
                        .takeLast(MAX_STARTUP_CATCHUP)
                    for (m in pending) {
                        if (shouldForwardToServerChan()) forwardToServerChan(m) else showNotification(m)
                        updateFailureState(m)
                    }
                }
                if (maxId > 0) settingStore.lastSeenMessageId = maxId
                lastMaxId = maxId
            } catch (e: Exception) {
                // 网络异常忽略，下轮重试
            }
            while (isActive) {
                // 轮询间隔可在设置页选择（30秒~6小时）。
                // 这里用 5 秒一片地等，每片重新读一次设置：
                // 这样把间隔从 5 分钟改成 30 秒能立刻生效，而不是等当前 delay 睡满
                waitNextPoll()
                try {
                    poll()
                } catch (e: Exception) {
                    // 网络异常静默，下一轮再试；把原因记下来，设置页底部可见
                    settingStore.lastPollError = e.localizedMessage ?: e.javaClass.simpleName
                }
            }
        }

        // 失败提醒：独立节拍检查，不受轮询间隔影响（轮询可能设成 6 小时）
        scope.launch {
            while (isActive) {
                delay(FAILURE_CHECK_INTERVAL_MS)
                try {
                    checkFailureReminder()
                } catch (e: Exception) {
                    // 忽略，下一拍再试
                }
            }
        }
    }

    /**
     * 等到下一次轮询。按 5 秒一片循环，期间每片都重新读设置，
     * 这样在设置页把间隔从 5 分钟改成 30 秒，最多 5 秒就生效。
     */
    private suspend fun waitNextPoll() {
        var waited = 0L
        while (true) {
            // 每片都重新读间隔：把 5 分钟改成 30 秒能立刻生效
            val targetMs = settingStore.pollIntervalSeconds.coerceAtLeast(1) * 1000L
            if (waited >= targetMs) break
            val slice = minOf(POLL_WAIT_SLICE_MS, targetMs - waited)
            delay(slice)
            waited += slice
        }
    }

    private suspend fun poll() {
        val token = settingStore.userToken
        if (token.isEmpty()) {
            stopSelf()
            return
        }
        val resp = api.messageList(token)
        if (resp.code != 0) {
            // 业务错误（如 token 失效）：连续 3 次判定登录失效
            consecutiveFailures++
            settingStore.lastPollError = "接口返回 code=${resp.code}"
            if (consecutiveFailures >= 3) {
                handleInvalidToken(token)
            }
            return
        }
        consecutiveFailures = 0
        // 记一次成功的轮询时间，设置页底部会显示"上次轮询：x 分钟前"
        settingStore.lastPollAt = System.currentTimeMillis()
        settingStore.lastPollError = ""
        val messages = resp.content?.messages ?: return
        if (messages.isEmpty()) return

        val newMax = messages.maxOfOrNull { it.id } ?: return
        if (newMax <= lastMaxId) return // 无新消息

        val news = messages.filter { it.id > lastMaxId }.sortedBy { it.id }
        // 「关闭通知启用Server酱」开着走微信转发，否则照常弹本地通知；
        // 开了但没填 SendKey 时退回本地通知，避免漏消息
        val forward = shouldForwardToServerChan()
        for (m in news) {
            if (forward) forwardToServerChan(m) else showNotification(m)
            updateFailureState(m)
            messageRepository.insert(m)
        }
        lastMaxId = newMax
        settingStore.lastSeenMessageId = newMax
    }

    private fun shouldForwardToServerChan(): Boolean {
        return settingStore.serverChanEnabled && settingStore.serverChanKey.trim().isNotEmpty()
    }

    /**
     * 把消息转发到 Server酱（微信）或 Server酱³（App）。
     * 设置项支持两种写法：
     *   - 只填 SendKey（SCT 开头）→ 走 Turbo：https://sctapi.ftqq.com/<key>.send
     *   - 填完整 URL（http/https 开头）→ 直接 POST 到该地址，
     *     用于 Server酱³（https://<uid>.push.ft07.com/send/<sctp…>.send）或自定义 webhook
     * 失败不影响其它逻辑，只把原因记进 lastForwardError。
     */
    private suspend fun forwardToServerChan(message: Message) {
        val target = settingStore.serverChanKey.trim()
        if (target.isEmpty()) return

        val endpoint = when {
            target.startsWith("http://") || target.startsWith("https://") -> target
            else -> "https://sctapi.ftqq.com/$target.send"
        }

        val title = message.text ?: "PushDeer 消息"
        val desp = message.desp.orEmpty()
        try {
            val body = "title=" + URLEncoder.encode(title, "UTF-8") +
                "&desp=" + URLEncoder.encode(desp, "UTF-8")
            val conn = URL(endpoint).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }
                ?: ""
            if (code in 200..299) {
                settingStore.lastForwardError = ""
                Log.d(TAG, "forward to serverchan ok: ${text.take(120)}")
            } else {
                settingStore.lastForwardError = "HTTP $code"
                Log.d(TAG, "forward to serverchan failed: HTTP $code $text")
            }
            conn.disconnect()
        } catch (e: Exception) {
            settingStore.lastForwardError = e.localizedMessage ?: e.javaClass.simpleName
            Log.d(TAG, "forward to serverchan error: ${e.localizedMessage}")
        }
    }

    /**
     * 关键字驱动的失败提醒状态机：
     * - 命中「失败」「失效」→ 进入（或刷新）失败状态，从此刻开始计时
     * - 命中「成功」→ 退出失败状态，停止后续提醒
     *
     * 判定顺序很关键：
     * 1) 先只看标题（message.text）。标题写了「签到失败」就是失败，
     *    哪怕正文里含有「上次有效结果：签到成功」这类历史信息；
     * 2) 标题没写明确状态时，再看全文里失败词与成功词谁先出现，
     *    先出现的算数；同位置时按失败处理（预警宁可多提醒）。
     *
     * 早期的实现对"标题+正文"整段做 contains("成功")，会被正文里的
     * 「上次签到成功」误导，导致失败状态从未建立、也没有提醒。
     */
    private fun updateFailureState(message: Message) {
        val title = message.text.orEmpty()
        val body = message.desp.orEmpty()
        val raw = listOfNotNull(message.text, message.desp)
            .joinToString(" ")
            .trim()
        if (raw.isEmpty()) return

        val titleHasFailure = FAILURE_KEYWORDS.any { title.contains(it) }
        val titleHasSuccess = title.contains(SUCCESS_KEYWORD)

        when {
            titleHasFailure -> {
                enterFailureState(raw)
                return
            }
            titleHasSuccess -> {
                clearFailureState()
                return
            }
        }

        val failIdx = indexOfFirstKeyword(raw, FAILURE_KEYWORDS)
        val successIdx = raw.indexOf(SUCCESS_KEYWORD)
        if (failIdx < 0 && successIdx < 0) return

        val failureWins = when {
            failIdx >= 0 && successIdx < 0 -> true
            failIdx < 0 && successIdx >= 0 -> false
            else -> failIdx <= successIdx
        }
        if (failureWins) enterFailureState(raw) else clearFailureState()
    }

    private fun indexOfFirstKeyword(raw: String, keywords: List<String>): Int {
        var best = -1
        for (k in keywords) {
            val i = raw.indexOf(k)
            if (i >= 0 && (best < 0 || i < best)) best = i
        }
        return best
    }

    private fun enterFailureState(raw: String) {
        val now = System.currentTimeMillis()
        settingStore.failureSince = now
        // 触发的那条推送本身已经弹过通知，所以提醒计时从此刻开始
        settingStore.failureLastNotifyAt = now
        settingStore.failureMessage = raw.take(80)
    }

    private fun clearFailureState() {
        settingStore.failureSince = 0L
        settingStore.failureLastNotifyAt = 0L
        settingStore.failureMessage = ""
    }

    /**
     * 如果处于失败状态且距上次提醒已超过设定间隔，就再提醒一次。
     * 间隔在设置页可选：1分钟（测试用）/ 1小时 / 3小时 / 6小时，0 表示关闭。
     * 存储用 -1 表示"1 分钟测试模式"，避免为测试再引入一个字段。
     */
    private fun checkFailureReminder() {
        val hours = settingStore.failureRemindHours
        if (hours == 0) return
        val since = settingStore.failureSince
        if (since <= 0L) return

        val now = System.currentTimeMillis()
        val intervalMs = if (hours < 0) 60_000L else hours * 60L * 60L * 1000L
        if (now - settingStore.failureLastNotifyAt < intervalMs) return

        settingStore.failureLastNotifyAt = now
        val intervalLabel = if (hours < 0) "1 分钟（测试）" else "$hours 小时"
        showFailureReminderNotification(intervalLabel, since, now)
    }

    private fun showFailureReminderNotification(intervalLabel: String, since: Long, now: Long) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val elapsedMin = (now - since) / 60_000L
        val elapsed = when {
            elapsedMin < 60 -> "$elapsedMin 分钟"
            elapsedMin < 24 * 60 -> "${elapsedMin / 60} 小时"
            else -> "${elapsedMin / (24 * 60)} 天"
        }
        val reason = settingStore.failureMessage
        val text = if (reason.isEmpty()) {
            "已持续 $elapsed，每 $intervalLabel 提醒一次；收到含「成功」的推送后停止"
        } else {
            "已持续 $elapsed · 触发消息：$reason"
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            9002,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, NotificationUtil.HIGH_CHANNEL_ID)
            .setContentTitle("推送提示：仍处于失败状态")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(FAILURE_REMIND_NOTIFICATION_ID, notification)
    }

    /**
     * 检测到登录失效：清登录态并提醒用户重新登录（同一失效 token 只提醒一次）。
     */
    private fun handleInvalidToken(token: String) {
        if (lastInvalidNotifiedToken == token) return
        lastInvalidNotifiedToken = token
        // 清登录态：App 下次打开会直接进入登录页
        settingStore.userToken = ""
        // 弹提醒通知
        showInvalidTokenNotification()
        // 停止轮询（重新登录成功后会自动重启）
        stopSelf()
    }

    private fun showInvalidTokenNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            9001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, NotificationUtil.HIGH_CHANNEL_ID)
            .setContentTitle("PushDeer 登录已失效")
            .setContentText("点击重新登录，恢复消息通知")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(9001, notification)
    }

    private fun showNotification(message: Message) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val title = message.text ?: "PushDeer 消息"
        val content = if (!message.desp.isNullOrEmpty()) message.desp else message.text
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            message.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, NotificationUtil.HIGH_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(Notification.BigTextStyle().bigText(content ?: title))
            .setGroup(MESSAGE_GROUP_KEY)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        // 每条消息一个独立的通知 ID：连续收到多条时通知栏会并排显示，
        // 而不是互相覆盖只剩最后一条
        val notificationId = MESSAGE_NOTIFICATION_ID_BASE +
            (message.id % MESSAGE_NOTIFICATION_ID_RANGE)
        nm.notify(notificationId, notification)
    }

    private fun createServiceChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                "推送服务",
                NotificationManager.IMPORTANCE_MIN
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildServiceNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, SERVICE_CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("PushDeer 推送服务运行中")
            .setContentText("正在接收消息通知")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 保持服务，被系统回收后尝试重建
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
