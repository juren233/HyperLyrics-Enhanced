package com.juren233.hyperlyricsenhanced.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.AndroidUiDispatcher
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.time.Duration
import kotlin.coroutines.ContinuationInterceptor

/**
 * Compose 主线程调度器（[AndroidUiDispatcher.Main]）整个测试进程只有一个，测试之间不重建。
 * 它排了任务就记下「已投递」，投递出去的主线程消息执行时才清掉这个记号。测试结束时 Robolectric 会清空
 * 主线程消息队列，还没执行的那条消息被丢掉，记号就一直留着，之后排的任务再也不投递：后面测试里改状态不再重组。
 * 测试收尾时用 [closeActivity] 把这些任务跑完，再用 [pendingWork] 确认没有留下。
 */
object ComposeMainDispatcher {

    private val dispatcher: AndroidUiDispatcher
        get() = AndroidUiDispatcher.Main[ContinuationInterceptor] as AndroidUiDispatcher

    private fun field(name: String): Any? =
        AndroidUiDispatcher::class.java.getDeclaredField(name).apply { isAccessible = true }.get(dispatcher)

    /** 调度器里还没跑的任务；全部跑完时返回 null。 */
    fun pendingWork(): String? {
        val trampolineScheduled = field("scheduledTrampolineDispatch") as Boolean
        val frameScheduled = field("scheduledFrameDispatch") as Boolean
        val trampolined = (field("toRunTrampolined") as Collection<*>).size
        val onFrame = (field("toRunOnFrame") as Collection<*>).size
        if (!trampolineScheduled && !frameScheduled && trampolined == 0 && onFrame == 0) return null
        return "主线程任务已投递=$trampolineScheduled 排队 $trampolined 个，下一帧已投递=$frameScheduled 排队 $onFrame 个"
    }

    /** 清空内容、销毁 Activity，再推进主线程，把销毁过程排给 Compose 调度器的任务跑完。 */
    fun closeActivity(controller: ActivityController<out ComponentActivity>) {
        controller.get().setContent { }
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }
}
