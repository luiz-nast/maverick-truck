package io.github.luiz_nast.mistral

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O que a notificação fixa diz quando o escudo está de pé mas não protege. */
class FaltaTest {
    @Test
    fun oQueFaltaSegueAOrdemDoEstrago() {
        assertNull(oQueFalta(temAcessoAoUso = true, podeCobrir = true, dnsParticular = null, temTunel = true))
        assertEquals("Not protecting: usage access is off. Tap to fix.", oQueFalta(false, false, "dns.google", false))
        assertEquals("Not blocking: Display over other apps is off. Tap to fix.", oQueFalta(true, false, "dns.google", false))
        assertEquals("Browsers get through: Private DNS is dns.google. Tap to fix.", oQueFalta(true, true, "dns.google", false))
        assertEquals("Browsers get through: the tunnel is down. Trying again…", oQueFalta(true, true, null, false))
    }
}
