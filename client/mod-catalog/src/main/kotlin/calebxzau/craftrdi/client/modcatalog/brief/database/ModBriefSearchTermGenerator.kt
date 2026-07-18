package calebxzau.craftrdi.client.modcatalog.brief.database

import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import com.aeb.pinyin.api.NonZhFormatOption
import com.aeb.pinyin.api.PinyinFormatOptions
import com.aeb.pinyin.api.PinyinPro4J
import com.aeb.pinyin.api.PinyinToneMode
import com.aeb.pinyin.api.SegmentationOptions
import com.aeb.pinyin.api.StandardDictionary

internal class ModBriefSearchTermGenerator {
    private val context = PinyinPro4J.createNewContext(StandardDictionary.COMPLETE)
    private val segmentationOptions = SegmentationOptions()
    private val formatOptions = PinyinFormatOptions()
        .setSegmentSeparator(" ")
        .setSyllableSeparator(" ")
        .setToneMode(PinyinToneMode.NONE_ASCII)
        .setNonZhOption(NonZhFormatOption.KEEP)

    fun generate(brief: ModBrief, manualAliases: List<String>): Map<String, Int> = buildMap {
        addTerm(brief.name, NAME_WEIGHT)
        brief.nameCn?.let { addChineseName(it, NAME_WEIGHT) }
        brief.projects.forEach { project ->
            project.curseForgeSlug?.let { addTerm(it, SLUG_WEIGHT) }
            project.modrinthSlug?.let { addTerm(it, SLUG_WEIGHT) }
            project.nameCnOverride?.let { addChineseName(it, PROJECT_NAME_WEIGHT) }
        }
        manualAliases.forEach { addTerm(it, MANUAL_ALIAS_WEIGHT) }
    }

    private fun MutableMap<String, Int>.addChineseName(value: String, nameWeight: Int) {
        val cleanedName = removeLatinParentheticalSegments(value)
        addTerm(cleanedName, nameWeight)

        val pinyinSource = buildString(cleanedName.length) {
            cleanedName.codePoints().forEach { codePoint ->
                if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN ||
                    Character.isDigit(codePoint)
                ) {
                    appendCodePoint(codePoint)
                }
            }
        }
        if (pinyinSource.codePoints().noneMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }) {
            return
        }

        val syllables = PinyinPro4J.convertToPinyin(
            pinyinSource,
            segmentationOptions,
            formatOptions,
            context
        ).split(Regex("\\s+"))
            .filter(String::isNotBlank)
        addTerm(syllables.joinToString(""), FULL_PINYIN_WEIGHT)
        addTerm(
            syllables.joinToString("") { syllable ->
                if (syllable.all { it.isDigit() }) syllable else syllable.first().toString()
            },
            PINYIN_INITIALS_WEIGHT
        )
    }

    private fun MutableMap<String, Int>.addTerm(value: String, weight: Int) {
        val normalized = normalizeModBriefSearchTerm(value)
        if (normalized.isEmpty()) return
        val previous = this[normalized]
        if (previous == null || weight > previous) this[normalized] = weight
    }

    private companion object {
        const val SLUG_WEIGHT = 100
        const val NAME_WEIGHT = 90
        const val MANUAL_ALIAS_WEIGHT = 85
        const val PROJECT_NAME_WEIGHT = 80
        const val FULL_PINYIN_WEIGHT = 70
        const val PINYIN_INITIALS_WEIGHT = 60
    }
}
