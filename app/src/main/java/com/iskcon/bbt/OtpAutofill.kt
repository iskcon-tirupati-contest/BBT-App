package com.iskcon.bbt

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.whatsapp.otp.android.sdk.WhatsAppOtpHandler
import com.whatsapp.otp.android.sdk.WhatsAppOtpIncomingIntentHandler

/** The login code handed over by WhatsApp, for the login screen. */
object OtpInbox {
    var code by mutableStateOf("")
    private var handshake = ""

    /** Tells WhatsApp a code is coming for this app. Must run before the server sends the message. */
    fun expect(context: Context) {
        code = ""
        handshake = runCatching { WhatsAppOtpHandler().sendOtpIntentToWhatsApp(context.applicationContext).toString() }.getOrDefault("")
    }

    /** Takes the code only if it belongs to the request this app made. */
    internal fun receive(intent: Intent) {
        if (handshake.isEmpty()) return
        runCatching {
            WhatsAppOtpIncomingIntentHandler().processOtpCode(intent, handshake, { c -> if (c.matches(Regex("\\d{6}"))) { code = c; handshake = "" } }, { _, _ -> })
        }
    }
}

/** WhatsApp sends the code here by itself, without a tap, when the message template allows it. */
class OtpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = OtpInbox.receive(intent)
}

/** Opened by the "Autofill" button in the WhatsApp message. */
class OtpAutofillActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OtpInbox.receive(intent)
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) } // back to the open login screen
        finish()
    }
}
