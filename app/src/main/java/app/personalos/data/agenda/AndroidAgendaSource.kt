package app.personalos.data.agenda

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Lê o calendário do Android, que já sincroniza com o Google Agenda. Só leitura. */
class AndroidAgendaSource(private val context: Context) : AgendaSource {

    override fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    override fun calendars(): List<Triple<Long, Pair<String, String>, Int>> {
        if (!hasPermission()) return emptyList()
        val out = mutableListOf<Triple<Long, Pair<String, String>, Int>>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.CALENDAR_COLOR,
            ),
            "${CalendarContract.Calendars.VISIBLE} = 1", null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                out += Triple(c.getLong(0), (c.getString(1) ?: "Calendário") to (c.getString(2) ?: ""), c.getInt(3))
            }
        }
        return out
    }

    override fun events(from: Long, to: Long): List<RawEvent> {
        if (!hasPermission()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val out = mutableListOf<RawEvent>()
        context.contentResolver.query(
            uri,
            arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.DISPLAY_COLOR,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS,
                CalendarContract.Instances.STATUS,
            ),
            "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val declined = c.getInt(8) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED ||
                    c.getInt(9) == CalendarContract.Events.STATUS_CANCELED
                out += RawEvent(
                    id = c.getLong(0), calendarId = c.getLong(1), title = c.getString(2), location = c.getString(3),
                    begin = c.getLong(4), end = c.getLong(5), allDay = c.getInt(6) == 1,
                    color = if (c.isNull(7)) null else c.getInt(7), declined = declined,
                )
            }
        }
        return out
    }

    override fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        val ok = runCatching {
            context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        }.isSuccess
        if (!ok) close()
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()
}
