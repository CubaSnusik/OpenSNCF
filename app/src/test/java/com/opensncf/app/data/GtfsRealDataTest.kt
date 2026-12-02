package com.opensncf.app.data

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Проверка на реальной выгрузке SNCF. Запуск:
 *   GTFS_ZIP=путь/к/gtfs.zip GTFS_RT=путь/к/rt.pb gradle testDebugUnitTest
 */
class GtfsRealDataTest {

    @Test
    fun vendenheimToStrasbourg() {
        val zipPath = System.getenv("GTFS_ZIP")
        assumeTrue("GTFS_ZIP не задан", zipPath != null && File(zipPath).exists())

        var t0 = System.currentTimeMillis()
        val built = GtfsBuilder.build(File(zipPath!!))
        println("build: ${System.currentTimeMillis() - t0} ms, trips=${built.tripId.size}, events=${built.evStation.size}, stations=${built.stationCode.size}, modes=${built.modes.toList()}")

        val f = File.createTempFile("gtfs", ".idx")
        t0 = System.currentTimeMillis()
        built.save(f)
        val idx = GtfsIndex.load(f)
        println("save+load: ${System.currentTimeMillis() - t0} ms, file=${f.length() / 1024} KB")
        f.delete()

        val a = idx.stationOf("87212118")!!
        val b = idx.stationOf("87212027")!!
        println("A=${idx.stationName[a]} B=${idx.stationName[b]}")

        val day = LocalDate.now(Fmt.PARIS).plusDays(1)
        val from = day.atTime(6, 0).atZone(Fmt.PARIS).toInstant().toEpochMilli()
        t0 = System.currentTimeMillis()
        val hits = idx.direct(a, b, from, from + 12 * 3_600_000L)
        println("query: ${System.currentTimeMillis() - t0} ms, hits=${hits.size}")
        for (h in hits.take(10)) {
            val arr = idx.dayBase(h.day) + idx.evArr[h.evB] * 1000L
            println("  ${Fmt.time(h.dep)} -> ${Fmt.time(arr)}  ${idx.modes[idx.tripMode[h.trip]]} ${idx.tripNumber[h.trip]}")
        }
        assertTrue("Нет поездов Vendenheim → Strasbourg", hits.isNotEmpty())

        // Обратное направление
        val back = idx.direct(b, a, from, from + 12 * 3_600_000L)
        println("back hits=${back.size}")
        assertTrue(back.isNotEmpty())

        // Поиск по названию
        val q = GtfsIndex.normalize("strasb")
        val found = idx.stationName.indices.filter { idx.used[it] && idx.normName[it].contains(q) }.map { idx.stationName[it] }
        println("search 'strasb': $found")

        // Strasbourg → Paris Est: сдвоенные TGV с одинаковым временем (из-за них падал список)
        val pe = idx.stationOf("87113001")!!
        val toParis = idx.direct(b, pe, from, from + 24 * 3_600_000L)
        val dup = toParis.groupBy { it.dep to (idx.dayBase(it.day) + idx.evArr[it.evB] * 1000L) }.filter { it.value.size > 1 }
        println("Strasbourg→Paris Est: ${toParis.size} поездов, сдвоенных пар: ${dup.size}")
        dup.values.take(3).forEach { g -> println("  ${Fmt.time(g[0].dep)}: " + g.joinToString("/") { idx.modes[idx.tripMode[it.trip]] + " " + idx.tripNumber[it.trip] }) }

        // Ближайший вокзал по координатам (центр Vendenheim и площадь Клебер в Страсбурге)
        val (nv, dv) = idx.nearest(48.6680, 7.7150)!!
        println("nearest to Vendenheim centre: ${idx.stationName[nv]} ${dv.toInt()} m")
        assertTrue(idx.stationCode[nv] == "87212118")
        val (nk, dk) = idx.nearest(48.5834, 7.7458)!!
        println("nearest to place Kléber: ${idx.stationName[nk]} ${dk.toInt()} m; to Strasbourg main: ${idx.distanceTo(b, 48.5834, 7.7458).toInt()} m")
    }

    @Test
    fun siriPlatforms() {
        val zipPath = System.getenv("GTFS_ZIP")
        val siriPath = System.getenv("GTFS_SIRI")
        assumeTrue(zipPath != null && siriPath != null && File(siriPath).exists())
        val t0 = System.currentTimeMillis()
        val plat = File(siriPath!!).reader().use { SiriParser.parse(it) }
        println("siri parse: ${System.currentTimeMillis() - t0} ms, keys=${plat.size}")

        val idx = GtfsBuilder.build(File(zipPath!!))
        val a = idx.stationOf("87212118")!!
        val b = idx.stationOf("87212027")!!
        val now = System.currentTimeMillis()
        var matched = 0
        for ((from, to, label) in listOf(Triple(a, b, "V→S"), Triple(b, a, "S→V"))) {
            val hits = idx.direct(from, to, now - 3 * 3_600_000L, now + 3 * 3_600_000L)
            for (h in hits) {
                val sDep = idx.dayBase(h.day) + idx.evDep[h.evA] * 1000L
                val sArr = idx.dayBase(h.day) + idx.evArr[h.evB] * 1000L
                val num = idx.tripNumber[h.trip]
                val pd = plat.departure(idx.stationCode[from], sDep, num)
                val pa = plat.arrival(idx.stationCode[to], sArr, num)
                if (pd != null || pa != null) matched++
                println("  $label ${Fmt.time(sDep)} TER $num  платф. отпр=${pd ?: "-"} приб=${pa ?: "-"}")
            }
        }
        assertTrue("Ни одной платформы не сопоставлено", matched > 0)
    }

    @Test
    fun realtimeFeed() {
        val rtPath = System.getenv("GTFS_RT")
        assumeTrue("GTFS_RT не задан", rtPath != null && File(rtPath).exists())
        val trips = RtParser.parse(File(rtPath!!).readBytes())
        val all = trips.values.flatten()
        println("rt trips=${trips.size}, canceled=${all.count { it.canceled }}, stops=${all.sumOf { it.stops.size }}")
        val sample = all.firstOrNull { t -> t.stops.values.any { (it.depDelay ?: 0) > 0 || it.depTime != null } }
        sample?.let { t ->
            println("sample startDate=${t.startDate}")
            t.stops.values.take(3).forEach {
                println("  ${it.code} arrDelay=${it.arrDelay} arrTime=${it.arrTime?.let { s -> Instant.ofEpochSecond(s) }} depDelay=${it.depDelay} skipped=${it.skipped}")
            }
        }
        assertTrue(trips.isNotEmpty())

        // Поезда, которых нет в расписании GTFS (дополнительные): есть ли такие в ленте
        val zipPath = System.getenv("GTFS_ZIP")
        if (zipPath != null && File(zipPath).exists()) {
            val idx = GtfsBuilder.build(File(zipPath))
            val known = idx.tripId.toHashSet()
            val extra = trips.filterKeys { it !in known }.filterValues { list -> list.any { !it.canceled } }
            println("rt trips not in static GTFS: ${extra.size}")
            extra.entries.take(3).forEach { (id, l) -> println("  $id stops=${l.first().stops.size} modes=${l.first().stops.values.map { it.mode }.distinct()}") }
        }
    }
}
