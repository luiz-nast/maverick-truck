package io.github.luiz_nast.mistral

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PedidosTest {
    private val pedidos = Pedidos()
    private val chrome = 10_150
    private val outroApp = 10_999
    private val agora = 5_000_000L

    /** O site em uso com o Chrome na frente desde [desde], como o escudo pergunta a cada tique. */
    private fun emUso(quando: Long = agora, desde: Long = 0L): Site? {
        val (dosSites, deOutro) = pedidos.de(chrome, quando)
        return siteEmUso("com.android.chrome", chrome, setOf("com.android.chrome"), dosSites, quando, desde, deOutro)
    }

    @Test
    fun outroAppPedindoOSiteNaoApagaOPedidoDoNavegador() {
        pedidos.anotar(chrome, Site.YOUTUBE, agora - 60_000)
        pedidos.anotar(outroApp, Site.YOUTUBE, agora - 1_000)
        assertEquals(Site.YOUTUBE, emUso())
        // E o pedido do outro app sozinho não conta como uso do navegador
        pedidos.esquecer()
        pedidos.anotar(outroApp, Site.YOUTUBE, agora - 1_000)
        assertNull(emUso())
    }

    @Test
    fun outroAppPedindoOutroNomeNaoEscondeQueONavegadorSaiu() {
        pedidos.anotar(chrome, Site.YOUTUBE, agora - 60_000)
        pedidos.anotar(outroApp, null, agora - 50_000)
        assertEquals(Site.YOUTUBE, emUso())
        pedidos.anotar(chrome, null, agora - 40_000)
        pedidos.anotar(outroApp, null, agora - 1_000)
        assertNull(emUso())
    }

    @Test
    fun usarONavegadorPraOutraCoisaSoltaNaHora() {
        pedidos.anotar(chrome, Site.YOUTUBE, agora - 3_000)
        pedidos.anotar(-1, Site.INSTAGRAM, agora - 3_000)
        pedidos.esquecer()
        assertNull(emUso(agora + 1_000))
        pedidos.anotar(chrome, Site.YOUTUBE, agora + 2_000)
        assertEquals(Site.YOUTUBE, emUso(agora + 3_000))
    }

    @Test
    fun pedidoSemDonoContaParaQualquerNavegador() {
        for (uid in listOf(-1, 1051)) {
            pedidos.esquecer()
            pedidos.anotar(uid, Site.INSTAGRAM, agora - 60_000)
            // Outro nome sem dono pode ser de qualquer app: não tira o navegador do site
            pedidos.anotar(uid, null, agora - 1_000)
            assertEquals(Site.INSTAGRAM, emUso())
        }
        // Sem o uid do navegador, só os sem dono contam
        pedidos.anotar(chrome, Site.YOUTUBE, agora)
        assertEquals(setOf(Site.INSTAGRAM), pedidos.de(null, agora).first.keys)
    }

    @Test
    fun asBordasDoTempo() {
        pedidos.anotar(chrome, Site.YOUTUBE, agora - SITE_RECENTE_MS)
        assertEquals(Site.YOUTUBE, emUso(desde = agora))
        assertNull(emUso(quando = agora + 1, desde = agora))
        // Pedido no instante em que o navegador veio pra frente: continua em uso
        assertEquals(Site.YOUTUBE, emUso(quando = agora + 60_000, desde = agora - SITE_RECENTE_MS))
        pedidos.anotar(chrome, Site.YOUTUBE, agora + 1)
        assertNull(emUso())
    }

    @Test
    fun relogioAtrasadoNaoEscondeOPedidoNovo() {
        pedidos.anotar(-1, Site.YOUTUBE, agora + 3_600_000)
        pedidos.anotar(chrome, null, agora + 3_600_000)
        pedidos.anotar(chrome, Site.YOUTUBE, agora - 60_000)
        assertEquals(Site.YOUTUBE, emUso())
    }
}
