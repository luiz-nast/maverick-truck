package io.github.luiz_nast.mistral

import android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED
import android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NaFrenteTest {
    private val casa = "com.sec.android.app.launcher"
    private val youtube = "com.google.android.youtube"

    private fun ler(eventos: List<Pair<Int, String>>, antes: String? = null) =
        eventos.fold(antes) { naFrente, (tipo, pacote) -> naFrenteDepois(naFrente, tipo, pacote) }

    @Test
    fun eventosRelidosDaoOMesmoAppNaFrente() {
        // A sobra de 3 s relê eventos: o resultado não pode mudar
        val abriu = listOf(ACTIVITY_RESUMED to casa, ACTIVITY_PAUSED to casa, ACTIVITY_RESUMED to youtube)
        val fechou = abriu + (ACTIVITY_PAUSED to youtube)
        assertEquals(youtube, ler(abriu))
        assertEquals(youtube, ler(abriu, antes = ler(abriu)))
        assertNull(ler(fechou))
        assertNull(ler(fechou, antes = ler(fechou)))
    }

    @Test
    fun aPausaDeOutroAppNaoTiraOQueEstaNaFrente() {
        assertEquals(youtube, ler(listOf(ACTIVITY_RESUMED to youtube, ACTIVITY_PAUSED to casa)))
    }

    @Test
    fun trocarDeTelaNoMesmoAppDeixaEleNaFrente() {
        assertEquals(youtube, ler(listOf(ACTIVITY_RESUMED to youtube, ACTIVITY_PAUSED to youtube, ACTIVITY_RESUMED to youtube)))
    }
}
