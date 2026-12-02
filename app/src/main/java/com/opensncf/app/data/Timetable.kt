package com.opensncf.app.data

import android.content.Context
import com.opensncf.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Источник данных — официальные открытые данные SNCF (transport.data.gouv.fr), без токена:
 *  - расписание GTFS (TGV INOUI, OUIGO, Intercités, TER) — скачивается раз в 3 дня (~6 МБ);
 *  - GTFS-Realtime — задержки и отмены, только когда поезд скоро.
 */
object Timetable {
    private const val GTFS_URL = "https://eu.ftp.opendatasoft.com/sncf/plandata/Export_OpenData_SNCF_GTFS_NewTripId.zip"
    private const val RT_URL = "https://proxy.transport.data.gouv.fr/resource/sncf-gtfs-rt-trip-updates"
    private const val SIRI_URL = "https://proxy.transport.data.gouv.fr/resource/sncf-siri-lite-estimated-timetable"
    private const val SIRI_MAX_AGE = 5 * 60_000L
    private const val SIRI_USABLE_AGE = 30 * 60_000L // старше — платформы могли смениться, не показываем
    private const val SIRI_WINDOW = 60 * 60_000L // платформы нужны для поездов в ближайший час
    private const val RT_USABLE_AGE = 10 * 60_000L // старая лента задержек при ошибке сети не годится

    private const val INDEX_MAX_AGE = 3 * 24 * 3_600_000L
    private const val RETRY_DOWNLOAD_AFTER = 30 * 60_000L
    private const val RT_MAX_AGE = 90_000L
    private const val RT_WINDOW = 3 * 3_600_000L // задержки нужны только для поездов в ближайшие 3 часа

    private val indexMutex = Mutex()
    private val rtMutex = Mutex()
    @Volatile private var index: GtfsIndex? = null
    @Volatile private var lastDownloadAttempt = 0L
    @Volatile private var rt: RtFeed? = null
    private val siriMutex = Mutex()
    @Volatile private var siri: SiriPlatforms? = null

    /** Есть поезд в ближайший час, у которого ещё нет платформы? */
    fun platformsWanted(list: List<Journey>): Boolean {
        val now = System.currentTimeMillis()
        return list.any { !it.cancelled && it.mainLeg.depPlatform.isEmpty() && it.departure in (now - 10 * 60_000L)..(now + SIRI_WINDOW) }
    }

    /**
     * Скачать ленту платформ (~14 МБ), если кэш старше 5 минут.
     * @return true, если получены новые данные (тогда стоит пересобрать список поездов).
     */
    suspend fun fetchPlatforms(): Boolean {
        val before = siri
        val after = platforms()
        return after != null && after !== before
    }

    /** Платформы (тяжёлая лента ~14 МБ). При ошибке — null. */
    private suspend fun platforms(): SiriPlatforms? = siriMutex.withLock {
        withContext(Dispatchers.IO) {
            val cached = siri
            if (cached != null && System.currentTimeMillis() - cached.fetchedAt < SIRI_MAX_AGE) return@withContext cached
            try {
                val c = URL(SIRI_URL).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15_000
                    c.readTimeout = 60_000
                    if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                    c.inputStream.reader(Charsets.UTF_8).use { SiriParser.parse(it) }.also { siri = it }
                } finally {
                    c.disconnect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cached
            }
        }
    }

    private val _status = MutableStateFlow<String?>(null)
    /** Что сейчас происходит (для UI): «Скачиваю расписание…» и т.п. */
    val status: StateFlow<String?> = _status

    fun loadedIndex(): GtfsIndex? = index

    /** Индекс расписания: из памяти, из файла или свежескачанный. */
    suspend fun index(context: Context, forceDownload: Boolean = false): GtfsIndex = indexMutex.withLock {
        withContext(Dispatchers.IO) {
            val file = File(context.filesDir, "gtfs.idx")
            var idx = index ?: if (file.exists()) runCatching { GtfsIndex.load(file) }.getOrNull() else null
            val now = System.currentTimeMillis()
            val today = LocalDate.now(Fmt.PARIS).toEpochDay()
            val stale = idx == null || now - idx.builtAt > INDEX_MAX_AGE || idx.lastDay < today + 1
            val mayRetry = now - lastDownloadAttempt > RETRY_DOWNLOAD_AFTER
            if (forceDownload || (stale && (idx == null || mayRetry))) {
                lastDownloadAttempt = now
                try {
                    _status.value = Txt.s(R.string.tt_downloading)
                    val zip = File(context.cacheDir, "gtfs.zip")
                    download(GTFS_URL, zip)
                    _status.value = Txt.s(R.string.tt_processing)
                    val built = GtfsBuilder.build(zip)
                    val tmp = File(context.filesDir, "gtfs.idx.tmp")
                    built.save(tmp)
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                    zip.delete()
                    idx = built
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (idx == null) {
                        throw ApiException(Txt.s(R.string.tt_failed, e.message ?: e.javaClass.simpleName), retryable = true)
                    }
                    // Есть старое расписание — работаем на нём.
                } finally {
                    _status.value = null
                }
            }
            index = idx
            idx!!
        }
    }

    /** Лента задержек; при ошибке — null (показываем расписание без задержек). */
    private suspend fun realtime(): RtFeed? = rtMutex.withLock {
        withContext(Dispatchers.IO) {
            val cached = rt
            if (cached != null && System.currentTimeMillis() - cached.fetchedAt < RT_MAX_AGE) return@withContext cached
            try {
                val bytes = fetchBytes(RT_URL)
                RtFeed(System.currentTimeMillis(), RtParser.parse(bytes)).also { rt = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Сети нет: старая лента годится, только если она свежая, иначе «задержек нет» было бы враньём
                cached?.takeIf { System.currentTimeMillis() - it.fetchedAt < RT_USABLE_AGE }
            }
        }
    }

    suspend fun searchStations(context: Context, query: String): List<Station> {
        val idx = index(context)
        val q = GtfsIndex.normalize(query.trim())
        if (q.length < 2) return emptyList()
        return withContext(Dispatchers.Default) {
            val names = idx.normName
            val hits = ArrayList<Pair<Int, Int>>()
            for (i in names.indices) {
                if (!idx.used[i]) continue
                val p = names[i].indexOf(q)
                if (p < 0) continue
                val rank = when {
                    p == 0 -> 0
                    names[i][p - 1] == ' ' -> 1
                    else -> 2
                }
                hits.add(i to rank)
            }
            hits.sortedWith(compareBy({ it.second }, { idx.stationName[it.first].length }))
                .take(25)
                .map { Station(idx.stationCode[it.first], idx.stationName[it.first]) }
        }
    }

    /**
     * Прямые поезда from → to начиная с момента [at] (парижское время).
     * Платформы берутся только из уже скачанной ленты (см. [fetchPlatforms]) — поиск их не ждёт.
     */
    suspend fun journeys(
        context: Context,
        fromId: String,
        toId: String,
        at: LocalDateTime,
        count: Int,
    ): List<Journey> {
        val idx = index(context)
        val a = idx.stationOf(fromId) ?: throw ApiException(Txt.s(R.string.err_from_missing))
        val b = idx.stationOf(toId) ?: throw ApiException(Txt.s(R.string.err_to_missing))
        val fromMs = at.atZone(Fmt.PARIS).toInstant().toEpochMilli()

        // Берём с запасом на час назад: опаздывающий поезд мог ещё не уехать.
        val hits = withContext(Dispatchers.Default) {
            idx.direct(a, b, fromMs - 3_600_000L, fromMs + 36 * 3_600_000L)
        }
        val now = System.currentTimeMillis()
        val needRt = hits.any { it.dep in (now - 3_600_000L)..(now + RT_WINDOW) }
        val feed = if (needRt) realtime() else null
        val plat = siri?.takeIf { now - it.fetchedAt < SIRI_USABLE_AGE }

        // Сборка поездок (задержки, платформы, склейка) — не в главном потоке
        return withContext(Dispatchers.Default) {
            val built = hits.asSequence()
                .map { build(idx, it, feed, plat, now) }
                .filter { it.departure >= fromMs }
                .sortedBy { it.departure }
                .toList()
            mergeCoupled(built).take(count)
        }
    }

    /**
     * Сдвоенные поезда (например, два TGV, сцепленные вместе) идут с одинаковым временем,
     * но под разными номерами. Показываем их одной строкой: «TGV INOUI 9572/9574».
     */
    private fun mergeCoupled(list: List<Journey>): List<Journey> =
        list.groupBy { it.departure to it.arrival }.values.map { group ->
            if (group.size == 1) return@map group[0]
            val first = group.firstOrNull { !it.cancelled } ?: group[0]
            // «TGV INOUI 2356/ICE 9576»: тип пишем у второго номера, только если он другой
            val numbers = group.map { j ->
                val l = j.mainLeg
                if (l.mode == first.mainLeg.mode) l.number else "${l.mode} ${l.number}".trim()
            }.filter { it.isNotEmpty() }.distinct()
            val leg = first.mainLeg.copy(
                number = numbers.joinToString("/"),
                depPlatform = group.firstNotNullOfOrNull { it.mainLeg.depPlatform.ifEmpty { null } }.orEmpty(),
                arrPlatform = group.firstNotNullOfOrNull { it.mainLeg.arrPlatform.ifEmpty { null } }.orEmpty(),
            )
            first.copy(legs = listOf(leg), status = if (group.all { it.cancelled }) "NO_SERVICE" else first.status)
        }

    private val YMD: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE

    private fun build(idx: GtfsIndex, h: GtfsIndex.Hit, feed: RtFeed?, plat: SiriPlatforms?, now: Long): Journey {
        val t = h.trip
        val base = idx.dayBase(h.day)
        val schedDep = base + idx.evDep[h.evA] * 1000L
        val schedArr = base + idx.evArr[h.evB] * 1000L

        var depDelay = 0
        var arrDelay = 0
        var cancelled = false

        val rtTrip = feed?.trips?.get(idx.tripId[t])?.let { list ->
            val ds = LocalDate.ofEpochDay(h.day).format(YMD)
            list.firstOrNull { it.startDate == ds } ?: list.firstOrNull { it.startDate.isEmpty() }
        }
        if (rtTrip != null) {
            cancelled = rtTrip.canceled
            var delay = 0 // задержка распространяется вперёд по маршруту
            for (i in idx.tripStart[t]..h.evB) {
                val st = rtTrip.stops[idx.stationCode[idx.evStation[i]]]
                if (st != null) {
                    val sArr = base + idx.evArr[i] * 1000L
                    val sDep = base + idx.evDep[i] * 1000L
                    if (st.arrTime != null) delay = ((st.arrTime * 1000 - sArr) / 1000).toInt()
                    else if (st.arrDelay != null) delay = st.arrDelay
                    if (i == h.evB) arrDelay = delay
                    if (st.depTime != null) delay = ((st.depTime * 1000 - sDep) / 1000).toInt()
                    else if (st.depDelay != null) delay = st.depDelay
                    if (st.skipped && (i == h.evA || i == h.evB)) cancelled = true
                } else if (i == h.evB) {
                    arrDelay = delay
                }
                if (i == h.evA) depDelay = delay
            }
        }

        val tripEnd = idx.tripStart[t] + idx.tripCount[t] - 1
        val number = idx.tripNumber[t]
        val depPlatform = plat?.departure(idx.stationCode[idx.evStation[h.evA]], schedDep, number).orEmpty()
        val arrPlatform = plat?.arrival(idx.stationCode[idx.evStation[h.evB]], schedArr, number).orEmpty()
        val leg = Leg(
            mode = displayMode(idx.modes[idx.tripMode[t]]),
            network = "",
            number = idx.tripNumber[t],
            direction = idx.stationName[idx.evStation[tripEnd]],
            from = idx.stationName[idx.evStation[h.evA]],
            to = idx.stationName[idx.evStation[h.evB]],
            departure = schedDep + depDelay * 1000L,
            arrival = schedArr + arrDelay * 1000L,
            baseDeparture = schedDep,
            baseArrival = schedArr,
            depPlatform = depPlatform,
            arrPlatform = arrPlatform,
        )
        // «Проверено вживую»: лента задержек есть и поезд попадает в окно, для которого она загружается
        val live = feed != null && schedDep in (now - 3_600_000L)..(now + RT_WINDOW)
        return Journey(listOf(leg), transfers = 0, status = if (cancelled) "NO_SERVICE" else "", live = live)
    }

    private fun displayMode(m: String): String = when (m) {
        "Train TER" -> "TER"
        "" -> "Train"
        else -> m
    }

    private fun download(url: String, dest: File) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        } finally {
            c.disconnect()
        }
    }

    private fun fetchBytes(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }
}
