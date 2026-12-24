// A plaquinha flutuante do tempo, igual à do Maverick do computador: enquanto o Instagram ou o YouTube está na frente
// (e ainda não bloqueou), um selo pequeno mostra quanto dos 7 min já foi e quanto falta, com a borda indo do cinza à
// ferrugem conforme enche. Dá pra arrastar pra qualquer canto (o dono, 10-31), e ele lembra onde ficou. Usa a mesma
// permissão da tela de bloqueio ("Aparecer sobre outros apps"), não é acessibilidade. Só sobre o Instagram e o YouTube
// (o escudo só manda mostrar quando um deles está na frente): nunca sobre banco ou outro app.
package io.github.luiz_nast.mistral

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

class Medidor(private val ctx: Context) {
    private val janelas = ctx.getSystemService(WindowManager::class.java)
    private val prefs = ctx.getSharedPreferences("medidor", Context.MODE_PRIVATE)
    private var selo: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    /** Mostra (ou atualiza) o selo pro [site] na frente: [usadoMs] de [totalMs]. Sem a permissão, não faz nada. */
    fun mostrar(site: Site, usadoMs: Long, totalMs: Long) {
        if (!Settings.canDrawOverlays(ctx)) return
        if (selo == null) criar()
        val fracao = if (totalMs > 0) usadoMs.toFloat() / totalMs else 0f
        val cor = when {
            fracao < 0.6f -> Corpo
            fracao < 0.85f -> DestaqueClaro
            else -> Vermelho
        }
        selo?.apply {
            text = "${site.nome}  ${mmss(usadoMs)} / ${mmss(totalMs)}"
            (background as? GradientDrawable)?.setStroke(dp(1.5f), cor.toArgb())
        }
    }

    /** Tira o selo, se estiver aparecendo (a posição onde ele foi largado fica guardada). */
    fun esconder() {
        val v = selo ?: return
        selo = null
        params = null
        runCatching { janelas.removeView(v) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun criar() {
        val t = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Texto.toArgb()) // só a borda muda de cor: a ferrugem no texto não dá contraste
            setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
            background = GradientDrawable().apply {
                cornerRadius = dp(20f).toFloat()
                setColor(Fundo.copy(alpha = 0.9f).toArgb()) // fundo escuro quase opaco
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Pega toque só nele mesmo (pra arrastar); não rouba o foco do teclado. O resto da tela segue livre
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val largura = ctx.resources.displayMetrics.widthPixels
            x = prefs.getInt("x", (largura - dp(170f)) / 2).coerceAtLeast(0)
            y = prefs.getInt("y", dp(72f))
        }
        params = lp
        t.setOnTouchListener(arrastar())
        runCatching { janelas.addView(t, lp) }.onSuccess { selo = t }
    }

    /** Arrasta o selo: a janela segue o dedo; ao soltar, a posição fica guardada. Um toque parado não faz nada (é só mostrador). */
    private fun arrastar(): View.OnTouchListener {
        var baseX = 0
        var baseY = 0
        var toqueX = 0f
        var toqueY = 0f
        return View.OnTouchListener { v, e ->
            val lp = params ?: return@OnTouchListener false
            val m = ctx.resources.displayMetrics
            val maxX = (m.widthPixels - v.width).coerceAtLeast(0)
            val maxY = (m.heightPixels - v.height).coerceAtLeast(0)
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    // Girada a tela, a posição guardada pode cair fora dela: o arrasto parte de onde o selo aparece
                    baseX = lp.x.coerceIn(0, maxX)
                    baseY = lp.y.coerceIn(0, maxY)
                    toqueX = e.rawX
                    toqueY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (baseX + (e.rawX - toqueX).toInt()).coerceIn(0, maxX)
                    lp.y = (baseY + (e.rawY - toqueY).toInt()).coerceIn(0, maxY)
                    runCatching { janelas.updateViewLayout(v, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(e.rawX - toqueX) > dp(4f) || abs(e.rawY - toqueY) > dp(4f)) {
                        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(v: Float): Int =
        (v * ctx.resources.displayMetrics.density).toInt()
}
