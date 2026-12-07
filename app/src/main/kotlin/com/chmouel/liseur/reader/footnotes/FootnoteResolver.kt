package com.chmouel.liseur.reader.footnotes

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist

/**
 * Lifting a note out of the page it was banished to.
 *
 * Readium recognises one spelling of a footnote, `epub:type="noteref"`, and
 * hands its content back before the tap is even forwarded. That covers books
 * made carefully — Standard Ebooks, most EPUB3 — and misses everything else:
 * a converted EPUB2 whose markers are plain anchors, a book that uses the
 * ARIA vocabulary and not the EPUB one, an `<aside>` sitting quietly at the
 * foot of the chapter.
 *
 * So the target is judged by what it *is* rather than by how it was linked
 * to. Three ways of saying "this is a note" are accepted, because between
 * them they cover every book worth opening:
 *
 *  - `epub:type` naming a note of any kind;
 *  - the ARIA `doc-footnote` / `doc-endnote` role;
 *  - an `<aside>`, which is what the EPUB spec itself suggests notes be.
 *
 * Everything else is a cross-reference, not a note, and the reader asked to
 * go there. That distinction is the whole point of this file: guessing wrong
 * in one direction pops up a chapter, and in the other throws the reader out
 * of the page for a single line of Latin.
 */
object FootnoteResolver {

    /**
     * The note identified by [fragment] in [html], or null if there is none.
     *
     * The returned HTML is sanitised the same way Readium sanitises its own,
     * so both paths hand the same shape of thing to the card and neither can
     * carry a script into it.
     *
     * [fragment] is tried as it arrived and then percent-decoded, because the
     * two halves of this vocabulary have to name the same element: the
     * injected layout pass hides notes by `decodeURIComponent(id)` and the
     * reveal script looks them up the same way, while the fragment handed in
     * here is a URL's, which keeps its escapes. A book whose note ids are not
     * plain ASCII — `id="注 1"` linked as `notes.xhtml#%E6%B3%A8%201`, which
     * is ordinary in a CJK edition — would otherwise be hidden by the pass
     * and never found here, so the tap would fall through to a chapter jump
     * and throw the reader out of the page for one line of gloss.
     */
    fun noteAt(html: String, fragment: String): String? {
        val document = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        val element = document.getElementById(fragment)
            ?: percentDecoded(fragment)?.let { document.getElementById(it) }
            ?: return null
        if (!isNote(element)) return null

        // A list item is the usual home of an endnote, and the number in
        // front of it is drawn by the list, not stored in the note, so its
        // inner HTML loses nothing.
        val content = element.html()
        if (content.isBlank()) return null
        return Jsoup.clean(content, Safelist.relaxed()).takeIf { it.isNotBlank() }
    }

    /**
     * [value] with its percent escapes resolved, or null when it has none.
     *
     * Written out rather than handed to `URLDecoder`, which is a *form*
     * decoder and turns `+` into a space — an id may legitimately contain a
     * plus, and rewriting it would look up an element that is not there.
     */
    private fun percentDecoded(value: String): String? {
        if (!value.contains('%')) return null
        val bytes = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%') {
                if (i + 3 > value.length) return null
                val byte = value.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
                bytes.write(byte)
                i += 3
            } else {
                bytes.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    /**
     * Whether [element] is a note rather than somewhere the reader asked to go.
     *
     * The vocabulary itself lives in [NoteVocabulary], because the stylesheet
     * injected into the page has to reach the same verdict about the same
     * element; see there for why.
     */
    private fun isNote(element: Element): Boolean {
        // Jsoup lowercases attribute names but keeps the namespace prefix, so
        // the EPUB attribute survives as `epub:type`. `type` alone is the
        // shape it takes once a sanitiser has flattened the namespace.
        val epubType = element.attr("epub:type").ifEmpty { element.attr("type") }
        return NoteVocabulary.isNote(
            epubType = epubType,
            role = element.attr("role"),
            tagName = element.normalName(),
        )
    }
}
