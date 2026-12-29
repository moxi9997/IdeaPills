package dev.flash.capsule

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import java.io.File
import kotlin.concurrent.thread

internal class SystemVoiceSettings(private val host: Activity) {
    val card = SystemVoiceCard(host)
    private var stop: (() -> Unit)? = null
    private var prompt: AlertDialog? = null
    private var closed = false
    fun close() {
        closed = true
        stop?.invoke()
        prompt?.dismiss()
    }

    fun check() {
        if (closed) return
        stop?.invoke()
        card.render("系统离线识别", "检查中…", null) {}
        stop = SystemSpeech.run(host, null) { state, _ ->
            val enabled = SystemSpeech.enabled(host)
            val detail = when (state) {
                SystemSpeech.Status.UNSUPPORTED -> if (Build.VERSION.SDK_INT < 33)
                    "录音文件转写需要 Android 13 或更新版本。" else "手机未提供可用的系统离线识别服务。"
                SystemSpeech.Status.MISSING -> "系统未报告已安装的普通话模型。"
                SystemSpeech.Status.ERROR -> "无法确认系统是否支持普通话离线转写。"
                SystemSpeech.Status.BUSY -> "正在转写，稍后再试。"
                SystemSpeech.Status.READY -> if (enabled) {
                    if (BuildConfig.OFFLINE_ASR) "优先使用系统转写。失败时尝试已启用的应用语音包。"
                    else "优先使用系统转写。失败时保留原音，可长按重试。"
                } else
                    "系统已安装普通话模型。核对一次试转结果后即可优先使用。"
            }
            val ready = state == SystemSpeech.Status.READY
            val action = when {
                enabled -> "关闭系统优先"
                ready -> "试转最近一条录音"
                state == SystemSpeech.Status.ERROR || state == SystemSpeech.Status.BUSY -> "重新检查"
                else -> null
            }
            val hint = if (BuildConfig.OFFLINE_ASR || ready) "" else " 轻量版可继续录音，或覆盖安装标准版下载语音包。"
            card.render(if (enabled) "系统离线识别 · 优先" else "系统离线识别", detail + hint, action) {
                when {
                    enabled -> { SystemSpeech.enable(host, false); check() }
                    ready -> choose()
                    else -> check()
                }
            }
        }
    }

    private fun choose() {
        card.render("系统离线识别", "正在查找最近的录音…", null) {}
        thread(name = "voice-trial") {
            val file = Library.list(host.filesDir, false).firstOrNull { it.extension == "wav" }
            host.runOnUiThread {
                if (closed || host.isDestroyed || host.isFinishing) return@runOnUiThread
                if (file == null) {
                    card.render("还没有录音", "请先在首页录一句话，再回到这里试转。", null) {}
                    return@runOnUiThread
                }
                val date = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA).format(java.util.Date(file.lastModified()))
                var started = false
                prompt = AlertDialog.Builder(host).setTitle("试用系统离线识别")
                    .setMessage("将 $date 的录音交给系统离线服务试转，不改动原胶囊。部分手机可能会重新打开麦克风。若出现意外录音，请取消试用。")
                    .setNegativeButton("取消", null).setOnDismissListener { if (!started) check() }
                    .setPositiveButton("试转") { _, _ -> started = true; trial(file) }.show()
            }
        }
    }

    private fun trial(file: File) {
        card.render("正在试转", "试转结果不会写入胶囊。", "取消试转") { stop?.invoke(); check() }
        stop = SystemSpeech.run(host, file) { _, text ->
            if (closed || host.isDestroyed || host.isFinishing) return@run
            if (text.isBlank()) {
                card.render("未能完成试转", "未获得有效的文件转写结果，未开启系统优先。", "重试") { choose() }
            } else {
                prompt = AlertDialog.Builder(host).setTitle("这是原录音的内容吗？")
                    .setMessage(text + "\n\n仅在内容相符且没有重新开麦时启用。后续录音会优先交给系统离线服务。")
                    .setNegativeButton("暂不开启", null)
                    .setPositiveButton("开启系统优先") { _, _ -> SystemSpeech.enable(host, true) }
                    .setOnDismissListener { check() }.show()
            }
        }
    }
}
