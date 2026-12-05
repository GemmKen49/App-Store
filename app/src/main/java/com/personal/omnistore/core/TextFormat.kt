package com.personal.omnistore.core

import java.net.URI

/** Turns the HTML or Markdown that sources provide into plain readable text, without embeds. */
object TextFormat {
    data class Link(val start: Int, val end: Int, val url: String)

    private val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val autoLink = Regex("<(https?://[^>\\s]+)>")
    private val anchor = Regex(
        "<a\\s[^>]*?href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val lineBreak = Regex("<br\\s*/?>|</(p|div|li|h[1-6]|tr|ul|ol)>", RegexOption.IGNORE_CASE)
    private val listItem = Regex("<li[^>]*>", RegexOption.IGNORE_CASE)
    private val tag = Regex("</?[A-Za-z][^<>]*>")
    private val linkedImage = Regex("\\[!\\[[^\\]]*\\]\\([^)]*\\)\\]\\([^)]*\\)")
    private val image = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
    private val markdownLink = Regex("\\[([^\\]]*)\\]\\(\\s*([^)\\s]+)[^)]*\\)")
    private val heading = Regex("(?m)^\\s{0,3}#{1,6}\\s+")
    private val bullet = Regex("(?m)^(\\s*)[-*+]\\s+")
    private val bold = Regex("\\*\\*([^*\\n]+)\\*\\*|__([^_\\n]+)__")
    private val fence = Regex("(?m)^\\s*```.*$")
    private val blankLines = Regex("\n{3,}")
    private val url = Regex("https?://[^\\s<>\"]+")

    private fun labelled(label: String, target: String): String {
        val text = label.trim()
        return when {
            !target.startsWith("http") -> text
            text.isEmpty() || text == target -> target
            else -> "$text ($target)"
        }
    }

    private const val MAX_LENGTH = 30_000

    /** Cuts very long text, which would make a page slow to draw. */
    fun shorten(text: String): String =
        if (text.length <= MAX_LENGTH) text else text.take(MAX_LENGTH).trimEnd() + "\n\n… (shortened)"

    fun plain(source: String): String {
        var text = source.replace("\r\n", "\n")
        text = comment.replace(text, "")
        text = autoLink.replace(text) { it.groupValues[1] }
        text = linkedImage.replace(text, "")
        text = image.replace(text, "")
        text = anchor.replace(text) { labelled(tag.replace(it.groupValues[2], ""), it.groupValues[1]) }
        text = listItem.replace(text, "• ")
        text = lineBreak.replace(text, "\n")
        text = tag.replace(text, "")
        text = markdownLink.replace(text) { labelled(it.groupValues[1], it.groupValues[2]) }
        text = fence.replace(text, "")
        text = heading.replace(text, "")
        text = bullet.replace(text) { it.groupValues[1] + "• " }
        text = bold.replace(text) { it.groupValues[1] + it.groupValues[2] }
        text = text.replace("`", "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        return blankLines.replace(text, "\n\n").trim()
    }

    /** Web addresses in [text], leaving out trailing punctuation. */
    fun links(text: String): List<Link> = url.findAll(text).map { match ->
        var value = match.value
        while (value.isNotEmpty()) {
            val last = value.last()
            val unmatched = last == ')' && value.count { it == ')' } > value.count { it == '(' }
            if (last !in ".,;:!?'*]" && !unmatched) break
            value = value.dropLast(1)
        }
        Link(match.range.first, match.range.first + value.length, value)
    }.toList()

    private val markdownImage = Regex("!\\[[^\\]]*\\]\\(\\s*<?([^)\\s>]+)")
    private val htmlImage = Regex("<img\\s[^>]*?src\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val badge = Regex("shields\\.io|badge|\\.svg|get[-_]?it[-_]?on|buymeacoffee|ko-fi|liberapay|paypal", RegexOption.IGNORE_CASE)

    /** Pictures referenced by a README, skipping badges and donation buttons. */
    fun readmeImages(readme: String, baseUrl: String, limit: Int = 12): List<String> {
        val base = URI(baseUrl)
        return (markdownImage.findAll(readme) + htmlImage.findAll(readme))
            .sortedBy { it.range.first }
            .map { it.groupValues[1] }
            .mapNotNull { runCatching { base.resolve(it).toString() }.getOrNull() }
            .filter { it.startsWith("https://") && !badge.containsMatchIn(it) }
            .map {
                if (it.startsWith("https://github.com/") && "/blob/" in it) {
                    it.replaceFirst("https://github.com/", "https://raw.githubusercontent.com/")
                        .replaceFirst("/blob/", "/")
                } else {
                    it
                }
            }
            .distinct()
            .take(limit)
            .toList()
    }
}
