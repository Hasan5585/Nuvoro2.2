package ir.daftarhesab.man

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Receives bank SMS into a review queue. It never creates a financial entry by itself. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION || !enabled(context)) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isEmpty()) return
        val text = messages.joinToString("") { it.messageBody.orEmpty() }.trim()
        if (text.isBlank()) return
        val parsed = parse(text) ?: return

        val sender = messages.firstOrNull()?.originatingAddress.orEmpty()
        val timestamp = messages.minOfOrNull { it.timestampMillis } ?: System.currentTimeMillis()
        val fingerprint = fingerprint(sender, timestamp, text)
        val prefs = store(context)
        synchronized(lock) {
            val seen = JSONArray(prefs.getString(KEY_SEEN, "[]"))
            for (i in 0 until seen.length()) if (seen.optString(i) == fingerprint) return

            val list = pending(context)
            list.put(JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("kind", parsed.first)
                .put("amount", parsed.second)
                .put("text", text)
                .put("received_at", timestamp))
            while (list.length() > MAX_PENDING) list.remove(0)

            seen.put(fingerprint)
            while (seen.length() > MAX_SEEN) seen.remove(0)
            prefs.edit().putString(KEY_PENDING, list.toString()).putString(KEY_SEEN, seen.toString()).commit()
        }
        context.sendBroadcast(Intent(ACTION_PENDING_CHANGED).setPackage(context.packageName))
    }

    companion object {
        const val ACTION_PENDING_CHANGED = "ir.daftarhesab.man.action.SMS_PENDING_CHANGED"
        private const val KEY_PENDING = "pending"
        private const val KEY_SEEN = "seen_fingerprints"
        private const val MAX_PENDING = 50
        private const val MAX_SEEN = 150
        private val lock = Any()

        private fun store(c: Context) = c.getSharedPreferences("sms", Context.MODE_PRIVATE)
        fun enabled(c: Context) = store(c).getBoolean("on", false)
        fun setEnabled(c: Context, on: Boolean) { store(c).edit().putBoolean("on", on).apply() }
        fun pending(c: Context) = JSONArray(store(c).getString(KEY_PENDING, "[]"))

        fun remove(c: Context, id: String) {
            synchronized(lock) {
                val old = pending(c)
                val kept = JSONArray()
                for (i in 0 until old.length()) {
                    val item = old.optJSONObject(i) ?: continue
                    if (item.optString("id") != id) kept.put(item)
                }
                store(c).edit().putString(KEY_PENDING, kept.toString()).commit()
            }
            c.sendBroadcast(Intent(ACTION_PENDING_CHANGED).setPackage(c.packageName))
        }

        /** Returns transaction kind and amount in Toman. Bank SMS without a unit is treated as Rial. */
        fun parse(raw: String): Pair<String, Long>? {
            if (raw.isBlank()) return null
            val normalized = normalizeDigits(raw)
            val lines = normalized.lines().filterNot {
                Regex("^\\s*(?:مانده|موجودی(?: حساب)?|اعتبار باقی)\\s*[:：]?\\s*[0-9]").containsMatchIn(it)
            }
            val body = lines.joinToString("\n")
            if (body.isBlank()) return null

            val transactionWords = Regex("واریز|برداشت|خرید|پرداخت|کارمزد|انتقال|تراکنش|مبلغ|شارژ")
            val signed = Regex("([+-])\\s*([0-9][0-9,٬، ]{2,})|([0-9][0-9,٬، ]{2,})\\s*([+-])")
                .find(body)
            val sign = signed?.let { it.groupValues[1].ifBlank { it.groupValues[4] } }

            // Ignore OTP/verification texts, but don't reject a genuine transaction merely
            // because the bank's wording happens to contain the word "رمز".
            if (Regex("رمز پویا|رمز یکبار مصرف|رمز یک\\s*بار\\s*مصرف|کد تأیید|کد تایید")
                    .containsMatchIn(body) && sign == null && !transactionWords.containsMatchIn(body)) return null

            val kind = when {
                sign == "-" -> "هزینه"
                sign == "+" -> "درآمد"
                Regex("برداشت|خرید|پرداخت|کارمزد|کسر از").containsMatchIn(body) -> "هزینه"
                Regex("واریز|دریافت|افزایش موجودی").containsMatchIn(body) -> "درآمد"
                else -> return null
            }

            val numberText = signed?.let { it.groupValues[2].ifBlank { it.groupValues[3] } }
                ?: Regex("(?:مبلغ|واریز|برداشت|خرید|پرداخت|کارمزد|انتقال)[^0-9\\n]{0,30}([0-9][0-9,٬، ]{2,})")
                    .find(body)?.groupValues?.get(1)
                ?: return null
            val digits = numberText.filter { it in '0'..'9' }
            if (digits.length !in 4..15) return null
            val amount = digits.toLongOrNull()?.takeIf { it > 0 } ?: return null

            val toman = when {
                Regex("تومان").containsMatchIn(normalized) -> amount
                Regex("ریال").containsMatchIn(normalized) -> amount / 10
                else -> amount / 10 // Existing NUVORO convention for Iranian bank SMS.
            }
            if (toman <= 0) return null
            return kind to toman
        }

        private fun normalizeDigits(value: String): String = buildString(value.length) {
            value.forEach { ch ->
                when (ch) {
                    in '۰'..'۹' -> append(('0'.code + ch.code - '۰'.code).toChar())
                    in '٠'..'٩' -> append(('0'.code + ch.code - '٠'.code).toChar())
                    else -> append(ch)
                }
            }
        }

        private fun fingerprint(sender: String, timestamp: Long, text: String): String {
            val bytes = "$sender|$timestamp|$text".toByteArray(Charsets.UTF_8)
            return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
