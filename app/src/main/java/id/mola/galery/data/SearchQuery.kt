package id.mola.galery.data

import id.mola.galery.model.MediaItem
import java.text.Normalizer
import java.util.Calendar

data class ParsedSearch(
    val tokens: List<String> = emptyList(),
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null,
    val weekday: Int? = null,
    val rangeStartMillis: Long? = null,
    val rangeEndMillis: Long? = null,
    val phrase: String = ""
) {
    val hasDate: Boolean
        get() = year != null || month != null || day != null ||
            weekday != null || rangeStartMillis != null
    val isEmpty: Boolean
        get() = tokens.isEmpty() && !hasDate
}

private val MONTH_NAMES = mapOf(
    "january" to 1, "januari" to 1, "jan" to 1,
    "february" to 2, "februari" to 2, "feb" to 2,
    "march" to 3, "maret" to 3, "mar" to 3,
    "april" to 4, "apr" to 4,
    "may" to 5, "mei" to 5,
    "june" to 6, "juni" to 6, "jun" to 6,
    "july" to 7, "juli" to 7, "jul" to 7,
    "august" to 8, "agustus" to 8, "aug" to 8, "agu" to 8,
    "september" to 9, "sep" to 9, "sept" to 9,
    "october" to 10, "oktober" to 10, "oct" to 10, "okt" to 10,
    "november" to 11, "nov" to 11,
    "december" to 12, "desember" to 12, "dec" to 12, "des" to 12
)

private val WEEKDAY_NAMES = mapOf(
    "sunday" to Calendar.SUNDAY, "minggu" to Calendar.SUNDAY, "sun" to Calendar.SUNDAY,
    "monday" to Calendar.MONDAY, "senin" to Calendar.MONDAY, "mon" to Calendar.MONDAY,
    "tuesday" to Calendar.TUESDAY, "selasa" to Calendar.TUESDAY, "tue" to Calendar.TUESDAY,
    "wednesday" to Calendar.WEDNESDAY, "rabu" to Calendar.WEDNESDAY, "wed" to Calendar.WEDNESDAY,
    "thursday" to Calendar.THURSDAY, "kamis" to Calendar.THURSDAY, "thu" to Calendar.THURSDAY,
    "friday" to Calendar.FRIDAY, "jumat" to Calendar.FRIDAY, "fri" to Calendar.FRIDAY,
    "saturday" to Calendar.SATURDAY, "sabtu" to Calendar.SATURDAY, "sat" to Calendar.SATURDAY
)

private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
private val WHITESPACE_REGEX = Regex("\\s+")

fun normalizeSearchText(text: String): String {
    val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    return decomposed.replace(DIACRITICS_REGEX, "")
        .replace(NON_ALNUM_REGEX, " ")
        .trim()
        .replace(WHITESPACE_REGEX, " ")
}

private fun startOfDay(calendar: Calendar): Calendar =
    (calendar.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

private fun relativeRange(phrase: String): Pair<Long, Long>? {
    val now = Calendar.getInstance()
    val today = startOfDay(now)
    fun range(from: Calendar, to: Calendar): Pair<Long, Long> =
        from.timeInMillis to to.timeInMillis
    fun shifted(base: Calendar, field: Int, amount: Int): Calendar =
        (base.clone() as Calendar).apply { add(field, amount) }
    return when (phrase) {
        "today", "hari ini" ->
            range(today, shifted(today, Calendar.DAY_OF_YEAR, 1))
        "yesterday", "kemarin" ->
            range(shifted(today, Calendar.DAY_OF_YEAR, -1), today)
        "this week", "minggu ini" -> {
            val start = shifted(today, Calendar.DAY_OF_YEAR, -((today.get(Calendar.DAY_OF_WEEK) + 5) % 7))
            range(start, shifted(start, Calendar.DAY_OF_YEAR, 7))
        }
        "last week", "minggu lalu", "minggu kemarin" -> {
            val start = shifted(today, Calendar.DAY_OF_YEAR, -((today.get(Calendar.DAY_OF_WEEK) + 5) % 7) - 7)
            range(start, shifted(start, Calendar.DAY_OF_YEAR, 7))
        }
        "this month", "bulan ini" -> {
            val start = (today.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
            range(start, shifted(start, Calendar.MONTH, 1))
        }
        "last month", "bulan lalu", "bulan kemarin" -> {
            val start = (today.clone() as Calendar).apply {
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, -1)
            }
            range(start, shifted(start, Calendar.MONTH, 1))
        }
        "this year", "tahun ini" -> {
            val start = (today.clone() as Calendar).apply {
                set(Calendar.DAY_OF_YEAR, 1)
            }
            range(start, shifted(start, Calendar.YEAR, 1))
        }
        "last year", "tahun lalu", "tahun kemarin" -> {
            val start = (today.clone() as Calendar).apply {
                set(Calendar.DAY_OF_YEAR, 1)
                add(Calendar.YEAR, -1)
            }
            range(start, shifted(start, Calendar.YEAR, 1))
        }
        else -> null
    }
}

fun parseSearchQuery(query: String): ParsedSearch {
    var rest = " " + normalizeSearchText(query) + " "
    if (rest.isBlank()) return ParsedSearch()
    var range: Pair<Long, Long>? = null
    val relativePhrases = listOf(
        "hari ini", "minggu ini", "minggu lalu", "minggu kemarin",
        "bulan ini", "bulan lalu", "bulan kemarin",
        "tahun ini", "tahun lalu", "tahun kemarin",
        "this week", "last week", "this month", "last month",
        "this year", "last year", "today", "yesterday", "kemarin"
    )
    for (phrase in relativePhrases) {
        if (rest.contains(" $phrase ")) {
            range = relativeRange(phrase)
            rest = rest.replace(" $phrase ", " ")
            break
        }
    }
    var year: Int? = null
    var month: Int? = null
    var day: Int? = null
    var weekday: Int? = null
    val isoDate = Regex("\\b(19\\d\\d|20\\d\\d) (\\d{1,2}) (\\d{1,2})\\b").find(rest)
    val slashDate = Regex("\\b(\\d{1,2}) (\\d{1,2}) (19\\d\\d|20\\d\\d)\\b").find(rest)
    when {
        isoDate != null -> {
            year = isoDate.groupValues[1].toInt()
            month = isoDate.groupValues[2].toInt().takeIf { it in 1..12 }
            day = isoDate.groupValues[3].toInt().takeIf { it in 1..31 }
            rest = rest.replace(isoDate.value, " ")
        }
        slashDate != null -> {
            day = slashDate.groupValues[1].toInt().takeIf { it in 1..31 }
            month = slashDate.groupValues[2].toInt().takeIf { it in 1..12 }
            year = slashDate.groupValues[3].toInt()
            rest = rest.replace(slashDate.value, " ")
        }
    }
    val rawTokens = rest.split(Regex("\\s+")).filter { it.isNotBlank() }
    val hasMonthToken = rawTokens.any { it in MONTH_NAMES }
    val tokens = mutableListOf<String>()
    for (token in rawTokens) {
        when {
            month == null && token in MONTH_NAMES -> month = MONTH_NAMES[token]
            weekday == null && token in WEEKDAY_NAMES -> weekday = WEEKDAY_NAMES[token]
            year == null && token.matches(Regex("(19|20)\\d\\d")) -> year = token.toInt()
            day == null && hasMonthToken && token.matches(Regex("\\d{1,2}")) &&
                token.toInt() in 1..31 -> day = token.toInt()
            else -> tokens += token
        }
    }
    return ParsedSearch(
        tokens = tokens,
        year = year,
        month = month,
        day = day,
        weekday = weekday,
        rangeStartMillis = range?.first,
        rangeEndMillis = range?.second,
        phrase = tokens.joinToString(" ")
    )
}

class SearchIndexEntry(
    val name: String,
    val album: String,
    val place: String,
    val ocr: String,
    val person: String = "",
    val info: String = ""
)

fun buildSearchIndexEntry(
    item: MediaItem,
    placeName: String?,
    ocrText: String?,
    personNames: String? = null,
    infoText: String? = null
): SearchIndexEntry {
    return SearchIndexEntry(
        name = normalizeSearchText(item.name),
        album = normalizeSearchText(item.album),
        place = placeName?.let { normalizeSearchText(it) }.orEmpty(),
        ocr = ocrText.orEmpty(),
        person = personNames?.let { normalizeSearchText(it) }.orEmpty(),
        info = infoText?.let { normalizeSearchText(it) }.orEmpty()
    )
}

fun searchScore(
    item: MediaItem,
    parsed: ParsedSearch,
    placeName: String?,
    ocrText: String?
): Int? {
    return searchScore(item, parsed, buildSearchIndexEntry(item, placeName, ocrText))
}

fun searchScore(
    item: MediaItem,
    parsed: ParsedSearch,
    entry: SearchIndexEntry?
): Int? {
    if (parsed.isEmpty) return 0
    var score = 0
    if (parsed.hasDate) {
        val millis = if (item.dateTakenMillis > 0) item.dateTakenMillis
        else item.timestampSeconds * 1000
        if (millis <= 0) return null
        if (parsed.rangeStartMillis != null && parsed.rangeEndMillis != null) {
            if (millis < parsed.rangeStartMillis || millis >= parsed.rangeEndMillis) return null
        }
        val calendar = Calendar.getInstance().apply { timeInMillis = millis }
        if (parsed.year != null && calendar.get(Calendar.YEAR) != parsed.year) return null
        if (parsed.month != null && calendar.get(Calendar.MONTH) + 1 != parsed.month) return null
        if (parsed.day != null && calendar.get(Calendar.DAY_OF_MONTH) != parsed.day) return null
        if (parsed.weekday != null && calendar.get(Calendar.DAY_OF_WEEK) != parsed.weekday) return null
        score += 20
    }
    if (parsed.tokens.isEmpty()) return score
    val name = entry?.name.orEmpty()
    val album = entry?.album.orEmpty()
    val place = entry?.place.orEmpty()
    val ocr = entry?.ocr.orEmpty()
    val person = entry?.person.orEmpty()
    val info = entry?.info.orEmpty()
    for (token in parsed.tokens) {
        var tokenScore = 0
        if (info.contains(token)) tokenScore = maxOf(tokenScore, 65)
        if (person.contains(token)) tokenScore = maxOf(tokenScore, 60)
        if (name.contains(token)) tokenScore = maxOf(tokenScore, 50)
        if (place.contains(token)) tokenScore = maxOf(tokenScore, 45)
        if (album.contains(token)) tokenScore = maxOf(tokenScore, 30)
        if (ocr.contains(token)) {
            val occurrences = ocr.split(token).size - 1
            tokenScore = maxOf(tokenScore, 25 + minOf(occurrences, 5) * 2)
        }
        if (tokenScore == 0) return null
        score += tokenScore
    }
    if (parsed.phrase.length > 2) {
        if (info.contains(parsed.phrase)) score += 40
        if (person.contains(parsed.phrase)) score += 35
        if (name.contains(parsed.phrase)) score += 30
        if (place.contains(parsed.phrase)) score += 25
        if (ocr.contains(parsed.phrase)) score += 20
    }
    return score
}
