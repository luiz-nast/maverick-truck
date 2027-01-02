package io.github.luiz_nast.mistral

import org.junit.Assert.assertEquals
import org.junit.Test

/** O que o cartão da tela diz em cada estado: desligado, livre, bloqueado e na atividade do Tourbillon. */
class SituacaoTest {
    private val agora = 50_000_000L
    private val livre = Rodada(usadoMs = 150_000L)
    private val bloqueada = Rodada(LIVRE_MS, agora + 10 * 60_000L)

    private fun hora(t: Long) = "%tR".format(t)

    private val juntos = "Instagram\u00a0· YouTube"

    @Test
    fun desligado() {
        val off = Situacao(Apagado, 0f, "—", "Not limited", juntos)
        assertEquals(off, situacao(bloqueada, agora, false, null))
        // A etapa da atividade que sobrou na memória não aparece com o escudo desligado
        assertEquals(off, situacao(livre, agora, false, Etapa.CAMINHADA))
        assertEquals(off.copy(nota = "Allow Usage access ↓"), situacao(livre, agora, false, null, "Usage access"))
        // Ligado sem a permissão: não protege, então também nada é bloqueado
        assertEquals(off.copy(nota = "Allow Usage access ↓"), situacao(livre, agora, true, null, "Usage access"))
    }

    @Test
    fun livreMostraQuantoSobra() {
        assertEquals(Situacao(Texto, 1f, "7:00", "● Free", juntos), situacao(Rodada(), agora, true, null))
        assertEquals(Situacao(Texto, 270f / 420, "4:30", "● Free", juntos), situacao(livre, agora, true, null))
    }

    @Test
    fun bloqueadoMostraQuantoFalta() {
        assertEquals(
            Situacao(Vermelho, 10f / 15, "10:00", "▬ Blocked", juntos, "Free at ${hora(bloqueada.bloqueadoAte)}"),
            situacao(bloqueada, agora, true, null),
        )
    }

    @Test
    fun naAtividadeOEstadoEDaEtapa() {
        fun cartao(fracao: Float, centro: String, primeira: String, segunda: String) =
            Situacao(Apagado, fracao, centro, "Tourbillon", primeira, segunda)
        assertEquals(cartao(270f / 420, "paused", "● Instagram free", "▬ YouTube blocked"), situacao(livre, agora, true, Etapa.CAMINHADA))
        assertEquals(cartao(270f / 420, "paused", "● YouTube free", "▬ Instagram blocked"), situacao(livre, agora, true, Etapa.CAMERA))
        assertEquals(cartao(10f / 15, "10:00", "▬ Instagram blocked", "▬ YouTube blocked").copy(estado = "Tourbillon · break"), situacao(bloqueada, agora, true, Etapa.CONVERSA))
    }
}
