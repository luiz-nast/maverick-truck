package io.github.luiz_nast.mistral

import org.junit.Assert.assertEquals
import org.junit.Test

/** O que o cartão da tela diz em cada estado: desligado, livre, bloqueado e na atividade do Tourbillon. */
class SituacaoTest {
    private val agora = 50_000_000L
    private val livre = Rodada(usadoMs = 150_000L)
    private val bloqueada = Rodada(LIVRE_MS, agora + 10 * 60_000L)

    private fun hora(t: Long) = "%tR".format(t)

    @Test
    fun desligado() {
        val off = Situacao(Apagado, 0f, "off", "Nothing is blocked", null)
        assertEquals(off, situacao(bloqueada, agora, false, null))
        // A etapa da atividade que sobrou na memória não aparece com o escudo desligado
        assertEquals(off, situacao(livre, agora, false, Etapa.CAMINHADA))
        assertEquals(off.copy(linha = "Allow \"Usage access\" to turn it on."), situacao(livre, agora, false, null, "Usage access"))
        // Ligado sem a permissão: não protege, então também nada é bloqueado
        assertEquals(off.copy(linha = "Allow \"Usage access\" to turn it on."), situacao(livre, agora, true, null, "Usage access"))
    }

    @Test
    fun livreMostraQuantoSobra() {
        val juntos = "Both apps share the 7 minutes"
        assertEquals(Situacao(Texto, 1f, "7:00", "Free", "0:00 of 7:00 used", juntos), situacao(Rodada(), agora, true, null))
        assertEquals(Situacao(Texto, 270f / 420, "4:30", "Free", "2:30 of 7:00 used", juntos), situacao(livre, agora, true, null))
    }

    @Test
    fun bloqueadoMostraQuantoFalta() {
        assertEquals(
            Situacao(Vermelho, 10f / 15, "10:00", "Blocked", "Free again at ${hora(bloqueada.bloqueadoAte)}", "Both apps share the 7 minutes"),
            situacao(bloqueada, agora, true, null),
        )
    }

    @Test
    fun naAtividadeOEstadoEDaEtapa() {
        val pausado = "Tourbillon activity · timer paused"
        assertEquals(
            Situacao(Apagado, 270f / 420, "paused", "YouTube blocked", "Instagram free", pausado),
            situacao(livre, agora, true, Etapa.CAMINHADA),
        )
        assertEquals(Situacao(Apagado, 270f / 420, "paused", "Instagram blocked", "YouTube free", pausado), situacao(livre, agora, true, Etapa.CAMERA))
        assertEquals(
            Situacao(Apagado, 10f / 15, "10:00", "Blocked", null, "Tourbillon activity · block running"),
            situacao(bloqueada, agora, true, Etapa.CONVERSA),
        )
    }
}
