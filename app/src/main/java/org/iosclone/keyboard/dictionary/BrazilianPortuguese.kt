package org.iosclone.keyboard.dictionary

/** Keep recognition, suggestions and permission to rewrite text separate. */
internal object BrazilianPortuguese {
    private val chat = """
        vc vcs cê ce ces cês pq pqp pqe q qdo qnd qnt qt oq qq ql qts tb tbm tmb tds td tdo tda
        blz vlw flw obg obgd obgda tmj vdd plmdds pf pfv pfvr sqn slk nss mds aff fds bjs bj bjo
        dps dnv dms msm smp hj agr amanhaa hjj hr hrs mt mto mta mtos mtas n nn ss sim naoo nd
        nha sla sei lá kd tamo bora vamo partiu vms mano mana man véi vei véio tio parça parca
        bagulho bagui trampo rolê role tchau opa oi oiê oie eai eae uai pô po né ne tá ta tô to tava
        tou tão tao tavam tamo pra pro pras pros ctz cmg cntg ngm alguemmm zap whats insta pix app apps
        print prints link login online offline wifi bluetooth backup upload download bug bugs bugado bugou
        motorola android iphone ipad ios mac pc usb gmail github chatgpt story stories reels ig feed
        foda fodase porra caralho crl krl sfd vsf pqp pprt pdp fdps fdp pdc brb msg msgs foto fotos
    """.trim().split(Regex("\\s+")).toSet()
    private val laughter = Regex("(?:rs|ha|he|hu|kk|ks|as|js|hs){2,}")
    private val emphatic = Regex("(.)\\1\\1")
    // Valid words whose accented homograph has a different meaning.
    private val ambiguous = setOf("esta", "estas", "tem", "vem", "por", "para", "pais", "avo",
        "ai", "so", "da", "das", "nos", "mas", "pode", "sao", "numero", "publico", "secretaria",
        "sabia", "seria", "duvida", "e", "a", "fora", "agua", "ate", "pratica")
    private val accents = mapOf(
        "nao" to "não", "voce" to "você", "voces" to "vocês", "tambem" to "também",
        "amanha" to "amanhã", "ninguem" to "ninguém", "alguem" to "alguém",
        "entao" to "então", "ja" to "já", "possivel" to "possível", "facil" to "fácil",
        "dificil" to "difícil", "notificacao" to "notificação", "notificacoes" to "notificações"
    )

    fun conversational(word: String) = word in chat || laughter.matches(word) || emphatic.containsMatchIn(word)

    fun protect(raw: String, lower: String): Boolean =
        conversational(lower) || lower in ambiguous ||
            raw.drop(1).any(Char::isUpperCase) || raw.any { !it.isLetter() }

    fun clearFix(lower: String) = accents[lower]

    /** Short abbreviations, two-word splits and distant guesses are suggestions only. */
    fun confident(raw: String, candidate: SymSpellLexicon.Suggestion?, gap: Double, lead: Double): Boolean {
        if (candidate == null || raw.length < 5 || raw.first().isUpperCase()) return false
        if (candidate.distance != 1 || candidate.term.length < 4 || candidate.count < 1000) return false
        if (raw.first() != candidate.term.first() || conversational(candidate.term)) return false
        return gap >= 2.0 && lead >= 1.5
    }
}
