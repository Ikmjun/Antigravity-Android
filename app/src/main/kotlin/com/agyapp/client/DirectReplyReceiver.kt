package com.agyapp.client

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.RemoteInput

/** 完成通知「回复」动作的接收器：把通知栏输入的文字发进对应会话。 */
class DirectReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REPLY) return
        val results = RemoteInput.getResultsFromIntent(intent) ?: return
        val text = results.getCharSequence(KEY_REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotEmpty() }
        val app = context.applicationContext as? AgyApp ?: return
        val session = app.session
        val main = Handler(Looper.getMainLooper())
        attempt(main, session, sessionId, text, 0)
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(RunService.DONE_NOTIFICATION_ID)
        }
    }

    private fun attempt(
        handler: Handler,
        session: AgySession,
        sessionId: String?,
        text: String,
        tries: Int,
    ) {
        handler.post {
            if (!session.sessionsLoaded) {
                if (tries < 50) {
                    handler.postDelayed({ attempt(handler, session, sessionId, text, tries + 1) }, 100L)
                }
                return@post
            }
            if (sessionId != null && session.currentId != sessionId &&
                session.sessions.any { it.id == sessionId }
            ) {
                session.select(sessionId)
            }
            session.send(text, emptyList())
        }
    }

    companion object {
        const val ACTION_REPLY = "com.agyapp.client.DIRECT_REPLY"
        const val EXTRA_SESSION_ID = "session_id"
        const val KEY_REPLY = "direct_reply"
    }
}
