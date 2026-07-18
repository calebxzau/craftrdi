package calebxzau.craftrdi.client.modcatalog.brief.database

import java.text.Normalizer
import java.util.Locale

private val latinParentheticalSegment = Regex("""\s*[（(][^()（）]*\p{IsLatin}[^()（）]*[）)]""")
private val umlautU = setOf('ü', 'ǖ', 'ǘ', 'ǚ', 'ǜ')

internal fun normalizeModBriefQuery(value: String): String =
    normalizeModBriefSearchTerm(removeLatinParentheticalSegments(value))

internal fun normalizeModBriefSearchTerm(value: String): String {
    val asciiUmlaut = buildString(value.length) {
        value.lowercase(Locale.ROOT).forEach { char ->
            append(if (char in umlautU) 'v' else char)
        }
    }
    val normalized = Normalizer.normalize(asciiUmlaut, Normalizer.Form.NFKD)
    return buildString(normalized.length) {
        normalized.codePoints().forEach { codePoint ->
            if (Character.isLetterOrDigit(codePoint)) appendCodePoint(codePoint)
        }
    }
}

internal fun removeLatinParentheticalSegments(value: String): String {
    if (value.codePoints().noneMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }) {
        return value
    }
    return latinParentheticalSegment.replace(value, "").trim()
}
