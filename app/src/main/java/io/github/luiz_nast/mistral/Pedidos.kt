// Quem pediu o quê ao DNS, puro (sem Android), com testes em PedidosTest. Cada app tem o seu registro: o que um app em
// segundo plano pede (o YouTube Music, uma prévia do WhatsApp) não apaga o que o navegador da frente pediu.
package io.github.luiz_nast.mistral

import java.util.concurrent.ConcurrentHashMap

class Pedidos {
    /** O último pedido por uid e site; site null: outro site (nem regrado nem de apoio). */
    private val ultimos = ConcurrentHashMap<Pair<Int, Site?>, Long>()

    /** O [uid] pediu o [site] em [agora]. Os do sistema e o desconhecido ([PRIMEIRO_UID_DE_APP]) são um só, e só com site regrado. */
    fun anotar(uid: Int, site: Site?, agora: Long) {
        val dono = if (uid >= PRIMEIRO_UID_DE_APP) uid else SEM_DONO
        if (dono != SEM_DONO || site != null) ultimos[dono to site] = agora
    }

    /**
     * O que [siteEmUso] pergunta do app da frente ([uid]): o último pedido de cada site (dele ou sem dono) e o de outro
     * site (só dele). Um pedido depois de [agora] (o relógio foi atrasado) não esconde os de verdade.
     */
    fun de(uid: Int?, agora: Long): Pair<Map<Site, Long>, Long?> {
        val dono = uid ?: SEM_DONO
        fun ultimo(quem: Int, site: Site?) = ultimos[quem to site]?.takeIf { it <= agora }
        val dosSites = Site.entries.mapNotNull { site ->
            listOfNotNull(ultimo(dono, site), ultimo(SEM_DONO, site)).maxOrNull()?.let { site to it }
        }.toMap()
        return dosSites to ultimo(dono, null)
    }

    fun esquecer() = ultimos.clear()

    private companion object {
        /** Os uids abaixo disto são do sistema (o do DNS do Android, por exemplo): quem pediu de verdade não dá pra saber. */
        const val PRIMEIRO_UID_DE_APP = 10_000
        const val SEM_DONO = -1
    }
}
