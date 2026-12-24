// O escudo do Mistral. Ele não corta a internet de nada (o dono, 10-31: "esquece o código que bloqueia a
// internet do app, tenta sempre fazer o app ou site cair fora"). Ele faz duas coisas:
//
// 1. Conta o uso. A cada segundo de tela ligada, vê qual app está na frente (Uso) e, se é o Instagram ou o YouTube (o
//    app, ou um navegador no site), soma na rodada dos dois. Passou de 7 min, os dois ficam bloqueados 15 min pelo relógio.
// 2. Ejeta. Enquanto um site está bloqueado e o app dele (ou um navegador no site) está na frente, a tela de bloqueio
//    aparece por cima (Cobertura), com um botão que vai pra tela inicial. Só sobre o Instagram e o YouTube: nunca sobre
//    banco, o despertador ou outro app.
//    Na atividade da manhã do Tourbillon Alarm (Manha), a etapa dele manda: o site livre dela não conta, o outro é ejetado.
//
// Pra saber que um navegador está num site bloqueado, sem serviço de acessibilidade (que o Nubank trava), o escudo é uma
// VPN local que só observa o DNS: todas as perguntas de endereço passam por ele, que anota quais apps perguntaram pelo
// Instagram ou pelo YouTube e manda a resposta de verdade de volta, sem mexer em nada. Nada sai por um servidor de fora.
// Fora do túnel ficam o próprio app, os bancos e o despertador.
package io.github.luiz_nast.mistral

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Tag dos logs do app: `adb logcat -s Mistral`. */
const val TAG = "Mistral"

class Escudo : VpnService() {

    companion object {
        /** O endereço do celular dentro do túnel e o "servidor de DNS" que só existe nele. */
        private const val ENDERECO = "10.215.173.1"
        private const val DNS = "10.215.173.2"

        /** Apps que o escudo nunca toca: os bancos (o Nubank estranha qualquer coisa no meio) e o despertador. */
        internal val FORA = listOf(
            "com.nu.production", "com.implacavel.alarme", "br.com.intermedium", "com.itau", "br.com.bb.android",
            "com.bradesco", "com.santander.app", "br.com.gabba.Caixa", "com.mercadopago.wallet", "com.picpay",
        )

        /** DNS de reserva, se a rede não disser o dela. */
        private val RESERVA = listOf("1.1.1.1", "8.8.8.8")

        private const val TIQUE_MS = 1_000L
        private const val GRAVAR_MS = 5_000L
        private const val GRAVAR_PARADO_MS = 60_000L // sem uso novo por gravar, só a última tela andou
        private const val NOTIFICAR_MS = 5_000L
        private const val ESPERA_DNS_MS = 2_000
        private const val RELER_SERVIDORES_MS = 30_000L

        /** De quanto em quanto tempo o escudo pergunta ao Tourbillon a etapa da manhã ([Manha]). */
        private const val LER_MANHA_MS = 5_000L

        /** Uma pergunta que esperou mais que isto na fila já foi repetida pelo Android: a velha não vai pro DNS. */
        private const val PERGUNTA_VELHA_MS = 4_000L

        /** Se a leitura do túnel cair, ele é remontado; mais que isto de vezes num minuto, o escudo desiste e avisa. */
        private const val REMONTAGENS_MAX = 5

        /** O Android não montou o túnel: tenta de novo de tanto em tanto tempo, sem limite (sem ele os apps ainda contam). */
        private const val REMONTAR_MS = 30_000L

        /** O escudo está rodando neste processo (o [Estado.ligado] gravado pode dizer "ligado" depois de o app ser morto). */
        @Volatile
        var rodando = false
            private set

        /** Liga o escudo; sem a permissão da VPN ([VpnService.prepare]), ele avisa, grava desligado e para. */
        fun ligar(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, Escudo::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val consultas = Executors.newFixedThreadPool(6)

    @Volatile
    private var tunel: ParcelFileDescriptor? = null

    /** A saída do túnel de agora: as respostas sempre vão pro túnel atual, mesmo as que chegam depois de uma troca. */
    @Volatile
    private var saida: FileOutputStream? = null
    private val travaDaSaida = Any()
    private val remontagens = ArrayDeque<Long>()

    private var ligado = false
    private var uso: Uso? = null
    private val pedidos = Pedidos()
    // Quando a pessoa pede pra usar o navegador pra outra coisa, o site regrado só volta a contar se for pedido de novo
    private val cobertura by lazy { Cobertura(this) { pedidos.esquecer() } }
    private val medidor by lazy { Medidor(this) }
    private var navegadores = emptySet<String>()
    private var ultimoNaFrente: String? = null
    private var naFrenteDesde = 0L // desde quando [ultimoNaFrente] está na frente sem parar
    private val uids = HashMap<String, Int?>() // o uid de cada navegador que já esteve na frente
    private var ultimoTique = 0L
    private var gravadoEm = 0L
    private var usoPorGravar = false // um campo: o uso dos últimos segundos é gravado mesmo depois de sair do site
    private var notificadoEm = 0L
    private var ultimoTexto = ""
    private var avisadoNaFrente: String? = null

    /** A última resposta do Tourbillon ([Manha.ler]), lida fora da linha principal; null: nenhuma (falha fechada). */
    @Volatile
    private var manha: Pair<String?, Long>? = null
    @Volatile
    private var lendoManha = false
    private var manhaLidaEm = 0L // elapsedRealtime: o relógio de parede mexido não para as perguntas

    @Volatile
    private var servidores: List<InetAddress> = emptyList()

    @Volatile
    private var servidoresEm = 0L

    /** O provedor do "DNS particular" da rede de agora (null: nenhum escolhido): com ele, o escudo não vê os sites. */
    @Volatile
    private var dnsParticular: String? = null

    private val tique = object : Runnable {
        override fun run() {
            avancar()
            if (ligado) handler.postDelayed(this, TIQUE_MS)
        }
    }

    /** Tela apagada: o uso para de contar (e o bloqueio segue pelo relógio); a tela por cima some. Acesa: volta a contar. */
    private val tela = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            handler.removeCallbacks(tique)
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                avancar()
                cobertura.esconder()
                medidor.esconder()
                ultimoTique = 0L
            } else {
                ultimoTique = 0L
                navegadores = Uso.navegadores(this@Escudo)
                uids.clear()
                handler.post(tique)
            }
        }
    }

    /** A rede mudou (saiu do Wi-Fi pro 4G, por exemplo): os servidores de DNS de verdade são lidos de novo. */
    private val rede = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            servidoresEm = 0L
            dnsParticular = linkProperties.privateDnsServerName
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Estado.carregar(this)
        Notificacoes.criarCanais(this)
        // Reiniciado pelo Android (intent nulo) com o escudo desligado pelo dono: nada a fazer
        if (intent == null && !Estado.ligado.value) {
            stopSelf()
            return START_NOT_STICKY
        }
        ligarEscudo()
        return START_STICKY
    }

    private fun ligarEscudo() {
        val tipo = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val emPrimeiroPlano = runCatching {
            ServiceCompat.startForeground(this, Notificacoes.ID_ESTADO, Notificacoes.estado(this, "Starting…"), tipo)
        }.onFailure { Log.w(TAG, "Escudo: o Android não deixou ficar em primeiro plano", it) }.isSuccess
        if (!emPrimeiroPlano) return cair(desligar = false)
        if (prepare(this) != null) {
            Log.w(TAG, "Escudo: sem a permissão da VPN")
            return cair(desligar = true)
        }
        // Ligado de novo com ele já de pé: a notificação "Starting…" de cima vai ser trocada já no próximo tique
        ultimoTexto = ""
        notificadoEm = 0L
        if (!ligado) {
            ligado = true
            rodando = true
            Estado.ligar(true)
            Notificacoes.tirarReligar(this) // antes do túnel: se ele falhar agora, o aviso novo fica
            navegadores = Uso.navegadores(this)
            ContextCompat.registerReceiver(
                this, tela,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(rede) }
            ultimoTique = 0L
            montarTunel()
            Log.i(TAG, "Escudo: ligado (${navegadores.size} navegadores)")
        }
        handler.removeCallbacks(tique)
        avancar()
        if (telaLigada()) handler.postDelayed(tique, TIQUE_MS)
    }

    private fun telaLigada() = getSystemService(PowerManager::class.java).isInteractive

    /** Um tique: soma o uso de quem está na frente, começa ou termina bloqueios, ejeta o app bloqueado da frente e atualiza a notificação. */
    private fun avancar() {
        if (!ligado) return
        val agora = System.currentTimeMillis()
        val passou = if (ultimoTique == 0L) 0L else agora - ultimoTique
        ultimoTique = agora
        if (uso == null && Uso.liberado(this)) uso = Uso(this)
        val naFrente = if (telaLigada()) uso?.naFrente() else null
        val uidNaFrente = naFrente?.takeIf { it in navegadores }
            ?.let { p -> uids.getOrPut(p) { runCatching { packageManager.getPackageUid(p, 0) }.getOrNull() } }
        if (naFrente != ultimoNaFrente) {
            ultimoNaFrente = naFrente
            naFrenteDesde = agora
        }
        // O relógio lido de novo: um pedido que chegou durante este tique não pode parecer do futuro
        val lidoEm = System.currentTimeMillis()
        val (dosSites, deOutro) = pedidos.de(uidNaFrente, lidoEm)
        val emUso = siteEmUso(naFrente, uidNaFrente, navegadores, dosSites, lidoEm, naFrenteDesde, deOutro)
        val etapa = etapaDaManha(agora)
        // Uma rodada só: o tempo do Instagram e do YouTube soma junto, e o bloqueio vale pros dois ([Estado.rodada])
        val antes = Estado.rodada.value
        val (depois, ejetar) = decidir(antes, emUso, etapa, agora, passou)
        // O uso de tela que o Chiron lê: só o site visível conta (a tela de bloqueio por cima não é uso), e só com o celular desbloqueado
        if (telaLigada() && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) Estado.anotarTela(agora, naFrente)
        siteVisivel(emUso, ejetar)?.let {
            Estado.somarUso(it, passou, agora)
            usoPorGravar = true
        }
        val comecou = !antes.bloqueada(agora) && depois.bloqueada(agora)
        val virou = comecou || (antes.bloqueadoAte != 0L && depois.bloqueadoAte == 0L)
        val gravar = virou || agora - gravadoEm >= if (usoPorGravar) GRAVAR_MS else GRAVAR_PARADO_MS
        Estado.atualizar(depois, gravar)
        if (gravar) {
            gravadoEm = agora
            usoPorGravar = false
        }
        if (comecou) Log.i(TAG, "Escudo: 7 min usados (Instagram + YouTube), os dois bloqueados por ${BLOQUEIO_MS / 60_000} min")
        // Bloqueado (ou trancado pela manhã) e um dos dois na frente (o app, ou um navegador no site): a tela de bloqueio aparece por cima dele
        if (ejetar != null) {
            medidor.esconder()
            cobertura.mostrar(ejetar, depois.bloqueadoAte, naFrente.takeIf { it in navegadores }, naManha = etapa != null)
            if (naFrente != avisadoNaFrente && etapa == null) Notificacoes.avisarBloqueio(this, ejetar, depois.bloqueadoAte)
            avisadoNaFrente = naFrente
        } else {
            cobertura.esconder()
            avisadoNaFrente = null
            // Livre, com o Instagram ou o YouTube na frente: a plaquinha do tempo (igual à do Maverick do computador)
            if (emUso != null && etapa == null) medidor.mostrar(emUso, depois.usadoMs, LIVRE_MS) else medidor.esconder()
        }
        atualizarNotificacao(agora, depois, etapa, forcar = virou)
    }

    /**
     * A etapa da manhã do Tourbillon que vale [agora] (null: as regras de sempre). Pergunta de novo a cada [LER_MANHA_MS],
     * fora da linha principal (o Tourbillon pode estar dormindo), uma pergunta por vez; o que ele respondeu só vale até
     * o "vale até" dele, então um Tourbillon morto ou calado devolve as regras de sempre sozinho.
     */
    private fun etapaDaManha(agora: Long): Etapa? {
        val relogio = SystemClock.elapsedRealtime()
        if (!lendoManha && relogio - manhaLidaEm >= LER_MANHA_MS) {
            lendoManha = true
            manhaLidaEm = relogio
            runCatching {
                consultas.execute {
                    manha = Manha.ler(this@Escudo)
                    lendoManha = false
                }
            }.onFailure { lendoManha = false }
        }
        val etapa = manha?.let { (nome, valeAte) -> etapaQueVale(nome, valeAte, agora) }
        if (etapa != Estado.manha.value) {
            Log.i(TAG, "Escudo: manhã do Tourbillon: ${etapa?.let { "$it (${it.texto})" } ?: "acabou, as regras de sempre"}")
            Estado.mudarManha(etapa)
        }
        return etapa
    }

    /**
     * O túnel que só observa o DNS: a única rota é o servidor de DNS de mentira dentro dele. Montado uma vez; só volta
     * se a leitura cair ou se ele não subir.
     */
    private fun montarTunel() {
        val b = Builder()
            .setSession("Mistral")
            .setBlocking(true)
            .setMtu(1500)
            .addAddress(ENDERECO, 32)
            .addDnsServer(DNS)
            .addRoute(DNS, 32)
            // O IPv6 (e o resto do IPv4) dos apps segue direto pela rede: o escudo só olha o DNS, não corta nada
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)
            .setMetered(false)
            .setConfigureIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        b.addDisallowedApplication(packageName)
        for (pacote in FORA) runCatching { b.addDisallowedApplication(pacote) } // não instalado: nada a tirar
        val tentativa = runCatching { b.establish() }.onFailure { Log.w(TAG, "Escudo: o Android não montou o túnel", it) }
        val novo = tentativa.getOrNull()
        if (novo == null) {
            // null sem erro: a VPN agora é de outro app, e perguntar com o prepare() a derrubaria
            if (tentativa.isSuccess) return cair(desligar = true)
            fecharTunel() // o velho já não tem quem leia: aberto, ele engoliria o DNS do celular
            handler.postDelayed({ if (ligado && tunel == null) montarTunel() }, REMONTAR_MS)
            return
        }
        val velho = tunel
        synchronized(travaDaSaida) {
            tunel = novo
            saida = FileOutputStream(novo.fileDescriptor)
        }
        ler(novo)
        velho?.let { runCatching { it.close() } }
    }

    /**
     * A leitura do túnel [fd], numa linha de execução só dele, até ele ser trocado ou fechado. Só chegam perguntas de
     * DNS (a única rota do túnel). Se a leitura cair com o túnel de pé, ninguém mais leria o DNS: o túnel é remontado.
     */
    private fun ler(fd: ParcelFileDescriptor) {
        thread(name = "escudo", isDaemon = true) {
            val entrada = FileInputStream(fd.fileDescriptor)
            val pacote = ByteArray(32_767)
            val espera = arrayOf(StructPollfd().apply {
                this.fd = fd.fileDescriptor
                events = OsConstants.POLLIN.toShort()
            })
            while (tunel === fd) {
                val prontos = try {
                    Os.poll(espera, 500)
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EINTR) continue else break
                }
                if (prontos <= 0) continue
                if (espera[0].revents.toInt() and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) break
                val n = try {
                    entrada.read(pacote)
                } catch (e: IOException) {
                    break
                }
                if (n <= 0) continue
                // Um erro solto aqui mataria o processo, e o DNS do celular junto: o pacote ruim é pulado
                runCatching { lerPerguntaDns(pacote, n)?.let { responder(it, SystemClock.elapsedRealtime()) } }
                    .onFailure { Log.w(TAG, "Escudo: um pacote do túnel foi pulado", it) }
            }
            if (tunel === fd) handler.post { leituraCaiu(fd) }
        }
    }

    /** A leitura do túnel [fd] parou com ele de pé: o túnel é montado de novo, no máximo [REMONTAGENS_MAX] vezes por minuto. */
    private fun leituraCaiu(fd: ParcelFileDescriptor) {
        if (tunel !== fd || !ligado) return
        val agora = SystemClock.elapsedRealtime()
        while (remontagens.isNotEmpty() && agora - remontagens.first() > 60_000L) remontagens.removeFirst()
        if (remontagens.size >= REMONTAGENS_MAX) {
            Log.e(TAG, "Escudo: a leitura do túnel caiu $REMONTAGENS_MAX vezes num minuto, o escudo para")
            return cair(desligar = false)
        }
        remontagens.addLast(agora)
        Log.w(TAG, "Escudo: a leitura do túnel caiu, montando de novo")
        montarTunel()
    }

    /**
     * Uma pergunta de DNS (lida em [lidaEm], elapsedRealtime): o escudo não bloqueia nada, só anota se é de um site
     * regrado (pra saber que um navegador está nele) e manda a resposta de verdade de volta, com validade curta se é de
     * um site regrado ([TTL_REGRADO_S]), pra o navegador perguntar de novo e o escudo saber que ele continua lá.
     */
    private fun responder(p: PerguntaDns, lidaEm: Long) {
        val nome = nomeDaPergunta(p.dns) // null: não dá pra saber de que site é, mas a pergunta segue igual
        val site = nome?.let { siteDoDominio(it) }
        // Outro site também é anotado: se foi o navegador da frente que pediu, ele saiu do YouTube/Instagram
        if (nome != null && (site != null || !deApoio(nome))) pedidos.anotar(dono(p), site, System.currentTimeMillis())
        consultas.execute {
            runCatching {
                // Esperou demais na fila (a rede trocou e o DNS demorou): o Android já perguntou de novo
                if (SystemClock.elapsedRealtime() - lidaEm > PERGUNTA_VELHA_MS) return@execute
                val resposta = perguntarLaFora(p.dns) ?: return@execute
                val final = if (site != null) encurtarTtl(resposta, TTL_REGRADO_S) else resposta
                escrever(pacoteUdp(p.destino, p.origem, p.portaDestino, p.portaOrigem, final))
            }.onFailure { Log.w(TAG, "Escudo: uma pergunta de DNS ficou sem resposta", it) }
        }
    }

    /** O uid do app que fez a pergunta [p] (INVALID_UID se o Android não diz). */
    private fun dono(p: PerguntaDns): Int = runCatching {
        getSystemService(ConnectivityManager::class.java).getConnectionOwnerUid(
            OsConstants.IPPROTO_UDP,
            InetSocketAddress(InetAddress.getByAddress(p.origem), p.portaOrigem),
            InetSocketAddress(InetAddress.getByAddress(p.destino), p.portaDestino),
        )
    }.getOrDefault(Process.INVALID_UID)

    /**
     * A pergunta pro DNS de verdade da rede (por fora do túnel); null se nenhum respondeu a tempo. O que respondeu vai
     * pra frente da lista; se nenhum da rede respondeu, ela é relida na próxima (a rede pode ter mudado).
     */
    private fun perguntarLaFora(dns: ByteArray): ByteArray? {
        for (servidor in servidoresDeVerdade()) {
            val resposta = runCatching {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = ESPERA_DNS_MS
                    s.send(DatagramPacket(dns, dns.size, servidor, 53))
                    val buf = ByteArray(8192)
                    val recebido = DatagramPacket(buf, buf.size)
                    s.receive(recebido)
                    buf.copyOf(recebido.length)
                }
            }.getOrNull()
            // A mesma identificação da pergunta: a resposta é dela
            if (resposta != null && resposta.size >= 12 && resposta[0] == dns[0] && resposta[1] == dns[1]) {
                val lista = servidores
                if (lista.firstOrNull() != servidor && servidor in lista) {
                    // O de reserva não passa na frente: ele não conhece os nomes que só a rede local tem
                    if (servidor.hostAddress in RESERVA) servidoresEm = 0L else servidores = listOf(servidor) + (lista - servidor)
                }
                return resposta
            }
        }
        servidoresEm = 0L
        return null
    }

    /** Os servidores de DNS da rede de verdade (o app está fora do túnel, então a rede dele é a de verdade), e os de reserva. */
    private fun servidoresDeVerdade(): List<InetAddress> {
        val agora = SystemClock.elapsedRealtime()
        if (servidores.isNotEmpty() && agora - servidoresEm < RELER_SERVIDORES_MS) return servidores
        val cm = getSystemService(ConnectivityManager::class.java)
        val daRede = runCatching { cm.getLinkProperties(cm.activeNetwork)?.dnsServers.orEmpty() }.getOrDefault(emptyList())
            .filter { it.hostAddress != DNS }
        servidores = (daRede + RESERVA.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }).distinct()
        servidoresEm = agora
        return servidores
    }

    /** Um pacote pro túnel de agora (uma resposta que chega depois de uma troca de túnel vai pro novo, não se perde). */
    private fun escrever(pacote: ByteArray) {
        synchronized(travaDaSaida) { runCatching { saida?.write(pacote) } }
    }

    /**
     * A notificação fixa com a rodada, ou com o que falta pro escudo proteger ([oQueFalta]); no máximo a
     * cada [NOTIFICAR_MS], ou na hora quando um bloqueio começa ou acaba.
     */
    private fun atualizarNotificacao(agora: Long, rodada: Rodada, etapa: Etapa?, forcar: Boolean) {
        if (!forcar && agora - notificadoEm < NOTIFICAR_MS) return
        notificadoEm = agora
        val usoLiberado = Uso.liberado(this)
        if (!usoLiberado) uso = null // sem a permissão, ele repetiria pra sempre o último app; volta com ela ([avancar])
        val texto = oQueFalta(usoLiberado, Settings.canDrawOverlays(this), dnsParticular) ?: when {
            etapa != null -> "Tourbillon morning routine · ${etapa.texto}"
            rodada.bloqueada(agora) -> "Instagram & YouTube blocked · ${mmss(rodada.restanteMs(agora))} left"
            else -> "Instagram & YouTube · ${mmss(rodada.usadoMs)} of ${mmss(LIVRE_MS)} used"
        }
        if (texto == ultimoTexto && !forcar) return
        ultimoTexto = texto
        Notificacoes.mostrarEstado(this, texto)
    }

    /**
     * O escudo cai: avisa e fecha o serviço. Só grava desligado ([desligar]) se a permissão da VPN sumiu; numa falha
     * passageira ele continua gravado como ligado, e o reinício do celular ou a tela do app o levantam de novo.
     */
    private fun cair(desligar: Boolean) {
        if (desligar) Estado.ligar(false)
        Notificacoes.avisarReligar(this)
        soltar()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Solta tudo o que o escudo segura: o tique, os avisos do Android, as telas por cima e o túnel. */
    private fun soltar() {
        handler.removeCallbacks(tique)
        if (ligado) {
            runCatching { unregisterReceiver(tela) }
            runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(rede) }
        }
        ligado = false
        rodando = false
        cobertura.esconder()
        medidor.esconder()
        fecharTunel()
    }

    private fun fecharTunel() {
        val velho = tunel
        synchronized(travaDaSaida) {
            tunel = null
            saida = null
        }
        velho?.let { runCatching { it.close() } }
    }

    /** O Android tirou a VPN: outra VPN ligou, ou ela foi desligada nas Configurações. O escudo cai; a notificação pede pra religar. */
    override fun onRevoke() {
        // Chega numa linha de execução do Android: o resto do escudo vive na principal
        handler.post {
            Log.w(TAG, "Escudo: o Android tirou a VPN")
            cair(desligar = true)
        }
    }

    override fun onDestroy() {
        soltar()
        consultas.shutdownNow()
        super.onDestroy()
    }
}
