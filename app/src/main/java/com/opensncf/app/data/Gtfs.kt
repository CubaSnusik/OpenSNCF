package com.opensncf.app.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipFile

/**
 * Компактный индекс официального расписания SNCF (GTFS «TGV, Intercités, TER»
 * с transport.data.gouv.fr). Всё держится в массивах — поиск поездов A→B
 * занимает миллисекунды и работает без сети.
 */
class GtfsIndex(
    val builtAt: Long,
    val firstDay: Long,              // epochDay первого дня календаря
    val nDays: Int,
    val stationCode: Array<String>,  // UIC-код, например "87212118"
    val stationName: Array<String>,
    val stationLat: FloatArray,
    val stationLon: FloatArray,
    val modes: Array<String>,        // "Train TER", "TGV INOUI", "OUIGO"...
    val tripId: Array<String>,
    val tripNumber: Array<String>,   // номер поезда
    val tripService: IntArray,
    val tripMode: IntArray,
    val tripStart: IntArray,         // первый индекс в ev*-массивах
    val tripCount: IntArray,
    val serviceDays: Array<LongArray>, // битовые маски дней курсирования
    val evStation: IntArray,
    val evArr: IntArray,             // секунды от «полудня минус 12 ч» дня курсирования
    val evDep: IntArray,
    val evFlags: ByteArray,          // bit0 — нет посадки, bit1 — нет высадки
) {
    val lastDay: Long get() = firstDay + nDays - 1

    private val codeToStation: Map<String, Int> by lazy {
        HashMap<String, Int>(stationCode.size * 2).also { m -> stationCode.forEachIndexed { i, c -> m.putIfAbsent(c, i) } }
    }

    /** Станции, через которые реально ходят поезда. */
    val used: BooleanArray by lazy { BooleanArray(stationCode.size).also { u -> for (s in evStation) u[s] = true } }

    val normName: Array<String> by lazy { Array(stationName.size) { normalize(stationName[it]) } }

    fun stationOf(code: String): Int? = codeToStation[code]

    /** Все рейсы расписания (чтобы найти в реальном времени дополнительные поезда). */
    val tripIdSet: Set<String> by lazy { tripId.toHashSet() }

    fun hasCoords(i: Int) = stationLat[i] != 0f || stationLon[i] != 0f

    /** Вокзал с координатами (для сохранения в маршрут). */
    fun station(i: Int) = Station(
        stationCode[i], stationName[i],
        lat = stationLat[i].toDouble(), lon = stationLon[i].toDouble(),
    )

    /** Расстояние от точки до станции, метры. */
    fun distanceTo(i: Int, lat: Double, lon: Double): Double =
        haversine(lat, lon, stationLat[i].toDouble(), stationLon[i].toDouble())

    /** Ближайшая станция, через которую ходят поезда: индекс и расстояние в метрах. */
    fun nearest(lat: Double, lon: Double): Pair<Int, Double>? {
        var best = -1
        var bestD = Double.MAX_VALUE
        for (i in stationCode.indices) {
            if (!used[i] || !hasCoords(i)) continue
            val d = distanceTo(i, lat, lon)
            if (d < bestD) { bestD = d; best = i }
        }
        return if (best < 0) null else best to bestD
    }

    fun isActive(svc: Int, day: Long): Boolean {
        if (svc < 0) return false
        val off = day - firstDay
        if (off < 0 || off >= nDays) return false
        return (serviceDays[svc][(off / 64).toInt()] ushr (off % 64).toInt()) and 1L == 1L
    }

    /** Начало отсчёта времени GTFS для дня: «полдень минус 12 часов» (корректно при переходе на летнее время). */
    fun dayBase(day: Long): Long =
        LocalDate.ofEpochDay(day).atTime(12, 0).atZone(Fmt.PARIS).toInstant().toEpochMilli() - 12 * 3_600_000L

    class Hit(val trip: Int, val day: Long, val evA: Int, val evB: Int, val dep: Long)

    /** Прямые поезда со станции a на станцию b с отправлением в [fromMs, toMs] (по расписанию). */
    fun direct(a: Int, b: Int, fromMs: Long, toMs: Long): List<Hit> {
        val d0 = Instant.ofEpochMilli(fromMs).atZone(Fmt.PARIS).toLocalDate().toEpochDay() - 1
        val d1 = Instant.ofEpochMilli(toMs).atZone(Fmt.PARIS).toLocalDate().toEpochDay()
        val days = (d0..d1).toList()
        val bases = LongArray(days.size) { dayBase(days[it]) }
        val out = ArrayList<Hit>()
        for (t in tripId.indices) {
            val s = tripStart[t]
            if (s < 0) continue
            val e = s + tripCount[t]
            var ia = -1
            var ib = -1
            for (i in s until e) {
                val st = evStation[i]
                if (ia < 0) {
                    if (st == a && evFlags[i].toInt() and 1 == 0) ia = i
                } else if (st == b && evFlags[i].toInt() and 2 == 0) {
                    ib = i
                    break
                }
            }
            if (ib < 0) continue
            for (k in days.indices) {
                if (!isActive(tripService[t], days[k])) continue
                val dep = bases[k] + evDep[ia] * 1000L
                if (dep in fromMs..toMs) out.add(Hit(t, days[k], ia, ib, dep))
            }
        }
        out.sortBy { it.dep }
        return out
    }

    fun save(f: File) {
        DataOutputStream(BufferedOutputStream(f.outputStream(), 1 shl 16)).use { o ->
            o.writeInt(MAGIC)
            o.writeLong(builtAt); o.writeLong(firstDay); o.writeInt(nDays)
            o.writeInt(stationCode.size)
            for (i in stationCode.indices) {
                o.writeUTF(stationCode[i]); o.writeUTF(stationName[i])
                o.writeFloat(stationLat[i]); o.writeFloat(stationLon[i])
            }
            o.writeInt(modes.size); modes.forEach { o.writeUTF(it) }
            o.writeInt(tripId.size)
            for (t in tripId.indices) {
                o.writeUTF(tripId[t]); o.writeUTF(tripNumber[t])
                o.writeInt(tripService[t]); o.writeInt(tripMode[t]); o.writeInt(tripStart[t]); o.writeInt(tripCount[t])
            }
            o.writeInt(serviceDays.size)
            for (w in serviceDays) { o.writeInt(w.size); w.forEach { o.writeLong(it) } }
            o.writeInt(evStation.size)
            for (i in evStation.indices) {
                o.writeInt(evStation[i]); o.writeInt(evArr[i]); o.writeInt(evDep[i]); o.writeByte(evFlags[i].toInt())
            }
        }
    }

    companion object {
        private const val MAGIC = 0x47544632 // "GTF2" (с координатами станций)

        fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = Math.sin(dLat / 2).let { it * it } +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2).let { it * it }
            return 2 * r * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
        }

        fun load(f: File): GtfsIndex = DataInputStream(BufferedInputStream(f.inputStream(), 1 shl 16)).use { i ->
            if (i.readInt() != MAGIC) throw IOException("Неизвестный формат индекса")
            val builtAt = i.readLong(); val firstDay = i.readLong(); val nDays = i.readInt()
            val ns = i.readInt()
            val codes = arrayOfNulls<String>(ns); val names = arrayOfNulls<String>(ns)
            val lats = FloatArray(ns); val lons = FloatArray(ns)
            for (k in 0 until ns) { codes[k] = i.readUTF(); names[k] = i.readUTF(); lats[k] = i.readFloat(); lons[k] = i.readFloat() }
            val modes = Array(i.readInt()) { i.readUTF() }
            val nt = i.readInt()
            val ids = arrayOfNulls<String>(nt); val nums = arrayOfNulls<String>(nt)
            val svc = IntArray(nt); val mode = IntArray(nt); val start = IntArray(nt); val cnt = IntArray(nt)
            for (t in 0 until nt) {
                ids[t] = i.readUTF(); nums[t] = i.readUTF()
                svc[t] = i.readInt(); mode[t] = i.readInt(); start[t] = i.readInt(); cnt[t] = i.readInt()
            }
            val services = Array(i.readInt()) { LongArray(i.readInt()) { i.readLong() } }
            val ne = i.readInt()
            val st = IntArray(ne); val arr = IntArray(ne); val dep = IntArray(ne); val fl = ByteArray(ne)
            for (k in 0 until ne) { st[k] = i.readInt(); arr[k] = i.readInt(); dep[k] = i.readInt(); fl[k] = i.readByte() }
            @Suppress("UNCHECKED_CAST")
            GtfsIndex(
                builtAt, firstDay, nDays,
                codes as Array<String>, names as Array<String>, lats, lons, modes,
                ids as Array<String>, nums as Array<String>, svc, mode, start, cnt,
                services, st, arr, dep, fl,
            )
        }

        fun normalize(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase()
                .replace('-', ' ')
                .replace('\'', ' ')

        /** UIC-код из ID GTFS: "StopArea:OCE87212027" / "StopPoint:OCETGV INOUI-87212027" → "87212027". */
        fun codeOf(id: String): String = Regex("(\\d{6,})$").find(id)?.value ?: id

        /** Тип поезда из ID точки остановки: "StopPoint:OCETrain TER-87212118" → "Train TER". */
        fun modeOf(id: String): String =
            if (id.startsWith("StopPoint:OCE")) id.removePrefix("StopPoint:OCE").substringBeforeLast('-') else ""
    }
}

/** Строит [GtfsIndex] из zip-архива GTFS. */
object GtfsBuilder {

    fun build(zipFile: File): GtfsIndex = ZipFile(zipFile).use { zip ->
        fun open(name: String): BufferedReader {
            val e = zip.getEntry(name) ?: throw IOException("В архиве нет $name")
            return BufferedReader(InputStreamReader(zip.getInputStream(e), Charsets.UTF_8), 1 shl 16)
        }
        val row = ArrayList<String>(16)

        // ---- Станции ----
        val stationIdx = HashMap<String, Int>()
        val stCode = ArrayList<String>()
        val stName = ArrayList<String>()
        val stLat = ArrayList<Float>()
        val stLon = ArrayList<Float>()
        fun station(code: String, name: String, lat: Float = 0f, lon: Float = 0f): Int = stationIdx.getOrPut(code) {
            stCode.add(code); stName.add(name); stLat.add(lat); stLon.add(lon); stCode.size - 1
        }
        val stopStation = HashMap<String, Int>()
        val stopMode = HashMap<String, String>()
        open("stops.txt").use { r ->
            val h = Header(r.readLine())
            val cId = h.col("stop_id"); val cName = h.col("stop_name")
            val cType = h.opt("location_type"); val cParent = h.opt("parent_station")
            val cLat = h.opt("stop_lat"); val cLon = h.opt("stop_lon")
            val points = ArrayList<Array<String>>()
            forEachRow(r, row) {
                val id = it[cId]; val name = it[cName]
                val lat = it.getOrNull(cLat).orEmpty(); val lon = it.getOrNull(cLon).orEmpty()
                val type = it.getOrNull(cType).orEmpty()
                if (type == "1") station(GtfsIndex.codeOf(id), name, lat.toFloatOrNull() ?: 0f, lon.toFloatOrNull() ?: 0f)
                else points.add(arrayOf(id, name, it.getOrNull(cParent).orEmpty(), lat, lon))
            }
            for ((id, name, parent, lat, lon) in points) {
                val la = lat.toFloatOrNull() ?: 0f
                val lo = lon.toFloatOrNull() ?: 0f
                val idx = if (parent.isNotEmpty()) {
                    stationIdx[GtfsIndex.codeOf(parent)] ?: station(GtfsIndex.codeOf(parent), name, la, lo)
                } else station(GtfsIndex.codeOf(id), name, la, lo)
                if (stLat[idx] == 0f && stLon[idx] == 0f) { stLat[idx] = la; stLon[idx] = lo }
                stopStation[id] = idx
                stopMode[id] = GtfsIndex.modeOf(id)
            }
        }

        // ---- Календарь (в выгрузке SNCF только calendar_dates с exception_type=1) ----
        val svcIdx = HashMap<String, Int>()
        val calSvc = IntList(); val calDay = IntList()
        open("calendar_dates.txt").use { r ->
            val h = Header(r.readLine())
            val cSvc = h.col("service_id"); val cDate = h.col("date"); val cEx = h.col("exception_type")
            forEachRow(r, row) {
                if (it[cEx] != "1") return@forEachRow
                val s = svcIdx.getOrPut(it[cSvc]) { svcIdx.size }
                val d = it[cDate]
                val day = LocalDate.of(d.substring(0, 4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt()).toEpochDay()
                calSvc.add(s); calDay.add(day.toInt())
            }
        }
        if (calDay.size == 0) throw IOException("Пустой календарь")
        var minDay = Int.MAX_VALUE; var maxDay = Int.MIN_VALUE
        for (k in 0 until calDay.size) { minDay = minOf(minDay, calDay[k]); maxDay = maxOf(maxDay, calDay[k]) }
        val nDays = maxDay - minDay + 1
        val serviceDays = Array(svcIdx.size) { LongArray((nDays + 63) / 64) }
        for (k in 0 until calDay.size) {
            val off = calDay[k] - minDay
            serviceDays[calSvc[k]][off / 64] = serviceDays[calSvc[k]][off / 64] or (1L shl (off % 64))
        }

        // ---- Рейсы ----
        val tripIdx = HashMap<String, Int>(100_000)
        val tripIds = ArrayList<String>(); val tripNums = ArrayList<String>(); val tripSvc = IntList()
        open("trips.txt").use { r ->
            val h = Header(r.readLine())
            val cTrip = h.col("trip_id"); val cSvc = h.col("service_id"); val cHead = h.opt("trip_headsign")
            forEachRow(r, row) {
                tripIdx[it[cTrip]] = tripIds.size
                tripIds.add(it[cTrip])
                tripNums.add(it.getOrNull(cHead).orEmpty())
                tripSvc.add(svcIdx[it[cSvc]] ?: -1)
            }
        }
        val nTrips = tripIds.size
        val tripStart = IntArray(nTrips) { -1 }
        val tripCount = IntArray(nTrips)
        val tripMode = IntArray(nTrips)

        // ---- Остановки рейсов ----
        val modeIdx = HashMap<String, Int>(); val modes = ArrayList<String>()
        val evSt = IntList(600_000); val evArr = IntList(600_000); val evDep = IntList(600_000); val evFl = IntList(600_000)
        open("stop_times.txt").use { r ->
            val h = Header(r.readLine())
            val cTrip = h.col("trip_id"); val cArr = h.col("arrival_time"); val cDep = h.col("departure_time")
            val cStop = h.col("stop_id"); val cPick = h.opt("pickup_type"); val cDrop = h.opt("drop_off_type")
            var curId = ""
            var cur = -1
            forEachRow(r, row) {
                val tid = it[cTrip]
                if (tid != curId) {
                    curId = tid
                    cur = tripIdx[tid] ?: -1
                    if (cur >= 0) { tripStart[cur] = evSt.size; tripCount[cur] = 0 }
                }
                if (cur < 0) return@forEachRow
                val stop = it[cStop]
                val st = stopStation[stop] ?: station(GtfsIndex.codeOf(stop), stop)
                if (tripCount[cur] == 0) {
                    val m = stopMode[stop].orEmpty()
                    tripMode[cur] = modeIdx.getOrPut(m) { modes.add(m); modes.size - 1 }
                }
                val a = it[cArr].ifEmpty { it[cDep] }
                val d = it[cDep].ifEmpty { it[cArr] }
                evSt.add(st)
                evArr.add(parseTime(a))
                evDep.add(parseTime(d))
                evFl.add((if (it.getOrNull(cPick) == "1") 1 else 0) or (if (it.getOrNull(cDrop) == "1") 2 else 0))
                tripCount[cur]++
            }
        }

        GtfsIndex(
            builtAt = System.currentTimeMillis(),
            firstDay = minDay.toLong(),
            nDays = nDays,
            stationCode = stCode.toTypedArray(),
            stationName = stName.toTypedArray(),
            stationLat = stLat.toFloatArray(),
            stationLon = stLon.toFloatArray(),
            modes = modes.toTypedArray(),
            tripId = tripIds.toTypedArray(),
            tripNumber = tripNums.toTypedArray(),
            tripService = tripSvc.toArray(),
            tripMode = tripMode,
            tripStart = tripStart,
            tripCount = tripCount,
            serviceDays = serviceDays,
            evStation = evSt.toArray(),
            evArr = evArr.toArray(),
            evDep = evDep.toArray(),
            evFlags = ByteArray(evFl.size) { evFl[it].toByte() },
        )
    }

    private fun parseTime(s: String): Int {
        val p = s.trim().split(':')
        if (p.size < 2) return 0
        return p[0].toInt() * 3600 + p[1].toInt() * 60 + (p.getOrNull(2)?.toInt() ?: 0)
    }

    private inline fun forEachRow(r: BufferedReader, row: ArrayList<String>, block: (ArrayList<String>) -> Unit) {
        while (true) {
            val line = r.readLine() ?: break
            if (line.isBlank()) continue
            block(splitCsv(line, row))
        }
    }

    private class Header(line: String?) {
        private val cols = splitCsv((line ?: throw IOException("Пустой файл")).removePrefix("﻿"), ArrayList()).map { it.trim() }
        fun col(name: String): Int = cols.indexOf(name).also { if (it < 0) throw IOException("Нет колонки $name") }
        fun opt(name: String): Int = cols.indexOf(name)
    }

    private fun splitCsv(line: String, out: ArrayList<String>): ArrayList<String> {
        out.clear()
        if (line.indexOf('"') < 0) {
            var start = 0
            while (true) {
                val i = line.indexOf(',', start)
                if (i < 0) { out.add(line.substring(start)); break }
                out.add(line.substring(start, i))
                start = i + 1
            }
            return out
        }
        val sb = StringBuilder()
        var inQ = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') { sb.append('"'); i++ } else inQ = false
                } else sb.append(c)
            } else when (c) {
                '"' -> inQ = true
                ',' -> { out.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }
}

/** Растущий массив int без боксинга. */
class IntList(capacity: Int = 1024) {
    private var a = IntArray(capacity)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    operator fun get(i: Int): Int = a[i]
    fun toArray(): IntArray = a.copyOf(size)
}
