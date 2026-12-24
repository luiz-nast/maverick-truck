package io.github.luiz_nast.mistral

import org.junit.Assert.assertEquals
import org.junit.Test

/** O que o cartão da tela diz em cada estado: desligado, livre, bloqueado e na manhã do Tourbillon. */
class CadeadoTest {
    private val agora = 50_000_000L
    private val livre = Rodada(usadoMs = 150_000L)
    private val bloqueada = Rodada(LIVRE_MS, agora + 10 * 60_000L)

    @Test
    fun desligado() {
        val off = Quatro(Apagado, 0f, "off", "Shield off")
        assertEquals(off, cadeado(bloqueada, agora, false, null))
        // A etapa da manhã que sobrou na memória não aparece com o escudo desligado
        assertEquals(off, cadeado(livre, agora, false, Etapa.CAMINHADA))
    }

    @Test
    fun livreMostraOTempoUsado() {
        assertEquals(Quatro(Corpo, 0f, "0:00", "Free · 0:00 of 7:00 used · 7:00 left"), cadeado(Rodada(), agora, true, null))
        assertEquals(
            Quatro(DestaqueClaro, 150f / 420, "2:30", "Free · 2:30 of 7:00 used · 4:30 left"),
            cadeado(livre, agora, true, null),
        )
    }

    @Test
    fun bloqueadoMostraQuantoFalta() {
        assertEquals(Quatro(Vermelho, 10f / 15, "10:00", "Blocked · free again in 10:00"), cadeado(bloqueada, agora, true, null))
    }

    @Test
    fun naManhaALinhaEDaEtapaEOAnelSegueARodada() {
        assertEquals(
            Quatro(Apagado, 150f / 420, "2:30", "Instagram free, YouTube locked"),
            cadeado(livre, agora, true, Etapa.CAMINHADA),
        )
        assertEquals(
            Quatro(Apagado, 10f / 15, "10:00", "Instagram & YouTube locked"),
            cadeado(bloqueada, agora, true, Etapa.CONVERSA),
        )
    }
}
