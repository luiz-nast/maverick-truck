package io.github.luiz_nast.mistral

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.random.Random

class DnsTest {

    /** Uma pergunta de DNS do tipo [tipo] (1 = A) pra [nome], com a identificação 0x1234 e "recursão desejada". */
    private fun pergunta(nome: String, tipo: Int = 1): ByteArray {
        val corpo = mutableListOf<Byte>()
        for (parte in nome.split('.')) {
            corpo += parte.length.toByte()
            parte.forEach { corpo += it.code.toByte() }
        }
        corpo.add(0)
        corpo += listOf(0, tipo, 0, 1).map { it.toByte() }
        return byteArrayOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0) + corpo.toByteArray()
    }

    private val celular = byteArrayOf(10, 215.toByte(), 173.toByte(), 1)
    private val dns = byteArrayOf(10, 215.toByte(), 173.toByte(), 2)

    // Uma resposta com um A de 300 s e um OPT (tipo 41, cujo "TTL" são outras coisas e fica igual)
    private val q = pergunta("rr3---sn-x.googlevideo.com")
    private val opt = byteArrayOf(0, 0, 41, 0x10, 0, 0, 0, 0x80.toByte(), 0, 0, 0)
    private val resposta = byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 1, 0, 0, 0, 1) + q.copyOfRange(12, q.size) +
        byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 1, 44, 0, 4, 142.toByte(), 250.toByte(), 1, 1) + opt

    @Test
    fun lePerguntaDeUmPacoteDoTunel() {
        val p = pacoteUdp(celular, dns, 40_000, 53, pergunta("www.Instagram.com"))
        val lida = lerPerguntaDns(p, p.size)
        assertNotNull(lida)
        lida!!
        assertArrayEquals(celular, lida.origem)
        assertArrayEquals(dns, lida.destino)
        assertEquals(40_000, lida.portaOrigem)
        assertEquals("www.instagram.com", nomeDaPergunta(lida.dns))
        // O pacote que montamos tem as duas somas de verificação certas
        assertEquals(0, somaDe(p, 0, 20))
    }

    @Test
    fun ignoraOQueNaoEPerguntaDeDns() {
        val p = pacoteUdp(celular, dns, 40_000, 443, pergunta("www.instagram.com")) // não é a porta 53
        assertNull(lerPerguntaDns(p, p.size))
        val tcp = pacoteUdp(celular, dns, 40_000, 53, pergunta("x.com")).also { it[9] = 6 }
        assertNull(lerPerguntaDns(tcp, tcp.size))
        val v6 = ByteArray(60).also { it[0] = 0x60 }
        assertNull(lerPerguntaDns(v6, v6.size))
        assertNull(lerPerguntaDns(ByteArray(10), 10))
    }

    @Test
    fun encurtaAValidadeDasRespostas() {
        val curta = encurtarTtl(resposta, 10)
        val ttlDoA = 12 + (q.size - 12) + 6
        assertEquals(listOf(0, 0, 0, 10), (ttlDoA until ttlDoA + 4).map { curta[it].toInt() and 0xFF })
        val optInicio = resposta.size - opt.size
        assertArrayEquals(opt, curta.copyOfRange(optInicio, curta.size))
        // Validade menor que o máximo fica como está
        assertArrayEquals(curta, encurtarTtl(curta, 10))
    }

    @Test
    fun nadaQueChegaDerrubaALeitura() {
        val sorteio = Random(1)
        val validos = listOf(pacoteUdp(celular, dns, 40_000, 53, q), q, resposta)
        repeat(20_000) { vez ->
            val b = if (vez % 4 == 0) {
                sorteio.nextBytes(sorteio.nextInt(120))
            } else {
                validos[vez % 4 - 1].copyOf().also { v -> repeat(sorteio.nextInt(1, 6)) { v[sorteio.nextInt(v.size)] = sorteio.nextInt().toByte() } }
            }
            lerPerguntaDns(b, b.size)?.let { nomeDaPergunta(it.dns) }
            nomeDaPergunta(b)
            assertEquals(b.size, encurtarTtl(b, 10).size)
        }
    }

    /** Soma de verificação de [n] bytes a partir de [i]: 0 quando o campo de soma dentro deles está certo. */
    private fun somaDe(b: ByteArray, i: Int, n: Int): Int {
        var s = 0L
        var k = i
        while (k < i + n) {
            s += ((b[k].toInt() and 0xFF) shl 8) or (b[k + 1].toInt() and 0xFF)
            k += 2
        }
        while (s ushr 16 != 0L) s = (s and 0xFFFF) + (s ushr 16)
        return (s.inv() and 0xFFFF).toInt()
    }
}
