package io.github.luiz_nast.mistral

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * O celular ligou de novo, ou o app foi atualizado: o escudo, se estava ligado, volta sozinho. Sem a permissão da VPN
 * (outra VPN tomou o lugar), o próprio [Escudo] avisa, desliga e para. Com a VPN de outro app de pé, só o aviso, sem
 * tomar o lugar dela: o Android 15 também manda o BOOT_COMPLETED ao app parado à força quando ele é aberto.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Estado.carregar(ctx)
        if (!Estado.ligado.value || Escudo.rodando) return
        if (vpnDePe(ctx)) Notificacoes.avisarReligar(ctx) else Escudo.ligar(ctx)
    }
}
