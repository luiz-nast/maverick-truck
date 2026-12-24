package io.github.luiz_nast.mistral

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

// O que o Manifest promete (os testes rodam na pasta app/): as permissões de assinatura, o provider que o Chiron lê, os
// pacotes que o app enxerga, o escudo como VPN que volta sozinho e o gancho de teste só pelo cabo.
class ManifestoTest {
    private val manifesto =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement
    private val uso = "io.github.luiz_nast.mistral.permission.USO"

    private fun Element.filhos(nome: String) = getElementsByTagName(nome).let { l -> (0 until l.length).map { l.item(it) as Element } }

    private fun Element.android(atributo: String) = getAttribute("android:$atributo")

    private fun Element.acoes() = filhos("action").map { it.android("name") }.toSet()

    private fun tag(nome: String, chave: String) =
        manifesto.filhos(nome).singleOrNull { it.android("name") == chave } ?: error("$nome $chave não está (uma vez só) no manifesto")

    @Test
    fun usoEPermissaoDeAssinatura() {
        assertEquals("signature", tag("permission", uso).android("protectionLevel"))
    }

    @Test
    fun fonteDoUsoSoLeComAPermissao() {
        val p = tag("provider", ".FonteDoUso")
        assertEquals("io.github.luiz_nast.mistral.uso", p.android("authorities"))
        assertEquals("true", p.android("exported"))
        assertEquals(uso, p.android("readPermission"))
        assertEquals(uso, p.android("writePermission"))
    }

    @Test
    fun aSonsContinuaDeclaradaEUsada() {
        val sons = "com.implacavel.alarme.permission.SONS"
        assertEquals("signature", tag("permission", sons).android("protectionLevel"))
        tag("uses-permission", sons)
    }

    @Test
    fun todoPacoteDoCodigoEstaNasQueries() {
        val visiveis = manifesto.filhos("queries").flatMap { it.filhos("package") }.map { it.android("name") }.toSet()
        val doCodigo = Site.entries.flatMap { it.pacotes } + Escudo.FORA
        assertEquals("fora das <queries>", emptyList<String>(), doCodigo.filter { it !in visiveis })
    }

    @Test
    fun oGanchoDeTesteSoPeloCabo() {
        assertEquals("android.permission.DUMP", tag("receiver", ".TesteDoBloqueio").android("permission"))
    }

    @Test
    fun oEscudoVoltaDepoisDoReinicio() {
        assertEquals(
            setOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED"),
            tag("receiver", ".BootReceiver").acoes(),
        )
        tag("uses-permission", "android.permission.RECEIVE_BOOT_COMPLETED")
    }

    @Test
    fun oEscudoEUmaVpn() {
        val s = tag("service", ".Escudo")
        assertEquals("android.permission.BIND_VPN_SERVICE", s.android("permission"))
        assertEquals("false", s.android("exported"))
        assertEquals("specialUse", s.android("foregroundServiceType"))
        assertEquals(setOf("android.net.VpnService"), s.acoes())
    }
}
