package com.lostnfound.app.ui

import android.text.format.DateUtils
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
private val dateOnly = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** "3 Dec 2026, 10:15 am" in the phone's time zone and language. */
fun formatDateTime(iso: String): String =
    runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).format(dateTime) }.getOrDefault(iso)

fun formatDate(iso: String): String =
    runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).format(dateOnly) }.getOrDefault(iso)

/** "5 minutes ago", "Yesterday", "3 days ago": how long ago, for scanning a list. Older than a week: the date. */
fun timeAgo(iso: String, now: Long = System.currentTimeMillis()): String = runCatching {
    val millis = Instant.parse(iso).toEpochMilli()
    if (now - millis > DateUtils.WEEK_IN_MILLIS) formatDate(iso)
    else DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS).toString()
}.getOrDefault(iso)
