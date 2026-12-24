package dev.stow.backup.engine

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.provider.Telephony
import android.widget.Toast
import androidx.core.app.NotificationCompat
import dev.stow.backup.MainActivity
import dev.stow.backup.R
import dev.stow.backup.StowApplication
import dev.stow.backup.util.tr
import kotlin.concurrent.thread

/**
 * Lets Stow be the phone's messaging app for as long as it takes to put messages back. The parts Android
 * asks a messaging app to have are switched off at all other times, so Stow never shows up as a choice.
 */
object MessagingRole {
    private const val PREFS = "messaging_role"
    private const val PREVIOUS = "previous_app"
    private const val NOTIFICATION_ID = 1003
    private val parts = listOf(
        SmsArrivedReceiver::class.java, MmsArrivedReceiver::class.java,
        NoSendingActivity::class.java, NoQuickReplyService::class.java
    )

    fun isHeld(context: Context): Boolean = Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

    fun isAvailable(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_SMS) == true
        } else {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        }

    /** The screen on which Android asks whether Stow may take over. */
    fun requestIntent(context: Context): Intent {
        val current = Telephony.Sms.getDefaultSmsPackage(context)
        if (current != null && current != context.packageName) {
            prefs(context).edit().putString(PREVIOUS, current).apply()
        }
        enableParts(context, true)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS)
        } else {
            changeDefault(context.packageName)
        }
    }

    /** From Android 10 only the user can hand the job back, in the system settings. */
    fun giveBackIntent(context: Context): Intent {
        val previous = prefs(context).getString(PREVIOUS, null)
        return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && previous != null) changeDefault(previous)
        else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }

    @Suppress("DEPRECATION")
    private fun changeDefault(packageName: String) = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
        .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)

    /** The name of the messaging app that was in use before, for telling the user what to pick. */
    fun previousAppName(context: Context): String? = prefs(context).getString(PREVIOUS, null)?.let { name ->
        val pm = context.packageManager
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(name, 0)).toString() }.getOrNull()
    }

    /** Keeps the reminder in step with who the messaging app is. Returns whether it is Stow. */
    fun refresh(context: Context): Boolean {
        val held = isHeld(context)
        if (held) remind(context) else {
            enableParts(context, false)
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
        return held
    }

    private fun enableParts(context: Context, enabled: Boolean) {
        val wanted = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        for (part in parts) {
            val name = ComponentName(context, part)
            if (context.packageManager.getComponentEnabledSetting(name) != wanted) {
                context.packageManager.setComponentEnabledSetting(name, wanted, PackageManager.DONT_KILL_APP)
            }
        }
    }

    private fun remind(context: Context) =
        notify(context, NOTIFICATION_ID, tr(R.string.setup_switch_back), tr(R.string.msg_no_send), ongoing = true)

    internal fun notify(context: Context, id: Int, title: String, text: String, ongoing: Boolean = false) {
        val open = Intent(context, MainActivity::class.java).putExtra("open_tab", "setup")
        val notification = NotificationCompat.Builder(context, StowApplication.CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(ongoing)
            .setAutoCancel(!ongoing)
            .setContentIntent(
                PendingIntent.getActivity(context, 4, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(id, notification)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Runs [work] off the main thread; Android keeps the app alive until it is done. */
private fun BroadcastReceiver.inBackground(work: () -> Unit) {
    val pending = goAsync()
    thread {
        try {
            work()
        } finally {
            pending.finish()
        }
    }
}

/** While Stow is the messaging app, nobody else saves new SMS, so Stow has to. */
class SmsArrivedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        inBackground {
            val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent).filterNotNull()
            val first = parts.firstOrNull() ?: return@inBackground
            val sender = first.displayOriginatingAddress.orEmpty()
            val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, sender)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.DATE_SENT, first.timestampMillis)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.SEEN, 0)
                val sim = intent.getIntExtra("subscription", -1)
                if (sim >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, sim)
            }
            runCatching { context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values) }
            MessagingRole.notify(context, sender.hashCode(), tr(R.string.msg_from, sender), body)
        }
    }
}

/** Files the notice of a waiting MMS, so the real messaging app can download it afterwards. */
class MmsArrivedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        inBackground {
            val notice = intent.getByteArrayExtra("data")?.let(MmsNotice::parse) ?: return@inBackground
            runCatching { save(context, notice, intent.getIntExtra("subscription", -1)) }
            MessagingRole.notify(
                context, notice.location.hashCode(), tr(R.string.msg_from, notice.from), tr(R.string.msg_mms_waiting)
            )
        }
    }

    private fun save(context: Context, notice: MmsNotice, sim: Int) {
        val now = System.currentTimeMillis() / 1000
        val values = ContentValues().apply {
            put(Telephony.Mms.MESSAGE_TYPE, 130)
            put(Telephony.Mms.CONTENT_LOCATION, notice.location)
            put(Telephony.Mms.TRANSACTION_ID, notice.transactionId)
            put(Telephony.Mms.MESSAGE_CLASS, notice.messageClass)
            put(Telephony.Mms.MESSAGE_SIZE, notice.sizeBytes)
            put(Telephony.Mms.MMS_VERSION, notice.version)
            put(Telephony.Mms.EXPIRY, if (notice.expiryIsRelative) now + notice.expiry else notice.expiry)
            put(Telephony.Mms.DATE, now)
            put(Telephony.Mms.READ, 0)
            put(Telephony.Mms.SEEN, 0)
            if (notice.subject.isNotEmpty()) {
                put(Telephony.Mms.SUBJECT, MessageImporter.storedSubject(notice.subject))
                put(Telephony.Mms.SUBJECT_CHARSET, 106)
            }
            if (sim >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, sim)
            if (notice.from.isNotEmpty()) {
                put(Telephony.Mms.THREAD_ID, Telephony.Threads.getOrCreateThreadId(context, notice.from))
            }
        }
        val message = context.contentResolver.insert(Telephony.Mms.Inbox.CONTENT_URI, values) ?: return
        val sender = ContentValues().apply {
            put(Telephony.Mms.Addr.ADDRESS, notice.from)
            put(Telephony.Mms.Addr.TYPE, MessageFormats.FROM)
            put(Telephony.Mms.Addr.CHARSET, 106)
        }
        context.contentResolver.insert(Uri.parse("content://mms/${ContentUris.parseId(message)}/addr"), sender)
    }
}

/** Another app wants to write a message while Stow is in charge: say why that can't work. */
class NoSendingActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(this, tr(R.string.msg_no_send), Toast.LENGTH_LONG).show()
        startActivity(Intent(this, MainActivity::class.java).putExtra("open_tab", "setup"))
        finish()
    }
}

/** Required by Android for "decline call with a message". Stow doesn't send any. */
class NoQuickReplyService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MessagingRole.refresh(this)
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
