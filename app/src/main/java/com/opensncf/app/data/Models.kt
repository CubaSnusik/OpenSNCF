package com.opensncf.app.data

import org.json.JSONArray
import org.json.JSONObject

/** Вокзал / остановка (stop_area в терминах Navitia). */
data class Station(val id: String, val name: String, val label: String = name) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("label", label)

    companion object {
        fun fromJson(o: JSONObject) = Station(
            id = o.getString("id"),
            name = o.getString("name"),
            label = o.optString("label").ifBlank { o.getString("name") },
        )
    }
}

/** Один участок поездки на конкретном поезде. Время — epoch millis. */
data class Leg(
    val mode: String,          // "TER", "TGV INOUI", "OUIGO", "INTERCITES"...
    val network: String,       // "TER Grand Est"...
    val number: String,        // номер поезда, например "830104"
    val direction: String,
    val from: String,
    val to: String,
    val departure: Long,
    val arrival: Long,
    val baseDeparture: Long,   // по расписанию (без учёта задержки)
    val baseArrival: Long,
    val depPlatform: String = "", // платформа отправления (если SNCF уже объявила)
    val arrPlatform: String = "", // платформа прибытия
) {
    fun toJson(): JSONObject = JSONObject()
        .put("mode", mode).put("network", network).put("number", number)
        .put("direction", direction).put("from", from).put("to", to)
        .put("dep", departure).put("arr", arrival)
        .put("bdep", baseDeparture).put("barr", baseArrival)
        .put("pdep", depPlatform).put("parr", arrPlatform)

    companion object {
        fun fromJson(o: JSONObject) = Leg(
            mode = o.optString("mode"),
            network = o.optString("network"),
            number = o.optString("number"),
            direction = o.optString("direction"),
            from = o.optString("from"),
            to = o.optString("to"),
            departure = o.getLong("dep"),
            arrival = o.getLong("arr"),
            baseDeparture = o.getLong("bdep"),
            baseArrival = o.getLong("barr"),
            depPlatform = o.optString("pdep"),
            arrPlatform = o.optString("parr"),
        )
    }
}

/** Поездка из A в B (может состоять из нескольких поездов с пересадками). */
data class Journey(
    val legs: List<Leg>,
    val transfers: Int,
    val status: String,        // "", "NO_SERVICE" (отменён)...
    /** Задержки по этому поезду действительно проверены по данным реального времени. */
    val live: Boolean = false,
) {
    val mainLeg: Leg get() = legs.first()
    val departure: Long get() = legs.first().departure
    val arrival: Long get() = legs.last().arrival
    val baseDeparture: Long get() = legs.first().baseDeparture
    val baseArrival: Long get() = legs.last().baseArrival
    val durationSec: Int get() = ((arrival - departure) / 1000).toInt()
    val delayMinutes: Int get() = ((departure - baseDeparture) / 60_000).toInt()
    val arrivalDelayMinutes: Int get() = ((arrival - baseArrival) / 60_000).toInt()
    val cancelled: Boolean get() = status == "NO_SERVICE"

    /** Уникальный ключ для списков (время + тип + номер поезда). */
    val key: String get() = "$departure-$arrival-${legs.joinToString("+") { it.mode + it.number }}"

    val trainsSummary: String
        get() = legs.joinToString(" + ") { "${it.mode} ${it.number}".trim() }

    val transfersText: String
        get() = when (transfers) {
            0 -> "без пересадок"
            1 -> "1 пересадка"
            in 2..4 -> "$transfers пересадки"
            else -> "$transfers пересадок"
        }

    fun toJson(): JSONObject = JSONObject()
        .put("legs", JSONArray(legs.map { it.toJson() }))
        .put("transfers", transfers)
        .put("status", status)
        .put("live", live)

    companion object {
        fun fromJson(o: JSONObject): Journey {
            val arr = o.getJSONArray("legs")
            return Journey(
                legs = (0 until arr.length()).map { Leg.fromJson(arr.getJSONObject(it)) },
                transfers = o.optInt("transfers"),
                status = o.optString("status"),
                live = o.optBoolean("live", false),
            )
        }
    }
}

/** NEUTRAL — данных реального времени нет, показываем только расписание. */
enum class StatusKind { OK, WARN, BAD, NEUTRAL }

data class JourneyStatus(val text: String, val kind: StatusKind)

/**
 * @param fresh данные получены недавно. Если кэш старый, «Вовремя» уже нельзя утверждать.
 */
fun Journey.statusInfo(fresh: Boolean = true): JourneyStatus {
    val d = maxOf(delayMinutes, arrivalDelayMinutes)
    return when {
        cancelled -> JourneyStatus("Отменён", StatusKind.BAD)
        d > 0 -> JourneyStatus("Задержка +$d мин", StatusKind.WARN)
        live && fresh -> JourneyStatus("Вовремя", StatusKind.OK)
        else -> JourneyStatus("По расписанию", StatusKind.NEUTRAL)
    }
}

class ApiException(message: String, val retryable: Boolean = false) : Exception(message)
