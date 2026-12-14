package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder

data class SearchResult(
    val file: ContentHolder,
    val matchType: MatchType,
    /** Every matching line of a content match (at most [MAX_CONTENT_MATCHES]). */
    val matches: List<ContentMatch> = emptyList(),
    /** All matches found, which can exceed [matches] when capped. */
    val matchCount: Int = matches.size
) {
    enum class MatchType {
        FILENAME, EXTENSION, CONTENT
    }

    /** [location] is a 1-based line number, or a page number when [isPage]; null shows no label. */
    data class ContentMatch(val text: String, val location: Int? = null, val isPage: Boolean = false)
}

// Keeps a "." regex over a huge log from holding millions of lines in memory.
const val MAX_CONTENT_MATCHES = 500

/**
 * Matching lines of extracted document [text]. PDF text has a form feed between pages, so for a PDF
 * ([byPage]) matches are labelled with their page; otherwise with their line.
 */
fun findContentMatches(
    text: String,
    byPage: Boolean,
    firstPage: Int = 1,
    matches: (String) -> Boolean
): Pair<List<SearchResult.ContentMatch>, Int> {
    val found = ArrayList<SearchResult.ContentMatch>()
    var count = 0
    var lineNumber = 0
    text.split('\u000C').forEachIndexed { pageIndex, page ->
        for (line in page.lineSequence()) {
            lineNumber++
            if (!matches(line)) continue
            count++
            if (found.size < MAX_CONTENT_MATCHES) {
                found += SearchResult.ContentMatch(
                    text = line.trim().take(100),
                    location = if (byPage) firstPage + pageIndex else lineNumber,
                    isPage = byPage
                )
            }
        }
    }
    return found to count
}
