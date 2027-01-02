// A tela do app: a rodada (o anel), a chave de ligar e desligar e as permissões. Quem conta e bloqueia
// é o escudo ([Escudo]); aqui só se desenha o [Estado].
package io.github.luiz_nast.mistral

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private val pedirVpn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) Escudo.ligar(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Estado.carregar(this)
        // O app é sempre escuro: no padrão, o tema claro do celular poria ícones escuros nas barras
        val barra = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(barra, barra)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Texto, background = Fundo, surface = Cartao,
                    surfaceContainerHigh = Cartao, onSurface = Texto, onSurfaceVariant = Corpo, // os diálogos
                ),
                typography = Tipo, shapes = Formas,
            ) {
                Tela(onLigar = ::ligar)
            }
        }
    }

    /**
     * Gravado como ligado, mas caído (o app foi morto sem o Android religar): o escudo volta sozinho ou, sem a permissão
     * da VPN, fica desligado. Com a VPN de outro app de pé, nem pergunta: o prepare() de um app já permitido a derrubaria.
     */
    override fun onResume() {
        super.onResume()
        if (!Estado.ligado.value || Escudo.rodando || vpnDePe(this)) return
        if (VpnService.prepare(this) == null) Escudo.ligar(this) else Estado.ligar(false)
    }

    /** A permissão da VPN (o Android pergunta uma vez) e o escudo ligado. */
    private fun ligar() {
        val pergunta = VpnService.prepare(this)
        if (pergunta != null) pedirVpn.launch(pergunta) else Escudo.ligar(this)
    }
}

/** Uma permissão da lista: [ok], ou a linha com o botão que leva até ela. Sem uma [essencial], nada é bloqueado. */
private class Permissao(val nome: String, val pra: String, val ok: Boolean, val essencial: Boolean = false, val abrir: () -> Unit)

private fun notificacoesOk(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

private fun bateriaOk(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

/** O "DNS particular" do Android com um provedor escolhido (dns.google, por exemplo): o escudo não vê os sites. */
internal fun dnsParticular(ctx: Context): String? {
    val cm = ctx.getSystemService(ConnectivityManager::class.java)
    return runCatching { cm.getLinkProperties(cm.activeNetwork)?.privateDnsServerName }.getOrNull()
}

/** A VPN de outro app está de pé. Só vê a que cobre o Mistral: a do próprio escudo e a que o deixa de fora não aparecem. */
internal fun vpnDePe(ctx: Context): Boolean {
    val cm = ctx.getSystemService(ConnectivityManager::class.java)
    return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}

@Composable
private fun Tela(onLigar: () -> Unit) {
    val ctx = LocalContext.current
    val quer by Estado.ligado.collectAsStateWithLifecycle()
    val rodada by Estado.rodada.collectAsStateWithLifecycle()
    val atividade by Estado.atividade.collectAsStateWithLifecycle()
    val ligado = quer && Escudo.rodando // caído, continua gravado como ligado; relido a cada segundo, com [agora]
    val dono = LocalLifecycleOwner.current
    val agora by produceState(System.currentTimeMillis(), dono) {
        // Só com a tela aberta: o escudo mantém o processo vivo por dias
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = System.currentTimeMillis()
                delay(1_000)
            }
        }
    }
    // Volta das Configurações: as permissões são lidas de novo
    var voltas by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { voltas++ }
    val permissoes = remember(voltas) {
        listOf(
            Permissao("Usage access", "To see the open app", NaFrente.temAcessoAoUso(ctx), essencial = true) {
                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            },
            Permissao("Display over other apps", "For the block screen", Settings.canDrawOverlays(ctx), essencial = true) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${ctx.packageName}".toUri()))
            },
            Permissao("Notifications", "For block notices", notificacoesOk(ctx)) {
                // Direto na tela do Android: depois de duas recusas ele não mostra mais a pergunta
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            },
            Permissao("Unrestricted battery", "So it keeps running", bateriaOk(ctx)) {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${ctx.packageName}".toUri()))
            },
        )
    }
    val (dadas, faltam) = permissoes.partition { it.ok }
    val falta = faltam.firstOrNull { it.essencial }?.nome
    val particular = remember(voltas) { dnsParticular(ctx) }

    Column(
        // A margem de baixo vai dentro da rolagem: o conteúdo passa por baixo da barra de gestos
        Modifier.fillMaxSize().background(Fundo).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(Medida.tela),
    ) {
        Text("Mistral", color = Texto, style = MaterialTheme.typography.headlineMedium)
        Text("${LIVRE_MS / 60_000}\u00a0min use · ${BLOQUEIO_MS / 60_000}\u00a0min break", color = Corpo, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(20.dp))
        CartaoDaSituacao(situacao(rodada, agora, ligado, atividade, falta)) {
            // Na atividade quem manda é o Tourbillon: a chave fica presa. Sem uma permissão essencial, só dá para desligar
            Chave(ligado, presa = ligado && atividade != null, enabled = ligado || falta == null) { if (it) onLigar() else Escudo.desligar(ctx) }
        }
        if (particular != null) {
            Spacer(Modifier.height(12.dp))
            Aviso("Browser not limited · Private DNS $particular\nSet Private DNS to Automatic")
        }
        if (faltam.isNotEmpty()) {
            Secao("MISSING")
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) { for (p in faltam) LinhaDePermissao(p) }
        }
        Secao("BLOCK SCREEN")
        // Os títulos de 48dp já trazem o respiro de cima
        Column(Modifier.fillMaxWidth().background(Cartao, MaterialTheme.shapes.medium).padding(start = Medida.dentroCartao, end = Medida.dentroCartao, top = 4.dp, bottom = 8.dp)) {
            CartaoDeMusicas(voltas)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Apagado.copy(alpha = 0.4f))
            CartaoDeFotos()
        }
        if (dadas.isNotEmpty()) {
            Spacer(Modifier.height(Medida.antesDeSecao))
            // Os espaços de dentro do nome não quebram: a linha só vira nos pontos
            Text(
                "Allowed: " + dadas.joinToString("\u00a0· ") { it.nome.replace(' ', '\u00a0') },
                color = Corpo, style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(Medida.entreCartoes))
        // As licenças das fotos de carro pedem o crédito: a lista está no endereço, não na tela (o dono, 01-01)
        val enderecos = LocalUriHandler.current
        Text(
            "Photo credits", color = Apagado, style = MaterialTheme.typography.bodySmall, textDecoration = TextDecoration.Underline,
            // Sem navegador o openUri lança
            modifier = Modifier.clickable(role = Role.Button) { runCatching { enderecos.openUri(CREDITOS) } }.padding(vertical = 14.dp),
        )
    }
}

@Composable
private fun Secao(titulo: String) {
    Spacer(Modifier.height(Medida.antesDeSecao))
    Text(titulo, color = Apagado, style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(Medida.rotulo))
}

/** O botão secundário: só o contorno. */
@Composable
private fun Contorno(onClick: () -> Unit, conteudo: @Composable RowScope.() -> Unit) = TextButton(
    onClick = onClick, border = BorderStroke(1.dp, Apagado), contentPadding = ButtonDefaults.ContentPadding,
    content = conteudo,
)

/** O título de uma parte do cartão e o "+ Add" dela; sem [aoAdicionar], só o título. */
@Composable
private fun Cabecalho(titulo: String, quantos: Int, ocupado: Boolean, aoAdicionar: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (quantos > 0) "$titulo · $quantos" else titulo,
            color = Texto, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
        )
        if (aoAdicionar != null) {
            TextButton(
                onClick = aoAdicionar, enabled = !ocupado, contentPadding = PaddingValues(start = 12.dp),
                colors = ButtonDefaults.textButtonColors(disabledContentColor = Corpo),
            ) { Text(if (ocupado) "Adding…" else "+ Add", Modifier.semantics { contentDescription = if (ocupado) "Adding $titulo" else "Add $titulo" }) }
        }
    }
}

/**
 * As músicas da tela de bloqueio: a biblioteca dividida com o Tourbillon. Adiciona (um áudio do celular) e apaga
 * (some dos dois apps). A lista é lida do Tourbillon fora da linha principal, de novo a cada volta pra tela.
 */
@Composable
private fun CartaoDeMusicas(voltas: Int) {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var recarga by remember { mutableIntStateOf(0) }
    var ocupado by remember { mutableStateOf(false) }
    var apagar by remember { mutableStateOf<String?>(null) }
    var carregou by remember { mutableStateOf(false) }
    val nomes by produceState<List<String>?>(emptyList(), voltas, recarga) {
        value = withContext(Dispatchers.IO) { Musicas.listar(ctx) }
        carregou = true
    }
    val escolher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ocupado = true
        escopo.launch {
            val ok = withContext(Dispatchers.IO) { Musicas.adicionar(ctx, uri) }
            if (!ok) Toast.makeText(ctx, "Not added · try another file", Toast.LENGTH_LONG).show()
            ocupado = false
            recarga++
        }
    }
    val lista = nomes
    Cabecalho("Music", lista?.size ?: 0, ocupado, { escolher.launch(arrayOf("audio/*")) }.takeIf { carregou && lista != null })
    if (!carregou || lista.isNullOrEmpty()) {
        Text(
            if (!carregou) "Loading…" else if (lista == null) "Install or open Tourbillon" else "None",
            color = Corpo, style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        for (nome in lista) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(nome, color = Texto, modifier = Modifier.weight(1f))
                // Sem margem no fim: a palavra acaba na margem do cartão
                TextButton(onClick = { apagar = nome }, contentPadding = PaddingValues(start = 12.dp)) { Text("Delete", color = Texto) }
            }
        }
    }
    apagar?.let { nome ->
        Confirmar(
            "Delete this song?", "$nome\nAlso from Tourbillon", "Delete",
            aoFechar = { apagar = null },
        ) {
            escopo.launch {
                val ok = withContext(Dispatchers.IO) { Musicas.apagar(ctx, nome) }
                if (!ok) Toast.makeText(ctx, "Not deleted — a Tourbillon alarm may use it", Toast.LENGTH_LONG).show()
                recarga++
            }
        }
    }
}

/** As fotos da galeria no carrossel da tela de bloqueio, junto com os carros. Toque numa foto (o × avisa) pra tirar. */
@Composable
private fun CartaoDeFotos() {
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Fotos.carregar(ctx) } }
    val fotos by Fotos.lista.collectAsStateWithLifecycle()
    var ocupado by remember { mutableStateOf(false) }
    var apagar by remember { mutableStateOf<File?>(null) }
    val escolher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        ocupado = true
        escopo.launch {
            val falhas = withContext(Dispatchers.IO) { uris.count { !Fotos.adicionar(ctx, it) } }
            if (falhas > 0) Toast.makeText(ctx, "$falhas ${if (falhas == 1) "photo" else "photos"} not added · try again", Toast.LENGTH_LONG).show()
            ocupado = false
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Cabecalho("Photos", fotos.size, ocupado) { escolher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (fotos.isEmpty()) Text("Cars only", color = Corpo, style = MaterialTheme.typography.bodyMedium)
        for (linha in fotos.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in linha) {
                    Miniatura(
                        f,
                        Modifier.weight(1f).aspectRatio(1f)
                            .clickable(onClickLabel = "Remove photo", role = Role.Button) { apagar = f },
                    )
                }
                repeat(4 - linha.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    apagar?.let { f ->
        Confirmar(
            "Remove this photo?", "Stays in the gallery", "Remove",
            aoFechar = { apagar = null },
        ) { escopo.launch { withContext(Dispatchers.IO) { Fotos.apagar(f) } } }
    }
}

/** O botão que leva adiante, na cor do app. */
@Composable
private fun coresCheias() = ButtonDefaults.buttonColors(Destaque, Texto)

/** A pergunta antes de apagar: [botao] fecha e faz; "Keep" ou um toque fora só fecha. */
@Composable
private fun Confirmar(titulo: String, texto: String, botao: String, aoFechar: () -> Unit, aoConfirmar: () -> Unit) {
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text(titulo) },
        text = { Text(texto) },
        confirmButton = { Button(onClick = { aoFechar(); aoConfirmar() }, colors = coresCheias()) { Text(botao) } },
        dismissButton = { TextButton(onClick = aoFechar) { Text("Keep") } },
    )
}

/** Uma foto pequena (lida reduzida, fora da linha principal). */
@Composable
private fun Miniatura(f: File, modifier: Modifier) {
    val imagem by produceState<ImageBitmap?>(null, f) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(modifier.background(Fundo, MaterialTheme.shapes.small)) {
        imagem?.let {
            Image(it, "Your photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.small))
        }
        // Só o desenho: o toque é o da foto inteira, maior que 48dp
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).background(Fundo, CircleShape), contentAlignment = Alignment.Center) {
            Text("×", color = Texto, fontSize = 16.sp, lineHeight = 16.sp, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** O que o cartão mostra: a cor e a fração do anel, o meio dele, o estado, a linha de baixo e a nota. */
internal data class Situacao(val cor: Color, val fracao: Float, val centro: String, val estado: String, val linha: String, val nota: String? = null)

/** [falta]: a permissão sem a qual nada é bloqueado, se alguma. ● é livre, ▬ é bloqueado, em todo lugar. */
internal fun situacao(rodada: Rodada, agora: Long, ligado: Boolean, atividade: Etapa?, falta: String? = null): Situacao {
    val juntos = Site.entries.joinToString("\u00a0· ") { it.nome } // o ponto não abre a segunda linha
    if (!ligado || falta != null) return Situacao(Apagado, 0f, "—", "Not limited", juntos, falta?.let { "Allow $it ↓" })
    val bloqueada = rodada.bloqueada(agora)
    val restante = rodada.restanteMs(agora)
    val fracao = restante.toFloat() / if (bloqueada) BLOQUEIO_MS else LIVRE_MS
    // Na atividade quem manda nos sites é o Tourbillon: "Free" ou "Blocked" da rodada mentiria. O bloqueio, pelo relógio, segue, e o título diz que o tempo é dele
    if (atividade != null) {
        val (primeira, segunda) = atividade.linhas()
        return Situacao(Apagado, fracao, if (bloqueada) mmss(restante) else "paused", if (bloqueada) "Tourbillon · break" else "Tourbillon", primeira, segunda)
    }
    return if (bloqueada) {
        Situacao(Vermelho, fracao, mmss(restante), "▬ Blocked", juntos, "Free at ${"%tR".format(rodada.bloqueadoAte)}")
    } else {
        Situacao(Texto, fracao, mmss(restante), "● Free", juntos)
    }
}

/** O leitor de tela não soletra a marca. */
private fun Modifier.semMarca(texto: String) = semantics { contentDescription = texto.trimStart('●', '▬', ' ') }

@Composable
private fun CartaoDaSituacao(c: Situacao, chave: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().background(Cartao, MaterialTheme.shapes.medium).padding(horizontal = Medida.dentroCartao),
) {
    Row(Modifier.padding(vertical = Medida.dentroCartao), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(84.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)), contentAlignment = Alignment.Center) { // cresce com a letra, para o tempo não cobrir o anel
            Anel(c.fracao, c.cor, Modifier.fillMaxSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val tempo = c.centro.first().isDigit()
                Text(c.centro, color = Texto, fontSize = if (c.centro == "paused") 14.sp else 18.sp, fontWeight = FontWeight.Bold)
                if (tempo) Text("left", color = Corpo, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(c.estado, Modifier.semMarca(c.estado), color = Texto, style = MaterialTheme.typography.titleMedium)
            Text(c.linha, Modifier.semMarca(c.linha), color = Texto)
            c.nota?.let { Text(it, Modifier.semMarca(it), color = Corpo, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    HorizontalDivider(color = Apagado.copy(alpha = 0.4f))
    chave()
}

/** A chave que liga e desliga o Mistral, a linha toda toca. [presa]: ligada, e agora ninguém a desliga. */
@Composable
private fun Chave(ligada: Boolean, presa: Boolean, enabled: Boolean, aoMudar: (Boolean) -> Unit) {
    val toca = enabled && !presa
    Row(
        Modifier.fillMaxWidth().toggleable(ligada, enabled = toca, role = Role.Switch, onValueChange = aoMudar).heightIn(min = Medida.botao),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // O leitor de tela já diz "on" ou "off" pela chave: dele, só o nome
        Text(
            "Limit · " + if (presa) "Locked by Tourbillon" else if (ligada) "On" else "Off",
            color = if (toca) Texto else Corpo, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(end = 8.dp).semantics { contentDescription = if (presa) "Limit, locked by Tourbillon" else "Limit" },
        )
        Switch(
            ligada, onCheckedChange = null, enabled = toca,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Fundo, checkedTrackColor = Texto,
                uncheckedThumbColor = Corpo, uncheckedTrackColor = Fundo, uncheckedBorderColor = Corpo,
                disabledCheckedThumbColor = Cartao, disabledCheckedTrackColor = Apagado,
            ),
        )
    }
}

@Composable
private fun Anel(fracao: Float, cor: Color, modifier: Modifier) {
    Canvas(modifier) {
        val traco = 9.dp.toPx()
        val lado = size.minDimension - traco
        val canto = Offset((size.width - lado) / 2, (size.height - lado) / 2)
        drawArc(Apagado.copy(alpha = 0.25f), 0f, 360f, false, canto, Size(lado, lado), style = Stroke(traco))
        if (fracao > 0f) {
            drawArc(cor, -90f, 360f * fracao.coerceIn(0f, 1f), false, canto, Size(lado, lado), style = Stroke(traco, cap = StrokeCap.Round))
        }
    }
}

/** Uma permissão que falta, com o motivo e o botão. */
@Composable
private fun LinhaDePermissao(p: Permissao) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(p.nome, color = Texto, fontWeight = FontWeight.Bold)
            Text(p.pra, color = Corpo, style = MaterialTheme.typography.bodyMedium)
        }
        if (p.essencial) Button(onClick = p.abrir, colors = coresCheias()) { Text("Allow") } else Contorno(p.abrir) { Text("Allow") }
    }
}

@Composable
private fun Aviso(texto: String) {
    Text(
        texto, color = Texto, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().background(Vermelho.copy(alpha = 0.18f), MaterialTheme.shapes.small).padding(12.dp),
    )
}
