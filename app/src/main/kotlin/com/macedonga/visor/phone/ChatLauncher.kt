package com.macedonga.visor.phone

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import com.macedonga.visor.core.skynet.ChatApp
import com.macedonga.visor.core.skynet.ChatRow
import com.macedonga.visor.core.skynet.ChatRowKind
import com.macedonga.visor.core.skynet.ChatRows
import com.macedonga.visor.log.EventLog
import com.macedonga.visor.ui.allows
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Skynet: calls and chats in the wearer's chat apps. Android has no call or message API for Viber, Messenger, Telegram
 * or Signal; each app adds its own rows to the people it knows in the phone's contacts, and opening a row does what
 * tapping it in the Contacts app does. The rows are read from the phone as they are, so the log shows what an app
 * really offers.
 */
@Singleton
class ChatLauncher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val log: EventLog,
) {
    /**
     * Opens [app]'s voice call with [contact], or with whoever owns [number] when the contact is not known (0): null
     * when the app took it, else why not.
     */
    fun call(app: ChatApp, contact: Long, number: String): String? = open(app, ChatRowKind.VOICE_CALL, "call", contact, number)

    /** How a message waits for the wearer in a chat opened for them. */
    enum class Ready(val words: String) {
        TYPED("typed into the chat"), CLIPBOARD("on the clipboard, to paste into the chat"), NOT("not carried over")
    }

    /** A chat opened for the wearer to send in: [why] it could not be, else null, and how the message waits there. */
    class Opened(val why: String?, val ready: Ready)

    /**
     * Opens [app]'s chat with [contact], or with whoever owns [number], with [message] ready for the wearer to send.
     * No app sends a new message for another app; WhatsApp takes the words with the chat (its wa.me link), the others
     * open the chat alone, so the words go on the clipboard to be pasted.
     */
    fun write(app: ChatApp, contact: Long, number: String, message: String): Opened {
        if (app == ChatApp.WHATSAPP) {
            if (!mayOpenApps(context)) return Opened("Visor cannot open ${app.label} from the background", Ready.NOT)
            international(number)?.let { digits -> if (whatsAppChat(digits, message)) return Opened(null, Ready.TYPED) }
        }
        open(app, ChatRowKind.MESSAGE, "chat", contact, number)?.let { return Opened(it, Ready.NOT) }
        val copied = runCatching {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Skynet", message))
        }.isSuccess
        return Opened(null, if (copied) Ready.CLIPBOARD else Ready.NOT)
    }

    /** WhatsApp's own link to a chat with the words in its box; false when no WhatsApp took it. */
    private fun whatsAppChat(digits: String, message: String): Boolean {
        val link = Uri.parse("https://wa.me/$digits?text=${Uri.encode(message)}")
        return WHATSAPP_PACKAGES.any { pkg ->
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, link).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                log.add("Phone: opened a WhatsApp chat by its number")
            }.isSuccess
        }
    }

    /** [number] with its country code, digits only, as WhatsApp's link wants it; null when the country is not known. */
    private fun international(number: String): String? {
        val n = number.filter { it.isDigit() || it == '+' }
        if (n.startsWith("+")) return n.drop(1).takeIf { it.length >= MIN_DIGITS }
        if (n.startsWith("00")) return n.drop(2).takeIf { it.length >= MIN_DIGITS }
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val country = (telephony?.simCountryIso?.takeIf { it.isNotBlank() } ?: telephony?.networkCountryIso).orEmpty().uppercase()
        if (country.isEmpty()) return null
        return runCatching { PhoneNumberUtils.formatNumberToE164(n, country) }.getOrNull()?.removePrefix("+")?.takeIf { it.length >= MIN_DIGITS }
    }

    private fun open(app: ChatApp, kind: ChatRowKind, what: String, contact: Long, number: String): String? {
        if (!context.allows(Manifest.permission.READ_CONTACTS)) return "Contacts permission is not allowed in Visor"
        if (!mayOpenApps(context)) return "Visor cannot open ${app.label} from the background"
        val id = contact.takeIf { it > 0 } ?: owner(number)
            ?: return "this number is in no contact, and ${app.label} is reached through the phone's contacts"
        val rows = try {
            rows(id)
        } catch (e: Exception) {
            return "the contact's entries could not be read (${e.message})"
        }
        val row = ChatRows.pick(app, kind, rows, number)
        if (row == null) {
            val seen = ChatRows.seen(app, rows)
            log.add("Phone: no ${app.label} $what among this contact's entries; ${app.label}'s entries there: $seen")
            return if (seen == "none") {
                "${app.label} has put no entry on this contact in the phone's contacts: they may not use it, or its contact sync is off"
            } else {
                "${app.label} offers no $what for this contact"
            }
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, row.id), row.mime)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            log.add("Phone: opened ${app.label}'s ${row.mime.substringAfterLast('/')}")
            null
        } catch (e: ActivityNotFoundException) {
            "${app.label} is not installed, or no longer opens its contact entries"
        } catch (e: Exception) {
            e.message ?: e.toString()
        }
    }

    /** The contact that owns [number]. */
    private fun owner(number: String): Long? {
        if (number.isBlank()) return null
        return context.contentResolver.query(
            Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
            arrayOf(ContactsContract.PhoneLookup._ID), null, null, null,
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    /** Every entry of [contact], with the account that added it where the phone tells. */
    private fun rows(contact: Long): List<ChatRow> = try {
        rows(contact, withAccount = true)
    } catch (e: IllegalArgumentException) {
        // A phone whose contacts do not give the account with an entry: the MIME type alone names the app.
        rows(contact, withAccount = false)
    }

    private fun rows(contact: Long, withAccount: Boolean): List<ChatRow> = context.contentResolver.query(
        ContactsContract.Data.CONTENT_URI,
        listOfNotNull(
            ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1,
            ContactsContract.RawContacts.ACCOUNT_TYPE.takeIf { withAccount },
        ).toTypedArray(),
        "${ContactsContract.Data.CONTACT_ID} = ?", arrayOf(contact.toString()), null,
    )?.use { c ->
        buildList {
            while (c.moveToNext()) {
                // Whom the entry is for: a number or the app's own id. Not text in every entry.
                val target = runCatching { c.getString(2) }.getOrNull().orEmpty()
                add(ChatRow(c.getLong(0), c.getString(1).orEmpty(), if (withAccount) c.getString(3).orEmpty() else "", target))
            }
        }
    }.orEmpty()

    private companion object {
        val WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")
        const val MIN_DIGITS = 8
    }
}
