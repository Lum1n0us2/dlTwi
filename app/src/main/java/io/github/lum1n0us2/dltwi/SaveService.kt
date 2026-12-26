package io.github.lum1n0us2.dltwi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

data class Progress(val fraction: Float, val label: String, val file: String)
data class Outcome(val message: String, val success: Boolean)

object Transfers {
    var batch: Batch? = null
        private set
    var progress: Progress? = null
        private set
    var outcome: Outcome? = null
    var listener: (() -> Unit)? = null
    val cancelled = AtomicBoolean()

    fun start(context: Context, selection: Batch) {
        if (batch != null || selection.files.isEmpty()) return
        cancelled.set(false)
        batch = selection
        outcome = null
        show(Progress(0f, "준비 중", ""))
        try {
            context.startForegroundService(Intent(context, SaveService::class.java))
        } catch (_: RuntimeException) {
            finish(Outcome("저장을 시작하지 못했어요. 앱을 열고 다시 시도해 주세요.", false))
        }
    }

    fun cancel() {
        cancelled.set(true)
        show(Progress(progress?.fraction ?: 0f, "취소 중", ""))
    }

    fun show(value: Progress) {
        progress = value
        listener?.invoke()
    }

    fun finish(result: Outcome) {
        batch = null
        progress = null
        outcome = result
        listener?.invoke()
    }
}

class SaveService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var working = false
    private val manager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?) = null

    private fun notification(p: Progress): Notification {
        val home = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(this, 1,
            Intent(this, SaveService::class.java).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "downloads")
            .setSmallIcon(R.drawable.download)
            .setContentTitle("LumiTwiTake 저장 중 " + p.file)
            .setContentText(p.label)
            .setProgress(100, (p.fraction * 100).toInt(), p.fraction == 0f)
            .setContentIntent(home)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "취소", cancel).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val batch = Transfers.batch
        if (batch == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == "cancel") Transfers.cancel()
        if (working) return START_NOT_STICKY
        working = true
        manager.createNotificationChannel(
            NotificationChannel("downloads", "파일 저장", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(1, notification(Transfers.progress!!))
        thread(name = "LumiTwiTake-save") {
            val result = save(batch)
            main.post {
                working = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                Transfers.finish(result)
            }
        }
        return START_NOT_STICKY
    }

    private fun save(batch: Batch): Outcome {
        val library = (application as DlTwi).library
        val stopped = Transfers.cancelled
        val count = batch.files.size
        val limit = getSharedPreferences("options", MODE_PRIVATE).getInt("parallel", 1).coerceIn(1, 3)
        var lastUpdate = 0L
        var lastNotification = 0L
        val queue = TransferQueue(count, limit) { fraction, ordinal, unknownBytes ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastUpdate >= 100) {
                lastUpdate = now
                val label = if (unknownBytes > 0 && count == 1)
                    android.text.format.Formatter.formatShortFileSize(this, unknownBytes)
                else "${(fraction * 100).toInt()}%"
                val progress = Progress(fraction, label, "$ordinal/$count")
                main.post {
                    if (!stopped.get() && Transfers.batch === batch) {
                        Transfers.show(progress)
                        if (now - lastNotification >= 1000) {
                            manager.notify(1, notification(progress))
                            lastNotification = now
                        }
                    }
                }
            }
        }
        // HLS can hold a complete media fragment in memory. Process only one of those at a time.
        val hlsLock = Any()
        val saved = queue.run(stopped::get) { index, report ->
            val file = batch.files[index]
            val name = (batch.author.ifEmpty { "X" }) + "_" + batch.id + "_" + file.number +
                if (file.cover) "_cover" else ""
            val entry = if (file.format.hls) synchronized(hlsLock) {
                if (stopped.get()) throw java.util.concurrent.CancellationException()
                library.publish(name, FileType.MP4, stopped::get) { output ->
                    Hls.write(file.format, output, stopped::get, { done, sum ->
                        report(done.toLong(), sum.toLong())
                    })
                }
            } else Network.download(file.format, file.photo) { type, input, size ->
                library.write(name, type, input, size, stopped::get) { bytes -> report(bytes, size) }
            }
            library.record(entry)
        }
        return when {
            saved == count -> Outcome("파일 ${saved}개를 Download/LumiTwiTake에 저장했어요.", true)
            stopped.get() -> Outcome(if (saved == 0) "저장을 취소했어요." else "${saved}개를 저장하고 나머지는 취소했어요.", false)
            else -> Outcome("${count}개 중 ${saved}개 저장. 인터넷 연결과 저장 공간을 확인한 뒤 다시 시도해 주세요.", false)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Transfers.cancel()
        stopSelf()
    }
}
