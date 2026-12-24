package io.github.luiz_nast.mistral

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * O celular ligou de novo, ou o app foi atualizado: o escudo, se estava ligado, volta sozinho. Sem a permissão da VPN
 * (outra VPN tomou o lugar), o próprio [Escudo] avisa, desliga e para. O Android 15 também manda o BOOT_COMPLETED ao
 * app parado à força quando ele é aberto: com a VPN de outro app de pé, só o aviso, sem tomar o lugar dela.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Estado.carregar(ctx)
        if (!Estado.ligado.value || Escudo.rodando) return
        // Depois de uma atualização, a VPN de pé ainda pode ser a do próprio escudo, que acabou de cair
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && vpnDePe(ctx)) Notificacoes.avisarReligar(ctx) else Escudo.ligar(ctx)
    }
}
