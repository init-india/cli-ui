package dev.cliui.phone

import android.content.ContentProviderOperation
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import dev.cliui.App

object Contacts {
    data class C(val id: Long, val name: String, val phones: List<String>, val emails: List<String>)

    fun all(): List<C> = runCatching {
        val cr = App.instance.contentResolver
        val phones = mutableMapOf<Long, MutableList<String>>(); val mails = mutableMapOf<Long, MutableList<String>>(); val names = linkedMapOf<Long, String>()
        cr.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER), null, null, Phone.DISPLAY_NAME)?.use { c -> while (c.moveToNext()) { val id = c.getLong(0); names[id] = c.getString(1) ?: "?"; phones.getOrPut(id) { mutableListOf() } += c.getString(2) ?: "" } }
        cr.query(Email.CONTENT_URI, arrayOf(Email.CONTACT_ID, Email.ADDRESS), null, null, null)?.use { c -> while (c.moveToNext()) mails.getOrPut(c.getLong(0)) { mutableListOf() } += c.getString(1) ?: "" }
        names.map { (id, n) -> C(id, n, phones[id].orEmpty().distinct(), mails[id].orEmpty()) }
    }.getOrDefault(emptyList())

    /** Name, first name, or digits. Several matches → the caller asks which. */
    fun find(q: String): List<C> { val l = all(); val d = q.filter { it.isDigit() }; return l.filter { it.name.equals(q, true) }.ifEmpty { l.filter { it.name.split(' ').any { w -> w.equals(q, true) } } }.ifEmpty { l.filter { it.name.contains(q, true) || (d.length >= 4 && it.phones.any { p -> p.filter { ch -> ch.isDigit() }.endsWith(d) }) } } }
    fun nameFor(number: String): String? { val t = number.filter { it.isDigit() }.takeLast(9); if (t.length < 6) return null; return all().firstOrNull { c -> c.phones.any { it.filter { ch -> ch.isDigit() }.endsWith(t) } }?.name }

    fun add(name: String, phone: String, email: String?) {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI).withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE).withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name).build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, phone).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build(),
        )
        if (!email.isNullOrBlank()) ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, email).build()
        App.instance.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    fun delete(c: C) = App.instance.contentResolver.delete(ContactsContract.RawContacts.CONTENT_URI, "${ContactsContract.RawContacts.CONTACT_ID}=?", arrayOf(c.id.toString()))
}
