package com.sokoul.pc.live

import com.sokoul.pc.playback.sources.IptvLanguage

/**
 * The provider's groups of the viewer's language first: with hundreds of groups ("AR| …", "DE| …", "FR| …"), the
 * French ones sat at the bottom of the column. Stable: inside each part the order (the provider's, or the one the owner
 * saved) is kept. Pure and tested.
 */
object GroupOrder {
    private val words = mapOf(
        "FR" to Regex("""(?i)\b(fr|vf|france|french|français|francais)\b"""),
        "EN" to Regex("""(?i)\b(en|uk|us|usa|english|anglais)\b"""),
        "DE" to Regex("""(?i)\b(de|ger|germany|deutsch|allemand)\b"""),
        "ES" to Regex("""(?i)\b(es|spain|españa|espagne|spanish)\b"""),
        "IT" to Regex("""(?i)\b(it|ita|italia|italy|italien)\b"""),
        "PT" to Regex("""(?i)\b(pt|br|portugal|brasil|brazil)\b"""),
        "NL" to Regex("""(?i)\b(nl|nederland|dutch)\b"""),
        "AR" to Regex("""(?i)\b(ar|arab|arabic|arabe)\b"""),
        "TR" to Regex("""(?i)\b(tr|turk|turkey|türkiye)\b"""),
    )

    /** The language a group's name stands for: its country prefix ("FR|"), else a word ("France", "VF"). */
    fun languageOf(name: String): String? = IptvLanguage.fromPrefix(name)
        ?: words.entries.firstOrNull { it.value.containsMatchIn(name) }?.key

    /** [groups] with those of [language] (an ISO code, "fr") first, the rest after, each part in its order. */
    fun <T> languageFirst(groups: List<T>, language: String, name: (T) -> String): List<T> {
        val wanted = language.take(2).uppercase()
        val (mine, others) = groups.partition { languageOf(name(it)) == wanted }
        return mine + others
    }
}
