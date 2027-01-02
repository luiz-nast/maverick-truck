package io.github.luiz_nast.mistral

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O que a notificação fixa diz quando o escudo está de pé mas não protege. */
class FaltaTest {
    @Test
    fun oQueFaltaSegueAOrdemDoEstrago() {
        assertNull(oQueFalta(temAcessoAoUso = true, podeCobrir = true, dnsParticular = null, temTunel = true))
        assertEquals("Not protecting — tap to allow Usage access", oQueFalta(false, false, "dns.google", false))
        assertEquals("Not blocking — tap to allow Display over other apps", oQueFalta(true, false, "dns.google", false))
        assertEquals("Browser not limited — set Private DNS to Automatic", oQueFalta(true, true, "dns.google", false))
        assertEquals("Browser not limited — reconnecting…", oQueFalta(true, true, null, false))
    }
}
