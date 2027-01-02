// A tela que aparece por cima do app bloqueado (Instagram ou YouTube) quando ele está na frente, pra tirar a pessoa de
// lá de verdade (nada de internet cortada). É o que o Maverick do computador faz (a "Cover"). Usa a permissão
// "Aparecer sobre outros apps" (SYSTEM_ALERT_WINDOW), que é diferente de acessibilidade: o Nubank não implica com ela.
//
// No meio, um carrossel: os carros muito luxuosos (CARROS) e as fotos que o dono pôs da galeria (Fotos), só a imagem,
// sem texto embaixo. Fora da foto, o aviso e o botão que leva pra tela inicial. Enquanto ela está na tela, toca uma música
// aleatória da biblioteca dividida com o Tourbillon (Musicas), começando em 35% do volume de mídia, e outra
// quando acaba; o volume de antes volta quando a tela some, se a pessoa não mexeu (o dono, 10-31).
package io.github.luiz_nast.mistral

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

class Cobertura(private val ctx: Context, private val aoUsarNavegador: () -> Unit = {}) {
    private val janelas = ctx.getSystemService(WindowManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var vista: View? = null
    private var foto: ImageView? = null
    private var titulo: TextView? = null
    private var linha: TextView? = null
    private var hora: TextView? = null
    private var botaoNavegador: Button? = null
    private var navegadorNaTela: String? = null // o navegador na frente, se o site está nele (não no app)

    /** As fotos desta vez (carros e galeria, embaralhadas) e a que está na tela. */
    private var fotos: List<Any> = emptyList()
    private var indice = 0

    private var tocador: MediaPlayer? = null
    private var somAtual: String? = null
    private var vez = 0 // cada vez que a tela aparece; uma música que chega atrasada de outra vez é jogada fora
    private var erros = 0
    private var volumeAntes: Int? = null // o volume de mídia de antes da música, pra devolver
    private var volumeAlvo: Int? = null // o que a música pôs: se a pessoa mexeu depois, o dela fica
    private var foco: AudioFocusRequest? = null
    private var emPausa = false // uma ligação ou um alarme está com o som: a música que abrir agora espera o foco voltar

    /** A próxima foto do carrossel, a cada [TROCA_MS], com um esmaecer rápido. */
    private val trocar = object : Runnable {
        override fun run() {
            val f = foto ?: return
            indice = (indice + 1) % fotos.size
            val proxima = fotos[indice]
            thread(name = "foto") {
                val imagem = abrirFoto(proxima)
                handler.post {
                    if (foto !== f) return@post // a tela sumiu enquanto a foto abria
                    f.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
                        f.setImageDrawable(imagem)
                        f.animate().alpha(1f).setDuration(FADE_MS).start()
                    }.start()
                }
            }
            handler.postDelayed(this, TROCA_MS)
        }
    }

    /**
     * Mostra (ou atualiza) a tela por cima pro [site] bloqueado até [ate] (epoch, ms), ou trancado pela atividade do
     * Tourbillon ([naAtividade]: sem hora, abre quando ela acabar). Sem a permissão, não faz nada.
     */
    fun mostrar(site: Site, ate: Long, navegador: String? = null, naAtividade: Boolean = false) {
        if (!Settings.canDrawOverlays(ctx)) return
        if (vista == null) {
            criar()
            if (vista == null) return
            handler.postDelayed(trocar, TROCA_MS)
            tocarMusica()
        }
        navegadorNaTela = navegador
        botaoNavegador?.visibility = if (navegador != null) View.VISIBLE else View.GONE
        titulo?.escrever("▬ ${site.nome} blocked")
        titulo?.contentDescription = "${site.nome} blocked"
        linha?.escrever(if (naAtividade) "FREE AFTER" else "FREE AT")
        hora?.escrever(if (naAtividade) "Tourbillon" else "%tR".format(ate))
        hora?.textSize = if (naAtividade) 32f else 48f // o nome não cabe no tamanho da hora com a letra grande
    }

    /** [mostrar] roda a cada segundo: o mesmo texto de novo refaria o layout da janela. */
    private fun TextView.escrever(novo: String) {
        if (text.toString() != novo) text = novo
    }

    /** Tira a tela, se estiver aparecendo; a música para e o volume de antes volta. */
    fun esconder() {
        val v = vista ?: return
        vista = null
        foto = null
        titulo = null
        linha = null
        hora = null
        botaoNavegador = null
        navegadorNaTela = null
        handler.removeCallbacks(trocar)
        pararMusica()
        runCatching { janelas.removeView(v) }
    }

    /** A imagem de um carro (Int) ou de uma foto da galeria (File); null se a foto foi apagada. */
    private fun abrirFoto(qual: Any): Drawable? = runCatching {
        if (qual is Int) ctx.getDrawable(qual) else Drawable.createFromPath((qual as File).path)
    }.getOrNull()

    private fun criar() {
        Fotos.carregar(ctx)
        fotos = (CARROS + Fotos.lista.value).shuffled()
        indice = 0
        foto = ImageView(ctx).apply {
            adjustViewBounds = true // a foto inteira, na largura toda; sem caber, encolhe
        }
        val quadro = FrameLayout(ctx).apply { addView(foto, FrameLayout.LayoutParams(-1, -2)) }
        fun texto(tamanho: Float, peso: Int) = TextView(ctx).apply {
            textSize = tamanho
            typeface = Typeface.create(Typeface.DEFAULT, peso, false)
            setTextColor(Texto.toArgb())
            gravity = Gravity.CENTER
        }
        titulo = texto(28f, 900)
        linha = texto(13f, 700).apply {
            setPadding(0, dp(16), 0, 0)
            setTextColor(Corpo.toArgb())
        }
        hora = texto(48f, 900)
        // Só no navegador: usar o navegador pra outra coisa (o dono, 10-31: sem isto, depois do limite era difícil usar o Chrome)
        botaoNavegador = botao("Browse something else", cheio = false) { usarONavegador() }.apply { visibility = View.GONE }
        val coluna = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(titulo)
            addView(linha)
            addView(hora)
            addView(botao("Go home", cheio = true) { paraOInicio() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
            addView(botaoNavegador, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        }
        val rolagem = ScrollView(ctx).apply { addView(coluna) } // deitado com letra enorme, a coluna não cabe
        val tela = LinearLayout(ctx).apply {
            addView(quadro)
            addView(rolagem)
        }
        // Em pé, uma coluna no centro; deitado, a foto na metade esquerda e o resto na direita. Nada por cima da foto
        fun arrumar(c: Configuration) {
            val deitada = c.orientation == Configuration.ORIENTATION_LANDSCAPE
            val largura = if (deitada) c.screenWidthDp / 2 else c.screenWidthDp
            tela.orientation = if (deitada) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            tela.gravity = Gravity.CENTER
            tela.layoutParams = FrameLayout.LayoutParams(-1, if (deitada) -1 else -2, Gravity.CENTER)
            quadro.layoutParams = if (deitada) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, -2, 1f)
            rolagem.layoutParams = if (deitada) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2)
            // Em pé, o quadro tem a altura do carro mais alto (4:3) e a foto encosta embaixo: os botões não pulam a cada troca
            quadro.minimumHeight = if (deitada) 0 else dp(largura * 3 / 4)
            (foto?.layoutParams as FrameLayout.LayoutParams).gravity = if (deitada) Gravity.CENTER else Gravity.BOTTOM
            val lado = dp(maxOf(20, (largura - 360) / 2))
            coluna.setPadding(lado, if (deitada) 0 else dp(24), lado, 0)
        }
        val raiz = object : FrameLayout(ctx) {
            override fun onConfigurationChanged(c: Configuration) = arrumar(c)
        }.apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true // consome os toques: nada passa pro app atrás
            setPadding(0, dp(40), 0, dp(40)) // a foto não entra embaixo das barras do sistema
            addView(tela)
        }
        arrumar(ctx.resources.configuration)
        foto?.setImageDrawable(abrirFoto(fotos[indice]))
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Não rouba o foco do teclado, mas recebe os toques (o fundo os consome); por cima das barras do sistema
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        ).apply {
            // Sem isto o app bloqueado aparece embaixo da barra de navegação e, deitado, ao lado do furo da câmera
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
        runCatching { janelas.addView(raiz, params) }
            .onSuccess { vista = raiz }
            .onFailure { Log.w(TAG, "Tela de bloqueio: o Android não deixou mostrar", it) }
    }

    private fun botao(texto: String, cheio: Boolean, aoTocar: () -> Unit) = Button(ctx).apply {
        fun forma(cor: Int) = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            setColor(cor)
        }
        text = texto
        isAllCaps = false
        textSize = if (cheio) 16f else 14f
        typeface = Typeface.create(Typeface.DEFAULT, if (cheio) 700 else 500, false)
        maxLines = 2
        setTextColor(Texto.toArgb())
        minHeight = dp(48)
        val fundo = forma(if (cheio) Destaque.toArgb() else Color.TRANSPARENT)
        if (!cheio) fundo.setStroke(dp(1), Apagado.toArgb())
        // A máscara é opaca: com a forma transparente, o toque não apareceria
        background = RippleDrawable(ColorStateList.valueOf(Texto.copy(alpha = 0.25f).toArgb()), fundo, forma(Color.WHITE))
        setPadding(dp(24), dp(12), dp(24), dp(12))
        setOnClickListener { aoTocar() }
    }

    /**
     * Começa a música: pega o foco de áudio (o app de trás pausa, mesmo sem nenhuma música pra tocar), põe o volume de
     * mídia em 35% e toca um som aleatório da biblioteca. Numa ligação (sem o foco), nada de música nem de volume mexido.
     * A lista vem do Tourbillon, que pode estar dormindo: é lida fora da linha principal.
     */
    private fun tocarMusica() {
        val estaVez = ++vez
        erros = 0
        emPausa = false
        // Uma ligação ou um alarme tomando o som: a música pausa; perdeu de vez, para
        val pedido = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(atributos())
            .setOnAudioFocusChangeListener({ mudanca ->
                when (mudanca) {
                    AudioManager.AUDIOFOCUS_LOSS -> pararMusica()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        emPausa = true
                        runCatching { tocador?.pause() }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        emPausa = false
                        runCatching { tocador?.start() }
                    }
                }
            }, handler)
            .build()
        if (audio.requestAudioFocus(pedido) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.i(TAG, "Tela de bloqueio: sem o foco de áudio (ligação?), sem música")
            return
        }
        foco = pedido
        thread(name = "musica") {
            val nomes = Musicas.listar(ctx).orEmpty()
            handler.post { if (estaVez == vez && vista != null) comecar(nomes) }
        }
    }

    private fun comecar(nomes: List<String>) {
        if (nomes.isEmpty()) {
            Log.i(TAG, "Tela de bloqueio: biblioteca de sons vazia (ou sem o Tourbillon), sem música")
            return
        }
        val atual = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val alvo = volumeDaMusica(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        if (alvo != atual) {
            volumeAntes = atual
            volumeAlvo = alvo
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, alvo, 0) }
        }
        tocarProximo(nomes)
    }

    /** Toca um som sorteado; quando acaba, outro. Um som que não abre conta como erro; 3 seguidos, a música para. */
    private fun tocarProximo(nomes: List<String>) {
        if (vista == null || foco == null) return
        if (erros >= 3) {
            Log.w(TAG, "Tela de bloqueio: 3 sons seguidos não tocaram, sem música desta vez")
            return
        }
        val nome = sortearSom(nomes, somAtual) ?: return
        somAtual = nome
        tocador?.release()
        tocador = null
        val estaVez = vez
        thread(name = "musica") {
            val arquivo = Musicas.abrir(ctx, nome)
            handler.post {
                if (estaVez != vez || vista == null) {
                    arquivo?.close()
                    return@post
                }
                val mp = MediaPlayer()
                val tocou = runCatching {
                    checkNotNull(arquivo) { "sem o arquivo" }.use { mp.setDataSource(it.fileDescriptor) }
                    mp.setAudioAttributes(atributos())
                    mp.setOnCompletionListener {
                        // Acabou quase na hora (arquivo quebrado): conta como erro, pra não girar sem parar
                        if (it.currentPosition < 2_000) erros++ else erros = 0
                        handler.postDelayed({ if (tocador === it) tocarProximo(nomes) }, 500)
                    }
                    mp.setOnErrorListener { _, _, _ ->
                        erros++
                        tocarProximo(nomes)
                        true
                    }
                    mp.prepare()
                    if (!emPausa) mp.start()
                }.onFailure { Log.w(TAG, "Tela de bloqueio: $nome não tocou", it) }.isSuccess
                if (tocou) {
                    tocador = mp
                    Log.i(TAG, "Tela de bloqueio: tocando $nome")
                } else {
                    mp.release()
                    erros++
                    tocarProximo(nomes)
                }
            }
        }
    }

    /** A música para (a tela sumiu) e o volume e o foco de áudio voltam como estavam. */
    private fun pararMusica() {
        vez++
        tocador?.let { runCatching { it.stop() }; it.release() }
        tocador = null
        somAtual = null
        val antes = volumeAntes
        // Só se o volume ainda é o que a música pôs: se a pessoa mexeu (ou trocou pro fone), o dela fica
        if (antes != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == volumeAlvo) {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, antes, 0) }
        }
        volumeAntes = null
        volumeAlvo = null
        foco?.let { audio.abandonAudioFocusRequest(it) }
        foco = null
    }

    private fun atributos(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    /** Vai pra tela inicial (tira o app bloqueado da frente). A tela por cima some no próximo tique, porque o app saiu da frente. */
    private fun paraOInicio() {
        val inicio = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(inicio) }
    }

    /**
     * Abre uma página em branco do Google no navegador da frente (uma aba nova) e deixa de contar o site que estava
     * nele: a tela some, e a pessoa usa o navegador à vontade. Voltar pra aba do site bloqueado traz a tela de novo
     * (o site é pedido outra vez). Um vídeo que siga tocando em outra aba pode trazer a tela de volta: feche essa aba.
     */
    private fun usarONavegador() {
        val pacote = navegadorNaTela ?: return
        aoUsarNavegador()
        val pagina = Intent(Intent.ACTION_VIEW, "https://www.google.com".toUri())
            .setPackage(pacote)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(pagina) }.onFailure { Log.w(TAG, "Tela de bloqueio: o navegador não abriu a página nova", it) }
        esconder()
    }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    private companion object {
        /** De quanto em quanto tempo o carrossel troca de foto, e o esmaecer da troca. */
        const val TROCA_MS = 5_000L
        const val FADE_MS = 350L
    }
}
