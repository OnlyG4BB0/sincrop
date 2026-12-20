package com.sincrop.dialer.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone

data class Contact(
    val id: Long,
    val name: String,
    val numbers: List<String>,
    val starred: Boolean,
    val photo: String?,
)

data class RecentCall(
    val id: Long,
    val number: String,
    val name: String?,
    val type: Int,
    val date: Long,
    val duration: Long,
)

/**
 * Legge la rubrica di Android. Gli account Google sul telefono sincronizzano
 * già i loro contatti qui, quindi i contatti Google arrivano automaticamente.
 */
object ContactsRepo {

    private fun granted(ctx: Context, p: String) =
        ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun contacts(ctx: Context): List<Contact> {
        if (!granted(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val map = LinkedHashMap<Long, Contact>()
        ctx.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.STARRED, Phone.PHOTO_THUMBNAIL_URI),
            null, null,
            "${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val number = c.getString(2) ?: continue
                val existing = map[id]
                if (existing == null) {
                    map[id] = Contact(
                        id = id,
                        name = c.getString(1) ?: number,
                        numbers = listOf(number),
                        starred = c.getInt(3) == 1,
                        photo = c.getString(4),
                    )
                } else if (existing.numbers.none { normalize(it) == normalize(number) }) {
                    map[id] = existing.copy(numbers = existing.numbers + number)
                }
            }
        }
        return map.values.toList()
    }

    fun recents(ctx: Context, limit: Int = 300): List<RecentCall> {
        if (!granted(ctx, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<RecentCall>()
        ctx.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
            null, null, "${CallLog.Calls.DATE} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                out += RecentCall(
                    id = c.getLong(0),
                    number = c.getString(1) ?: "",
                    name = c.getString(2)?.takeIf { it.isNotBlank() },
                    type = c.getInt(3),
                    date = c.getLong(4),
                    duration = c.getLong(5),
                )
            }
        }
        return out
    }

    fun lookupName(ctx: Context, number: String): String? {
        if (number.isBlank() || !granted(ctx, Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    fun normalize(n: String) = n.filter { it.isDigit() || it == '+' }
}
