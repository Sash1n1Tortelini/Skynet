package com.macedonga.visor.phone

import android.Manifest
import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Data
import android.net.Uri
import com.macedonga.visor.core.skynet.Names
import com.macedonga.visor.ui.allows
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

/** One of a contact's numbers. [kind] is mobile, home, work, the contact's own label, or empty. */
data class ContactNumber(val contact: Long, val name: String, val number: String, val kind: String, val primary: Boolean) {
    /** "Anna Rossi, mobile", as the model says it. */
    val label: String get() = if (kind.isEmpty()) name else "$name, $kind"
}

/** The one number a request names, or the words for the model when there is none or several. */
sealed interface Pick {
    data class One(val number: ContactNumber) : Pick

    /** Nothing to dial or text: [ask] when the wearer only has to choose. */
    data class Not(val text: String, val ask: Boolean) : Pick
}

/** The one person a request names, with every number of theirs, or the words for the model when there is none or several. */
sealed interface Who {
    /** [contact] is 0 for a number said outright, which may be no contact's. */
    data class One(val contact: Long, val name: String, val numbers: List<ContactNumber>) : Who

    data class Not(val text: String, val ask: Boolean) : Who
}

/** Finds the number the wearer means by a contact's name, as they say it to the glasses. */
@Singleton
class ContactFinder @Inject constructor(@ApplicationContext private val context: Context) {

    /** The number [who] names: a number as it is, else a contact by name or nickname, narrowed by [kind]. */
    fun pick(who: String, kind: String): Pick {
        val person = when (val found = person(who)) {
            is Who.Not -> return Pick.Not(found.text, found.ask)
            is Who.One -> found
        }
        if (person.contact == 0L) return Pick.One(person.numbers.first())
        val name = person.name
        val numbers = person.numbers
        val wanted = if (kind.isEmpty()) numbers else numbers.filter { it.kind.equals(kind, ignoreCase = true) }
        val chosen = wanted.singleOrNull()
            ?: wanted.singleOrNull { it.primary }
            // With no kind said, the one mobile number is the one people mean.
            ?: (if (kind.isEmpty()) numbers.singleOrNull { it.kind == MOBILE } else null)
        if (chosen != null) return Pick.One(chosen)
        val listed = numbers.joinToString("; ") { "${it.kind.ifEmpty { "number" }} ${it.number}" }
        val lead = if (wanted.isEmpty()) "$name has no $kind number" else "$name has several numbers"
        return Pick.Not("$lead: $listed. Ask the wearer which one, then try again with that number.", true)
    }

    /**
     * The person [who] names: a number as it is, else a contact by name or nickname. Skynet: the phone's own search
     * knows a name only in the letters it is saved in, so the name is also compared by ear ([Names]): "Georgi Ivanov"
     * as the glasses hear it finds "Георги Иванов", and a Bulgarian question finds a contact saved in Latin letters.
     */
    fun person(who: String): Who {
        if (isNumber(who)) {
            val number = who.filter { it.isDigit() || it == '+' }
            return Who.One(0, who, listOf(ContactNumber(0, who, number, "", false)))
        }
        if (!context.allows(Manifest.permission.READ_CONTACTS)) return Who.Not(NO_CONTACTS, false)
        val direct = runCatching { byName(who).ifEmpty { byNickname(who) } }.getOrDefault(emptyList())
        val (fit, heard) = runCatching { byEar(who) }.getOrDefault(null to emptyList())
        val found = when {
            // The same name in the other alphabet stands beside what the phone's search found.
            direct.isNotEmpty() -> (direct + if (fit != null && fit <= Names.Fit.WORDS) heard else emptyList())
                .distinctBy { it.contact to digits(it.number) }
            // A name that only sounds like the one said is offered, never called or written outright.
            fit == Names.Fit.SOUNDS -> return Who.Not(
                "No contact is saved as \"$who\". The closest: ${heard.map { it.name }.distinct().take(MAX_LISTED).joinToString("; ")}. " +
                    "Ask the wearer whether they mean one of them, then try again with that name exactly as written here.",
                true,
            )
            else -> heard
        }
        if (found.isEmpty()) {
            return Who.Not("No contact matches \"$who\". Ask the wearer for the name as it is saved on the phone, or the number.", false)
        }
        val people = found.groupBy { it.contact }.values
        // Several people match "Anna": the one saved as exactly that, else the wearer picks.
        val person = people.singleOrNull() ?: people.singleOrNull { plain(it.first().name) == plain(who) }
            ?: people.singleOrNull { Names.fit(who, it.first().name) == Names.Fit.SAME }
            ?: return Who.Not(
                "Several contacts match \"$who\": ${people.take(MAX_LISTED).joinToString("; ") { it.first().name }}. " +
                    "Ask the wearer which one, then try again with the full name.",
                true,
            )
        return Who.One(person.first().contact, person.first().name, person.distinctBy { digits(it.number) })
    }

    /** Everyone with a number whose name fits [who] best by ear, with how well. */
    private fun byEar(who: String): Pair<Names.Fit?, List<ContactNumber>> {
        val people = numbers(Phone.CONTENT_URI, null, null).groupBy { it.contact }.values.toList()
        val (fit, best) = Names.best(who, people) { it.first().name }
        return fit to best.flatten()
    }

    private fun byName(who: String): List<ContactNumber> =
        numbers(Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(who)), null, null)

    private fun byNickname(who: String): List<ContactNumber> {
        val ids = context.contentResolver.query(
            Data.CONTENT_URI, arrayOf(Data.CONTACT_ID), "${Data.MIMETYPE} = ? AND ${Nickname.NAME} LIKE ?",
            arrayOf(Nickname.CONTENT_ITEM_TYPE, who.trim()), null,
        )?.use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }.orEmpty()
        if (ids.isEmpty()) return emptyList()
        return numbers(Phone.CONTENT_URI, "${Phone.CONTACT_ID} IN (${ids.joinToString(",")})", null)
    }

    private fun numbers(uri: Uri, selection: String?, args: Array<String>?): List<ContactNumber> =
        context.contentResolver.query(
            uri, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.IS_SUPER_PRIMARY),
            selection, args, "${Phone.STARRED} DESC, ${Phone.DISPLAY_NAME} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val number = c.getString(2)?.takeIf { it.isNotBlank() } ?: continue
                    add(ContactNumber(c.getLong(0), c.getString(1).orEmpty(), number, kindOf(c.getInt(3), c.getString(4)), c.getInt(5) != 0))
                }
            }
        }.orEmpty()

    private companion object {
        const val MOBILE = "mobile"
        const val MAX_LISTED = 6
        const val NO_CONTACTS = "Visor may not read the phone's contacts. Tell the wearer to allow Contacts in Visor, Settings > Phone access, " +
            "or to say the number."

        fun kindOf(type: Int, label: String?): String = when (type) {
            Phone.TYPE_MOBILE -> MOBILE
            Phone.TYPE_HOME -> "home"
            Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE -> "work"
            Phone.TYPE_CUSTOM -> label?.trim().orEmpty().lowercase()
            else -> "other"
        }

        fun isNumber(s: String): Boolean = s.count { it.isDigit() } >= 3 && s.all { it.isDigit() || it in "+ -()./" }

        fun digits(s: String) = s.filter { it.isDigit() }.takeLast(9)

        fun plain(s: String) = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    }
}
