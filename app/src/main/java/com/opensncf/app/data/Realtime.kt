package com.opensncf.app.data

import java.io.IOException

/** Обновление по одной станции из ленты GTFS-RT. Времена — секунды UNIX. */
class RtStop(
    val code: String,
    /** Тип поезда из ID остановки («Train TER», «TGV INOUI»…) — для поездов, которых нет в расписании. */
    val mode: String,
    val arrDelay: Int?,
    val arrTime: Long?,
    val depDelay: Int?,
    val depTime: Long?,
    val skipped: Boolean,
)

class RtTrip(val startDate: String, val canceled: Boolean, val stops: Map<String, RtStop>)

class RtFeed(val fetchedAt: Long, val trips: Map<String, List<RtTrip>>)

/**
 * Минимальный разбор GTFS-Realtime (protobuf) без сторонних библиотек:
 * только TripUpdate — отмены, задержки, пропущенные остановки.
 */
object RtParser {

    fun parse(bytes: ByteArray): Map<String, List<RtTrip>> {
        val out = HashMap<String, MutableList<RtTrip>>()
        val feed = Pb(bytes, 0, bytes.size)
        while (feed.more()) {
            val tag = feed.tag()
            if (tag.field == 2 && tag.wire == 2) {          // FeedMessage.entity
                val entity = feed.sub()
                while (entity.more()) {
                    val t = entity.tag()
                    if (t.field == 3 && t.wire == 2) {      // FeedEntity.trip_update
                        parseTripUpdate(entity.sub())?.let { (id, trip) -> out.getOrPut(id) { ArrayList() }.add(trip) }
                    } else entity.skip(t.wire)
                }
            } else feed.skip(tag.wire)
        }
        return out
    }

    private fun parseTripUpdate(p: Pb): Pair<String, RtTrip>? {
        var tripId = ""
        var startDate = ""
        var canceled = false
        val stops = HashMap<String, RtStop>()
        while (p.more()) {
            val t = p.tag()
            when {
                t.field == 1 && t.wire == 2 -> {            // TripDescriptor
                    val d = p.sub()
                    while (d.more()) {
                        val dt = d.tag()
                        when {
                            dt.field == 1 && dt.wire == 2 -> tripId = d.string()
                            dt.field == 3 && dt.wire == 2 -> startDate = d.string()
                            dt.field == 4 && dt.wire == 0 -> {
                                val rel = d.varint().toInt()
                                canceled = rel == 3 || rel == 7 // CANCELED / DELETED
                            }
                            else -> d.skip(dt.wire)
                        }
                    }
                }
                t.field == 2 && t.wire == 2 -> parseStopUpdate(p.sub())?.let { stops[it.code] = it }
                else -> p.skip(t.wire)
            }
        }
        if (tripId.isEmpty()) return null
        return tripId to RtTrip(startDate, canceled, stops)
    }

    private fun parseStopUpdate(p: Pb): RtStop? {
        var stopId = ""
        var arr: Pair<Int?, Long?> = null to null
        var dep: Pair<Int?, Long?> = null to null
        var skipped = false
        while (p.more()) {
            val t = p.tag()
            when {
                t.field == 2 && t.wire == 2 -> arr = parseEvent(p.sub())
                t.field == 3 && t.wire == 2 -> dep = parseEvent(p.sub())
                t.field == 4 && t.wire == 2 -> stopId = p.string()
                t.field == 5 && t.wire == 0 -> skipped = p.varint().toInt() == 1
                else -> p.skip(t.wire)
            }
        }
        if (stopId.isEmpty()) return null
        return RtStop(GtfsIndex.codeOf(stopId), GtfsIndex.modeOf(stopId), arr.first, arr.second, dep.first, dep.second, skipped)
    }

    private fun parseEvent(p: Pb): Pair<Int?, Long?> {
        var delay: Int? = null
        var time: Long? = null
        while (p.more()) {
            val t = p.tag()
            when {
                t.field == 1 && t.wire == 0 -> delay = p.varint().toInt()
                t.field == 2 && t.wire == 0 -> time = p.varint().takeIf { it > 0 }
                else -> p.skip(t.wire)
            }
        }
        return delay to time
    }

    private class Tag(val field: Int, val wire: Int)

    private class Pb(private val buf: ByteArray, private var pos: Int, private val end: Int) {
        fun more() = pos < end

        fun tag(): Tag {
            val v = varint().toInt()
            return Tag(v ushr 3, v and 7)
        }

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (pos >= end) throw IOException("Обрезанный protobuf")
                val b = buf[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IOException("Некорректный varint")
            }
        }

        fun sub(): Pb {
            val len = varint().toInt()
            if (len < 0 || pos + len > end) throw IOException("Некорректная длина")
            val p = Pb(buf, pos, pos + len)
            pos += len
            return p
        }

        fun string(): String {
            val len = varint().toInt()
            if (len < 0 || pos + len > end) throw IOException("Некорректная длина")
            val s = String(buf, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> { val len = varint().toInt(); pos += len }
                5 -> pos += 4
                else -> throw IOException("Неизвестный wire type $wire")
            }
            if (pos > end) throw IOException("Выход за границы")
        }
    }
}
