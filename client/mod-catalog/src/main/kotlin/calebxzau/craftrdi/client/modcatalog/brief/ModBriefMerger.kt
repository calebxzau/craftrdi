package calebxzau.craftrdi.client.modcatalog.brief

internal object ModBriefMerger {
    fun merge(
        pclPages: List<PclWikiPage>,
        mcmodItems: List<McmodBriefInfo>
    ): List<ModBrief> {
        val pclById = pclPages.associateBy(PclWikiPage::mcmodId)
        val mcmodById = mcmodItems.groupBy(McmodBriefInfo::mcmodId)
        return pclById.keys.sorted().map { mcmodId ->
            merge(mcmodId, pclById.getValue(mcmodId), mcmodById[mcmodId].orEmpty())
        }
    }

    private fun merge(
        mcmodId: Int,
        pclPage: PclWikiPage,
        mcmodItems: List<McmodBriefInfo>
    ): ModBrief {
        val nameCn = mcmodItems.firstNotNullOfOrNull { it.nameCn.normalized() }
            ?: pclPage.aliases.firstNotNullOfOrNull { it.nameCn.normalized() }
        val projects = pclPage.aliases
            .map { alias ->
                val curseForgeSlug = alias.curseForgeSlug.normalized()
                val modrinthSlug = alias.modrinthSlug.normalized()
                val projectNameCn = alias.nameCn.normalized()
                ModBriefProject(
                    curseForgeSlug = curseForgeSlug,
                    modrinthSlug = modrinthSlug,
                    nameCnOverride = projectNameCn?.takeUnless { it == nameCn }
                )
            }
            .distinctBy { project ->
                project.curseForgeSlug?.lowercase() to project.modrinthSlug?.lowercase()
            }
        val name = mcmodItems.asSequence()
            .map { it.name.trim() }
            .firstOrNull { it.isNotEmpty() && it != "class-$mcmodId" }
            ?: projects.firstNotNullOfOrNull { project ->
                (project.curseForgeSlug ?: project.modrinthSlug)?.slugToDisplayName()
            }
            ?: "class-$mcmodId"

        return ModBrief(
            mcmodId = mcmodId,
            popularity = pclPage.popularity,
            name = name,
            nameCn = nameCn,
            intro = mcmodItems.firstNotNullOfOrNull { it.intro.normalized() },
            logoUrl = mcmodItems.firstNotNullOfOrNull { it.logoUrl.normalized() },
            projects = projects
        )
    }

    private fun String?.normalized(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
