package com.opensncf.app.data

import java.io.BufferedReader
import java.io.Reader
import java.time.OffsetDateTime

/** Платформа из SIRI для конкретного рейса на станции. [numbers] — номера поезда (TrainNumberRef). */
class PlatformInfo(val numbers: Set<String>, val platform: String)

/**
 * Платформы из ленты SNCF SIRI Lite «estimated-timetable».
 * Ключ: UIC-код станции + плановое время (с точностью до минуты) — так рейс SIRI
 * однозначно сопоставляется с рейсом из расписания GTFS.
 */
class SiriPlatforms(
    val fetchedAt: Long,
    private val dep: Map<String, List<PlatformInfo>>,
    private val arr: Map<String, List<PlatformInfo>>,
) {
    val size: Int get() = dep.size + arr.size

    fun departure(uic: String, aimedMs: Long, number: String): String? = pick(dep["$uic|${aimedMs / 60_000}"], number)
    fun arrival(uic: String, aimedMs: Long, number: String): String? = pick(arr["$uic|${aimedMs / 60_000}"], number)

    /**
     * Точное совпадение номера поезда. Если номер не совпал — платформы нет
     * (лучше не показать, чем показать платформу соседнего поезда).
     */
    private fun pick(list: List<PlatformInfo>?, number: String): String? {
        if (list.isNullOrEmpty()) return null
        if (number.isEmpty()) return list.singleOrNull()?.platform
        return list.firstOrNull { number in it.numbers }?.platform
    }
}

/** Потоковый разбор XML (без загрузки всех ~14 МБ в память). */
object SiriParser {
    private val VALUE_TAGS = setOf(
        "TrainNumberRef", "StopPointRef", "AimedDepartureTime", "AimedArrivalTime",
        "ArrivalPlatformName", "DeparturePlatformName",
    )

    fun parse(reader: Reader): SiriPlatforms {
        val r = if (reader is BufferedReader) reader else BufferedReader(reader, 1 shl 16)
        val dep = HashMap<String, MutableList<PlatformInfo>>()
        val arr = HashMap<String, MutableList<PlatformInfo>>()

        var numbers = HashSet<String>()
        var inCall = false
        var stop = ""
        var aimedDep: Long? = null
        var aimedArr: Long? = null
        var platDep = ""
        var platArr = ""

        val name = StringBuilder()
        val text = StringBuilder()
        var c = r.read()
        while (c != -1) {
            if (c != '<'.code) { c = r.read(); continue }

            name.setLength(0)
            c = r.read()
            while (c != -1 && c != '>'.code) { name.append(c.toChar()); c = r.read() }
            if (c == -1) break
            val raw = name.toString()
            val closing = raw.startsWith("/")
            val tag = raw.removePrefix("/").substringBefore(' ').substringAfter(':')

            if (closing) {
                if (tag == "EstimatedCall" || tag == "RecordedCall") {
                    if (platDep.isNotEmpty() && aimedDep != null) {
                        dep.getOrPut("$stop|${aimedDep / 60_000}") { ArrayList(1) }.add(PlatformInfo(numbers, platDep))
                    }
                    if (platArr.isNotEmpty() && aimedArr != null) {
                        arr.getOrPut("$stop|${aimedArr / 60_000}") { ArrayList(1) }.add(PlatformInfo(numbers, platArr))
                    }
                    inCall = false
                }
                c = r.read()
                continue
            }
            if (raw.endsWith("/") || raw.startsWith("?") || raw.startsWith("!")) { c = r.read(); continue }

            when (tag) {
                "EstimatedVehicleJourney" -> numbers = HashSet() // новый набор: старые записи ссылаются на свой
                "EstimatedCall", "RecordedCall" -> {
                    inCall = true; stop = ""; aimedDep = null; aimedArr = null; platDep = ""; platArr = ""
                }
            }
            if (tag in VALUE_TAGS) {
                text.setLength(0)
                c = r.read()
                while (c != -1 && c != '<'.code) { text.append(c.toChar()); c = r.read() }
                val v = unescape(text.toString().trim())
                when (tag) {
                    "TrainNumberRef" -> if (!inCall && v.isNotEmpty()) numbers.add(v)
                    "StopPointRef" -> if (inCall) stop = GtfsIndex.codeOf(v)
                    "AimedDepartureTime" -> if (inCall) aimedDep = parseTime(v)
                    "AimedArrivalTime" -> if (inCall) aimedArr = parseTime(v)
                    "DeparturePlatformName" -> if (inCall) platDep = v
                    "ArrivalPlatformName" -> if (inCall) platArr = v
                }
                continue // c уже указывает на '<' следующего тега
            }
            c = r.read()
        }
        return SiriPlatforms(System.currentTimeMillis(), dep, arr)
    }

    private fun parseTime(s: String): Long? = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()

    private fun unescape(s: String): String =
        if (s.indexOf('&') < 0) s
        else s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
