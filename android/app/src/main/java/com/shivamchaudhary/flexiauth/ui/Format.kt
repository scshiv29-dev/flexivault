package com.shivamchaudhary.flexiauth.ui

import java.net.URI
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun relativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0) return "never"
    val delta = now - timestamp
    val minutes = Math.round(delta / 60_000.0)
    val hours = Math.round(minutes / 60.0)
    val days = Math.round(hours / 24.0)
    return when {
        delta < 45_000 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        else -> SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd"), Locale.getDefault()).format(Date(timestamp))
    }
}

fun formatDate(timestamp: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(timestamp))

fun greeting(hour: Int = Calendar.getInstance()[Calendar.HOUR_OF_DAY]): String = when {
    hour < 5 -> "Good night"
    hour < 12 -> "Good morning"
    hour < 18 -> "Good afternoon"
    else -> "Good evening"
}

fun serverHost(url: String): String =
    try { URI(url).authority } catch (_: Exception) { null } ?: url.substringAfter("://").trimEnd('/')

fun count(number: Int, one: String, many: String = one + "s") = "$number ${if (number == 1) one else many}"
