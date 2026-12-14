package com.techflyers.compose.file.explorer.office

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import java.io.File

/**
 * Hosts LibreOfficeKit in the isolated `:office_service` process (android:process=":office_service").
 */
class OfficeEngineService : Service() {

    companion object {
        const val MSG_CONVERT = 1
        const val MSG_RESULT = 2
        const val KEY_INPUT = "input"
        const val KEY_OUTPUT = "output"
        const val KEY_PASSWORD = "password"
        const val KEY_FORMAT = "format"
        val ALLOWED_FORMATS = setOf("pdf", "xlsx")
        const val KEY_OK = "ok"
        const val KEY_ERROR = "error"
        const val KEY_NEEDS_PASSWORD = "needsPassword"
        private const val IDLE_KILL_MS = 60_000L

        private val mainHandler = Handler(Looper.getMainLooper())
        private val idleKill = Runnable { Process.killProcess(Process.myPid()) }
    }

    private lateinit var worker: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        mainHandler.removeCallbacks(idleKill)
        worker = HandlerThread("office-engine").apply { start() }
        messenger = Messenger(Handler(worker.looper) { msg -> handle(msg); true })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun handle(msg: Message) {
        if (msg.what != MSG_CONVERT) return
        mainHandler.removeCallbacks(idleKill)
        val data = msg.data
        val reply = Bundle()
        try {
            val input = File(requireNotNull(data.getString(KEY_INPUT)))
            val output = File(requireNotNull(data.getString(KEY_OUTPUT)))
            val format = data.getString(KEY_FORMAT)?.takeIf { it in ALLOWED_FORMATS } ?: "pdf"
            OfficeEngineRuntime.convertToPdf(this, input, output, data.getString(KEY_PASSWORD), format)
            reply.putBoolean(KEY_OK, true)
        } catch (e: OfficeEngineRuntime.ConversionException) {
            reply.putString(KEY_ERROR, e.message)
            reply.putBoolean(KEY_NEEDS_PASSWORD, e.needsPassword)
        } catch (t: Throwable) {
            reply.putString(KEY_ERROR, t.message ?: t.javaClass.simpleName)
        }
        try {
            msg.replyTo?.send(Message.obtain(null, MSG_RESULT).apply { this.data = reply })
        } catch (_: RemoteException) {}
        mainHandler.postDelayed(idleKill, IDLE_KILL_MS)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleKill)
        mainHandler.postDelayed(idleKill, IDLE_KILL_MS)
        worker.quitSafely()
        super.onDestroy()
    }
}
