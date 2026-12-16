package id.mola.galery.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatDate(timestampSeconds: Long): String {
    return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
        .format(Date(timestampSeconds * 1000))
}

fun formatMonth(timestampSeconds: Long): String {
    return SimpleDateFormat("MMMM yyyy", Locale.US)
        .format(Date(timestampSeconds * 1000))
        .replaceFirstChar { it.uppercase() }
}
