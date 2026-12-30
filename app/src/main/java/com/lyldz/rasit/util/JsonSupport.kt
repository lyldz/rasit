package com.lyldz.rasit.util

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

/**
 * org.json/AOSP uyumlu güvenli okuma yardımcıları.
 *
 * - [optStringOrNull]: AOSP `optString(null)` değerinin literal `"null"` döndürmesini engeller.
 * - `strict*`: yalnız gerçek JSON primitif tiplerini kabul eder; sayısal string/boolean
 *   zorlamalarını ve sonlu olmayan sayıları reddeder.
 */

fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return opt(key) as? String
}

fun JSONObject.optStrictStringOrNull(key: String): String? = optStringOrNull(key)

fun JSONObject.optStrictDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val value = (opt(key) as? Number)?.toDouble() ?: return null
    return value.takeIf { it.isFinite() }
}

fun JSONObject.optStrictLongOrNull(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    return (opt(key) as? Number)?.toStrictLongOrNull()
}

fun JSONObject.optStrictIntOrNull(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return (opt(key) as? Number)?.toStrictIntOrNull()
}

fun JSONObject.optStrictBooleanOrNull(key: String): Boolean? {
    if (!has(key) || isNull(key)) return null
    return opt(key) as? Boolean
}

fun JSONArray.optStringOrNull(index: Int): String? {
    if (index < 0 || index >= length() || isNull(index)) return null
    return opt(index) as? String
}

fun JSONArray.optStrictDoubleOrNull(index: Int): Double? {
    if (index < 0 || index >= length() || isNull(index)) return null
    val value = (opt(index) as? Number)?.toDouble() ?: return null
    return value.takeIf { it.isFinite() }
}

fun JSONArray.optStrictLongOrNull(index: Int): Long? {
    if (index < 0 || index >= length() || isNull(index)) return null
    return (opt(index) as? Number)?.toStrictLongOrNull()
}

fun JSONArray.optStrictIntOrNull(index: Int): Int? {
    if (index < 0 || index >= length() || isNull(index)) return null
    return (opt(index) as? Number)?.toStrictIntOrNull()
}

private fun Number.toStrictLongOrNull(): Long? = when (this) {
    is Byte -> toLong()
    is Short -> toLong()
    is Int -> toLong()
    is Long -> this
    is BigInteger -> if (bitLength() <= 63) toLong() else null
    is BigDecimal -> runCatching { longValueExact() }.getOrNull()
    is Float, is Double -> {
        val d = toDouble()
        if (!d.isFinite() || d % 1.0 != 0.0 || d < Long.MIN_VALUE.toDouble() || d >= Long.MAX_VALUE.toDouble()) {
            null
        } else {
            d.toLong()
        }
    }
    else -> null
}

private fun Number.toStrictIntOrNull(): Int? = when (this) {
    is Byte -> toInt()
    is Short -> toInt()
    is Int -> this
    is Long -> if (this in Int.MIN_VALUE..Int.MAX_VALUE) toInt() else null
    is BigInteger -> if (bitLength() <= 31) toInt() else null
    is BigDecimal -> runCatching { intValueExact() }.getOrNull()
    is Float, is Double -> {
        val d = toDouble()
        if (!d.isFinite() || d % 1.0 != 0.0 || d < Int.MIN_VALUE.toDouble() || d > Int.MAX_VALUE.toDouble()) {
            null
        } else {
            d.toInt()
        }
    }
    else -> null
}
