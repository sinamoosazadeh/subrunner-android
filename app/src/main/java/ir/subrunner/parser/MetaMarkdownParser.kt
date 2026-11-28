package ir.subrunner.parser

/**
 * Extracts candidate URLs from a Meta-source document (raw Markdown README).
 *
 * Only Markdown link targets and fenced code blocks are considered, per Section 5.4:
 * rendered GitHub HTML is never scraped and free-form prose is not trusted.
 */
object MetaMarkdownParser {

    data class Extracted(
        val urls: List<String>,
        val ignoredOutsideBlocks: Int,
    )

    private val LINK_REGEX = Regex("\\]\\(\\s*<?([^)\\s>]+)>?\\s*\\)")
    private val BARE_URL_REGEX = Regex("https?://[^\\s\"'<>)\\]`]+")

    fun extract(markdown: String, maxUrls: Int = 500): Extracted {
        val urls = LinkedHashSet<String>()
        var ignored = 0
        var inFence = false
        var fenceLanguage = ""
        for (rawLine in markdown.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("```")) {
                if (!inFence) {
                    inFence = true
                    fenceLanguage = line.removePrefix("```").trim().lowercase()
                } else {
                    inFence = false
                    fenceLanguage = ""
                }
                continue
            }
            if (inFence) {
                // Inside fences: accept raw URLs (subscription blocks are commonly plain lists).
                for (match in BARE_URL_REGEX.findAll(line)) {
                    if (urls.size >= maxUrls) break
                    urls += match.value.trimEnd('.', ',', ';', ':')
                }
                continue
            }
            for (match in LINK_REGEX.findAll(line)) {
                if (urls.size >= maxUrls) break
                val target = match.groupValues[1].trim()
                if (target.startsWith("http://") || target.startsWith("https://")) {
                    urls += target
                } else {
                    ignored++
                }
            }
        }
        return Extracted(urls.toList(), ignored)
    }

    /** Human readable hint about where a Meta-source keeps its lists. */
    fun describe(markdown: String): String {
        val fences = markdown.lineSequence().count { it.trimStart().startsWith("```") } / 2
        return "fenced_blocks=$fences"
    }
}
