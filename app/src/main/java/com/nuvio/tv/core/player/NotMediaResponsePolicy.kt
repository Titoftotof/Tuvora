package com.nuvio.tv.core.player

/**
 * Whether a VOD server's answer is definitely not media, from two closed classes: the `Content-Type`
 * ([contentTypeClass]) and the shape of the first bytes ([bodyClass]).
 *
 * 12-18 (in-app reports, TV 1.30.4): a movie sat in "buffering before first frame" for ~50 s while the report already
 * said `content_type_class=html body_class=empty` — a dead debrid / add-on link answering with a web page. Such an
 * answer ends the load as Failed at once instead.
 *
 * Media bytes always win over a label: a server that sends a video as `text/html` or `application/octet-stream`
 * still plays. Only text-shaped (or empty) bodies under an HTML label, and HTML / JSON bodies under any label, count.
 * Playlists (`#EXTM3U`) and DASH / subtitle text under a non-HTML label are left to the engine. Twin of NuvioMobile's
 * `NotMediaResponsePolicy`.
 *
 * 12-19 (in-app report, Fire TV 1.30.5): an `.mkv` link answered `body_class=xml` under a non-HTML label — a storage
 * or debrid error document (`<Error><Code>AccessDenied…`) — and buffered 25 s. An XML body now counts as not media
 * unless its root element is one a player reads ([MEDIA_XML_ROOTS]: DASH, TTML, SMIL), or the root is not in the
 * peeked bytes at all (then the engine decides).
 */
object NotMediaResponsePolicy {
    /** Number of initial response bytes peeked to classify the body shape. */
    const val HEAD_BYTES = 64L

    /** First bytes that are, or may be, media: a container's magic, a playlist, or bytes that are not text. */
    private val MEDIA_BODIES = setOf("mp4", "mkv", "ts", "hls", "binary")

    /** Bodies that are a page or an API answer whatever the label says. */
    private val PAGE_BODIES = setOf("html", "json")

    /** XML roots a player can read: a DASH manifest, a TTML subtitle, a SMIL playlist (local names, lower case). */
    private val MEDIA_XML_ROOTS = setOf("mpd", "tt", "smil")

    private val MP4_BOXES = setOf("ftyp", "moov", "mdat", "free", "skip", "wide", "styp", "moof")

    /**
     * The first bytes of a response reduced to a closed class: a video container by its magic bytes, or the shape of a
     * text answer (an HTML error page, a JSON refusal, an XML document, a playlist).
     */
    fun bodyClass(head: ByteArray): String {
        if (head.isEmpty()) return "empty"
        if (head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()) {
            return "mkv"
        }
        if (head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) in MP4_BOXES) return "mp4"
        if (head[0] == 0x47.toByte()) return "ts"
        val text = String(head, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
        return when {
            text.isEmpty() -> "empty"
            text.startsWith("#extm3u") -> "hls"
            text.startsWith("<?xml") || text.startsWith("<mpd") -> "xml"
            text.startsWith("<") -> "html"
            text.startsWith("{") || text.startsWith("[") -> "json"
            head.all { it in 0x20..0x7E || it == 0x09.toByte() || it == 0x0A.toByte() || it == 0x0D.toByte() } -> "text"
            else -> "binary"
        }
    }

    /** `content_type_class` from a response Content-Type header value; null when there is none. */
    fun contentTypeClass(mime: String?): String? {
        val m = mime?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            "mpegurl" in m -> "hls"
            "mp2t" in m -> "mp2t"
            "octet-stream" in m -> "octet"
            "html" in m -> "html"
            m.startsWith("text/") -> "text"
            m.startsWith("video/") -> "video"
            else -> "other"
        }
    }

    /**
     * The local name of the first element in [head] (lower case, namespace prefix dropped), skipping the XML
     * declaration, processing instructions, comments and a DOCTYPE; null when [head] holds no complete element name.
     */
    fun xmlRootOf(head: ByteArray): String? {
        val text = head.toString(Charsets.UTF_8)
        var i = 0
        while (true) {
            val lt = text.indexOf('<', i)
            if (lt < 0 || lt + 1 >= text.length) return null
            when {
                text.startsWith("<?", lt) -> i = text.indexOf("?>", lt).takeIf { it >= 0 }?.plus(2) ?: return null
                text.startsWith("<!--", lt) -> i = text.indexOf("-->", lt).takeIf { it >= 0 }?.plus(3) ?: return null
                text.startsWith("<!", lt) -> i = text.indexOf('>', lt).takeIf { it >= 0 }?.plus(1) ?: return null
                else -> {
                    val end = (lt + 1 until text.length).firstOrNull { text[it].isWhitespace() || text[it] == '>' || text[it] == '/' }
                        ?: return null
                    val name = text.substring(lt + 1, end).substringAfterLast(':').lowercase()
                    return name.takeIf { it.isNotEmpty() }
                }
            }
        }
    }

    /** [xmlRoot] is [xmlRootOf] the same head; it only matters when [bodyClass] is `xml`. */
    fun isDefinitelyNotMedia(contentTypeClass: String?, bodyClass: String, xmlRoot: String? = null): Boolean = when {
        bodyClass in MEDIA_BODIES -> false
        bodyClass in PAGE_BODIES -> true
        contentTypeClass == "html" -> true
        bodyClass == "xml" -> xmlRoot != null && xmlRoot !in MEDIA_XML_ROOTS
        else -> false
    }

    /** How the error screen words a not-media answer. */
    enum class Wording { WEB_PAGE, ERROR_MESSAGE }

    /**
     * 12-19 (sim pass): an XML storage/debrid error document was worded "sent a web page". XML and JSON bodies are an
     * error or API answer; everything else (HTML, empty, plain text) reads as a web page. Twin of NuvioMobile's.
     */
    fun wordingFor(bodyClass: String): Wording =
        if (bodyClass == "xml" || bodyClass == "json") Wording.ERROR_MESSAGE else Wording.WEB_PAGE
}
