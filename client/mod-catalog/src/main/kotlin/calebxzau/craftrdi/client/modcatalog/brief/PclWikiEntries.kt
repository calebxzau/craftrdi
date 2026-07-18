package calebxzau.craftrdi.client.modcatalog.brief

import java.nio.file.Files
import java.nio.file.Path

internal data class PclWikiPage(
    val mcmodId: Int,
    val popularity: Int,
    val aliases: List<PclWikiAlias>
)

internal data class PclWikiAlias(
    val curseForgeSlug: String?,
    val modrinthSlug: String?,
    val nameCn: String?
)

internal object PclWikiEntries {
    private const val FILE_NAME = "WikiEntries.txt"
    private const val ALIAS_SEPARATOR = '¨'
    private const val BASE86_DIGITS =
        "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz/+=!?@#\$%^&*()[]{}<>;:',"

    fun read(path: Path = Path.of(FILE_NAME)): List<PclWikiPage> =
        parseLines(Files.readAllLines(path, Charsets.UTF_8))

    fun parse(raw: String): List<PclWikiPage> = parseLines(raw.lineSequence().toList())

    private fun parseLines(lines: List<String>): List<PclWikiPage> {
        require(lines.size >= 2) { "WikiEntries.txt must contain data and popularity lines" }
        val dataLines = lines.dropLast(1)
        val popularities = parsePopularities(lines.last())
        require(popularities.size == dataLines.count { it.isNotEmpty() }) {
            "Popularity count does not match non-empty wiki entry line count"
        }

        var popularityIndex = 0
        return buildList {
            dataLines.forEachIndexed { index, line ->
                if (line.isEmpty()) return@forEachIndexed
                val popularity = popularities[popularityIndex++]
                add(
                    PclWikiPage(
                        mcmodId = index + 1,
                        popularity = popularity,
                        aliases = line.split(ALIAS_SEPARATOR).map(::parseAlias)
                    )
                )
            }
        }
    }

    private fun parsePopularities(encoded: String): List<Int> {
        require(encoded.length % 3 == 0) { "Popularity data length must be divisible by 3" }
        return encoded.chunked(3).map(::decodeBase86)
    }

    private fun decodeBase86(value: String): Int = value.fold(0) { result, char ->
        val digit = BASE86_DIGITS.indexOf(char)
        require(digit >= 0) { "Invalid Base86 character: $char" }
        result * 86 + digit
    }

    private fun parseAlias(raw: String): PclWikiAlias {
        val parts = raw.split('|')
        val slugToken = parts.first()
        val curseForgeSlug: String?
        val modrinthSlug: String?
        when {
            slugToken.startsWith('@') -> {
                curseForgeSlug = null
                modrinthSlug = slugToken.removePrefix("@").ifEmpty { null }
            }

            slugToken.endsWith('@') -> {
                curseForgeSlug = slugToken.dropLast(1).ifEmpty { null }
                modrinthSlug = curseForgeSlug
            }

            '@' in slugToken -> {
                val slugs = slugToken.split('@', limit = 2)
                curseForgeSlug = slugs[0].ifEmpty { null }
                modrinthSlug = slugs[1].ifEmpty { null }
            }

            else -> {
                curseForgeSlug = slugToken.ifEmpty { null }
                modrinthSlug = null
            }
        }
        require(curseForgeSlug != null || modrinthSlug != null) { "Wiki entry alias must contain a slug" }

        val nameCn = parts.last()
            .takeIf { parts.size >= 2 && it.isNotEmpty() }
            ?.let { name ->
                val displayName = (curseForgeSlug ?: modrinthSlug).orEmpty().slugToDisplayName()
                if ('*' in name) name.replace("*", " ($displayName)") else name
        }
        return PclWikiAlias(curseForgeSlug, modrinthSlug, nameCn)
    }
}
