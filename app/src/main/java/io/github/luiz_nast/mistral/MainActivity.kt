// A tela do app: a rodada (o anel), o botão de ligar (desligar não tem: o dono, 10-31) e as permissões. Quem conta e bloqueia
// é o escudo ([Escudo]); aqui só se desenha o [Estado].
package io.github.luiz_nast.mistral

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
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

/** Uma permissão da lista: [ok] ou o botão que leva até ela. Sem uma [essencial], nada é bloqueado. */
private class Permissao(val nome: String, val pra: String, val ok: Boolean, val essencial: Boolean = false, val abrir: () -> Unit)

private fun notificacoesOk(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
    ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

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
    val manha by Estado.manha.collectAsStateWithLifecycle()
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
            Permissao("Usage access", "To know when Instagram or YouTube is open.", Uso.liberado(ctx), essencial = true) {
                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            },
            Permissao("Cover blocked apps", "To put a block screen over Instagram and YouTube.", Settings.canDrawOverlays(ctx), essencial = true) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${ctx.packageName}".toUri()))
            },
            Permissao("Notifications", "For the \"blocked\" notice.", notificacoesOk(ctx)) {
                // Direto na tela do Android: depois de duas recusas ele não mostra mais a pergunta
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            },
            Permissao("Unrestricted battery", "So Android does not put the shield to sleep.", bateriaOk(ctx)) {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${ctx.packageName}".toUri()))
            },
        )
    }
    val (dadas, faltam) = permissoes.partition { it.ok }
    val falta = faltam.filter { it.essencial }.joinToString(" and ") { "\"${it.nome}\"" }
    val particular = remember(voltas) { dnsParticular(ctx) }

    Column(
        Modifier.fillMaxSize().background(Fundo).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Medida.tela),
    ) {
        Text("Mistral", color = Texto, style = MaterialTheme.typography.headlineMedium)
        Text(
            "Instagram and YouTube, app and site: ${LIVRE_MS / 60_000} minutes of use, then ${BLOQUEIO_MS / 60_000} minutes blocked.",
            color = Corpo, fontSize = 16.sp,
        )
        Spacer(Modifier.height(20.dp))
        CartaoDoCadeado(rodada, agora, ligado, manha)
        if (!ligado || falta.isNotEmpty()) Spacer(Modifier.height(20.dp))
        if (!ligado) {
            Button(
                onClick = onLigar, enabled = falta.isEmpty(), colors = coresCheias(), modifier = Modifier.fillMaxWidth().height(Medida.botao),
            ) { Text("TURN ON", fontSize = 18.sp, fontWeight = FontWeight.Black) }
            if (falta.isNotEmpty()) Text("Allow $falta first.", color = Corpo, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        } else if (falta.isNotEmpty()) {
            Aviso("Not protecting: allow $falta below.")
        }
        if (particular != null) {
            Spacer(Modifier.height(12.dp))
            Aviso(
                "Private DNS is set to $particular. With it, sites in the browser get through. Set it to Automatic: " +
                    "Settings › Connections › More connection settings › Private DNS.",
            )
        }
        Permissoes("MISSING PERMISSIONS", faltam)
        Spacer(Modifier.height(Medida.antesDeSecao))
        Text("BLOCK SCREEN", color = Apagado, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Medida.rotulo))
        CartaoDeMusicas(voltas)
        Spacer(Modifier.height(Medida.entreCartoes))
        CartaoDeFotos()
        Permissoes(if (faltam.isEmpty()) "PERMISSIONS" else "ALLOWED", dadas)
        Spacer(Modifier.height(Medida.antesDeSecao))
        Text(
            "Counts only while the app (or the site, in a browser) is on screen. Banks and Tourbillon Alarm stay outside " +
                "the shield. Sibling of Maverick, for the Linux desktop.",
            color = Corpo, fontSize = 14.sp,
        )
        Spacer(Modifier.height(Medida.antesDeSecao))
        // As licenças das fotos de carro pedem o crédito: fica aqui, fora da tela de bloqueio (o dono, 10-31)
        Text("PHOTO CREDITS", color = Apagado, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Medida.rotulo))
        for (carro in CARROS) Text(carro.legenda, color = Apagado, fontSize = 12.sp)
        Text(CREDITOS, color = Apagado, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * As músicas da tela de bloqueio: a biblioteca dividida com o Tourbillon Alarm. Adiciona (um áudio do celular) e apaga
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
            if (!ok) Toast.makeText(ctx, "Could not add that file.", Toast.LENGTH_LONG).show()
            ocupado = false
            recarga++
        }
    }
    Column(Modifier.fillMaxWidth().background(Cartao, MaterialTheme.shapes.medium).padding(Medida.dentroCartao)) {
        Text("Music", color = Texto, style = MaterialTheme.typography.titleMedium)
        Text(
            "A random song plays on the block screen, starting at ${(VOLUME_DA_MUSICA * 100).toInt()}% volume. " +
                "Same library as Tourbillon Alarm.",
            color = Corpo, fontSize = 14.sp,
        )
        Spacer(Modifier.height(8.dp))
        val lista = nomes
        when {
            !carregou -> Text("Loading…", color = Corpo, fontSize = 14.sp)
            lista == null -> Text("Tourbillon Alarm is not available, so there is no music library to share.", color = Corpo, fontSize = 14.sp)
            lista.isEmpty() -> Text("No songs yet.", color = Corpo, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
            else -> for (nome in lista) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(nome, color = Texto, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { apagar = nome }) { Text("Delete", color = Corpo) }
                }
            }
        }
        if (carregou && lista != null) {
            TextButton(
                onClick = { escolher.launch(arrayOf("audio/*")) }, enabled = !ocupado,
                border = BorderStroke(1.dp, Apagado), contentPadding = ButtonDefaults.ContentPadding,
            ) { Text(if (ocupado) "Adding…" else "+ Add song") }
        }
    }
    apagar?.let { nome ->
        Confirmar(
            "Delete $nome?", "It leaves the shared library: Mistral and Tourbillon Alarm both lose it.", "Delete",
            aoFechar = { apagar = null },
        ) {
            escopo.launch {
                val ok = withContext(Dispatchers.IO) { Musicas.apagar(ctx, nome) }
                if (!ok) Toast.makeText(ctx, "Not deleted. An alarm in Tourbillon may be using it.", Toast.LENGTH_LONG).show()
                recarga++
            }
        }
    }
}

/** As fotos da galeria no carrossel da tela de bloqueio, junto com os carros. Toque numa foto pra tirar. */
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
            if (falhas > 0) Toast.makeText(ctx, "$falhas photo(s) could not be added.", Toast.LENGTH_LONG).show()
            ocupado = false
        }
    }
    Column(Modifier.fillMaxWidth().background(Cartao, MaterialTheme.shapes.medium).padding(Medida.dentroCartao)) {
        Text("Photos", color = Texto, style = MaterialTheme.typography.titleMedium)
        Text(
            "Your gallery photos join the luxury cars on the block screen (${CARROS.size} cars + ${fotos.size} yours)." +
                if (fotos.isEmpty()) "" else " Tap one to remove it.",
            color = Corpo, fontSize = 14.sp,
        )
        Spacer(Modifier.height(8.dp))
        for (linha in fotos.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                for (f in linha) {
                    Miniatura(
                        f,
                        Modifier.weight(1f).aspectRatio(1f).padding(4.dp)
                            .clickable(onClickLabel = "Remove photo", role = Role.Button) { apagar = f },
                    )
                }
                repeat(4 - linha.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        TextButton(
            onClick = { escolher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !ocupado,
            border = BorderStroke(1.dp, Apagado), contentPadding = ButtonDefaults.ContentPadding,
        ) { Text(if (ocupado) "Adding…" else "+ Add from gallery") }
    }
    apagar?.let { f ->
        Confirmar(
            "Remove this photo?", "It leaves the block screen. The original stays in your gallery.", "Remove",
            aoFechar = { apagar = null },
        ) { escopo.launch { withContext(Dispatchers.IO) { Fotos.apagar(f) } } }
    }
}

/** O botão que leva adiante; apagado, também nas cores do app. */
@Composable
private fun coresCheias() = ButtonDefaults.buttonColors(Destaque, Texto, disabledContainerColor = Cartao, disabledContentColor = Corpo)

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
    }
}

/** O que o cartão mostra: a cor, a fração do anel, o texto do meio dele e a linha de baixo do nome. */
internal data class Quatro(val cor: Color, val fracao: Float, val centro: String, val linha: String)

internal fun cadeado(rodada: Rodada, agora: Long, ligado: Boolean, manha: Etapa?): Quatro {
    if (!ligado) return Quatro(Apagado, 0f, "off", "Shield off")
    val restante = rodada.restanteMs(agora)
    val daRodada = if (rodada.bloqueada(agora)) {
        Quatro(Vermelho, restante.toFloat() / BLOQUEIO_MS, mmss(restante), "Blocked · free in ${mmss(restante)}")
    } else {
        // No meio do anel, o tempo USADO, igual à plaquinha por cima do Instagram (o dono, 10-31: 2:30 lá e 4:28 aqui confundia)
        Quatro(
            if (rodada.usadoMs == 0L) Corpo else DestaqueClaro, rodada.usadoMs.toFloat() / LIVRE_MS, mmss(rodada.usadoMs),
            "Free · ${mmss(rodada.usadoMs)} of ${mmss(LIVRE_MS)} used\n${mmss(restante)} left",
        )
    }
    // De manhã quem manda nos sites é o Tourbillon: "Free" ou "Blocked" da rodada mentiria
    return if (manha == null) daRodada else daRodada.copy(cor = Apagado, linha = manha.texto)
}

@Composable
private fun CartaoDoCadeado(rodada: Rodada, agora: Long, ligado: Boolean, manha: Etapa?) {
    val (cor, fracao, centro, linha) = cadeado(rodada, agora, ligado, manha)
    Row(
        Modifier.fillMaxWidth().background(Cartao, MaterialTheme.shapes.medium).padding(Medida.dentroCartao),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Anel(fracao, cor, Modifier.fillMaxSize())
            Text(centro, color = Texto, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Instagram & YouTube", color = Texto, style = MaterialTheme.typography.titleMedium)
            Text(linha, color = Texto, fontSize = 16.sp)
            // Na manhã do Tourbillon, só se vê: não há o que pausar nem regra pra mudar aqui (o dono, 11-08)
            val ciclo = if (rodada.bloqueada(agora)) "The block keeps running." else "The ${LIVRE_MS / 60_000} minutes are paused."
            Text(if (ligado && manha != null) "Tourbillon morning routine. $ciclo" else "One leash for both", color = Corpo, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Anel(fracao: Float, cor: Color, modifier: Modifier) {
    Canvas(modifier) {
        val traco = 9.dp.toPx()
        val lado = size.minDimension - traco
        val canto = Offset((size.width - lado) / 2, (size.height - lado) / 2)
        drawArc(cor.copy(alpha = 0.18f), 0f, 360f, false, canto, Size(lado, lado), style = Stroke(traco))
        if (fracao > 0f) {
            drawArc(cor, -90f, 360f * fracao.coerceIn(0f, 1f), false, canto, Size(lado, lado), style = Stroke(traco, cap = StrokeCap.Round))
        }
    }
}

/** Uma seção de permissões; vazia, nem o título aparece. */
@Composable
private fun Permissoes(titulo: String, lista: List<Permissao>) {
    if (lista.isEmpty()) return
    Spacer(Modifier.height(Medida.antesDeSecao))
    Text(titulo, color = Apagado, style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(Medida.rotulo))
    for (p in lista) LinhaDePermissao(p)
}

@Composable
private fun LinhaDePermissao(p: Permissao) {
    // Dada, o leitor de tela lê a linha de uma vez; faltando, o botão continua separado
    Row(
        Modifier.semantics(mergeDescendants = p.ok) {}.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(p.nome, color = Texto, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(p.pra, color = Corpo, fontSize = 14.sp)
        }
        if (p.ok) {
            Text(
                "✓", color = Corpo, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString("Allowed") },
            )
        } else {
            val cores = if (p.essencial) coresCheias() else ButtonDefaults.textButtonColors()
            Button(onClick = p.abrir, colors = cores) { Text("Allow", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Aviso(texto: String) {
    Text(
        texto, color = Texto, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().background(Vermelho.copy(alpha = 0.18f), MaterialTheme.shapes.small).padding(12.dp),
    )
}
