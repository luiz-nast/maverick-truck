// As cores, os tamanhos de texto, os raios e os espaços do app num lugar só: mudar uma medida é mudar uma linha.
// A mesma escala do Tourbillon Alarm e do Chiron (11-07), pra os três apps terem a mesma proporção.
package io.github.luiz_nast.mistral

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// A paleta dos quatro projetos do dono (11-02): 0B0E12, 27313A, 4E5158, 7B848C, 949AA0, 8F2E1D; mais dois tons derivados
// do vermelho-ferrugem (plaquinha e bloqueado) e um branco-gelo pros títulos
internal val Fundo = Color(0xFF0B0E12)
internal val Cartao = Color(0xFF27313A)
internal val Destaque = Color(0xFF8F2E1D) // preenchimento (botões)
internal val DestaqueClaro = Color(0xFFC4472E) // a borda da plaquinha; texto não, o contraste não chega a 4,5
internal val Vermelho = Color(0xFFE0654A) // perigo, bloqueado
internal val Corpo = Color(0xFF949AA0) // texto secundário
internal val Apagado = Color(0xFF7B848C) // legenda e rótulo de seção
internal val Texto = Color(0xFFECEEF0)

// Os textos: título de tela 28, diálogo 22, cartão 18, corpo 16, secundário 14, legenda 12, rótulo 13 em CAIXA ALTA
private val base = Typography()
val Tipo = Typography(
    // LineBreak.Heading: não deixa uma palavra sozinha na última linha
    bodyLarge = base.bodyLarge.copy(lineBreak = LineBreak.Heading),
    bodyMedium = base.bodyMedium.copy(lineBreak = LineBreak.Heading),
    headlineMedium = base.headlineMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.Black),
    headlineSmall = base.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Black), // título do AlertDialog
    titleMedium = base.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    labelMedium = base.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
)

// Cartão 20; campo, aviso e miniatura 12
val Formas = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp))

/** Os espaços. */
object Medida {
    val tela = 20.dp; val entreCartoes = 12.dp; val dentroCartao = 16.dp
    val antesDeSecao = 28.dp; val rotulo = 12.dp; val botao = 56.dp
}
