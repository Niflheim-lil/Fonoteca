package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Flussi
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.SoundCloud
import it.fonoteca.sorgenti.YouTubeMusic
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * Misura quanto ci mette FFmpeg al primo suono, aprendo e saltando, su YouTube e SoundCloud (HLS e MP3 progressivo),
 * con opzioni diverse. Serve a scegliere le opzioni del motore con i numeri (fase 0, 26/11).
 * gradlew :pc:run -PprincipaleBrotify=it.fonoteca.pc.suono.MisuraApertureKt
 */
fun main() {
    Rete.inizializza()
    fun misura(nome: String, url: String, daMs: Long, opzioni: List<String> = emptyList()): Long? {
        val d = Decodificatore(url, daMs, Rete.USER_AGENT_BROWSER, opzioniIngresso = opzioni)
        val limite = System.nanoTime() + 20_000_000_000L
        while (d.msAlPrimoSuono == null && !d.finito && System.nanoTime() < limite) Thread.sleep(5)
        val ms = d.msAlPrimoSuono
        println("%-58s %6s ms%s".format(nome, ms ?: "—", d.errore?.let { "  ERRORE $it" } ?: ""))
        d.close(); Thread.sleep(300)
        return ms
    }
    val veloce = listOf("-probesize", "65536", "-analyzeduration", "500000")

    val yt = YouTubeMusic(conAccount = false)
    val brano = yt.cercaBrani("Ho paura di uscire").first()
    val f = Flussi.youtube(brano.id)
    println("YouTube ${f.formato}, client ${Regex("[?&]c=([A-Z_]+)").find(f.url)?.groupValues?.get(1)}")
    listOf(0L, 60_000L, 150_000L).forEach { ms ->
        misura("YouTube da ${ms / 1000} s", f.url, ms)
        misura("YouTube da ${ms / 1000} s, analisi breve", f.url, ms, veloce)
    }

    val sc = SoundCloud().cercaBrani("lofi hip hop", 10).first { (it.durataSecondi ?: 0) in 100..400 }
    val info = StreamInfo.getInfo(ServiceList.SoundCloud, sc.id)
    println("SoundCloud \"${sc.titolo}\": " + info.audioStreams.joinToString { "${it.format?.name} ${it.averageBitrate}k ${it.deliveryMethod}" })
    info.audioStreams.filter { it.isUrl }.forEach { s ->
        val tipo = "${s.format?.name} ${if (s.deliveryMethod == DeliveryMethod.HLS) "HLS" else "progressivo"}"
        listOf(0L, 40_000L, 150_000L).forEach { ms ->
            misura("SoundCloud $tipo da ${ms / 1000} s", s.content, ms)
            if (s.deliveryMethod == DeliveryMethod.HLS) {
                misura("SoundCloud $tipo da ${ms / 1000} s, analisi breve", s.content, ms, veloce)
                misura("SoundCloud $tipo da ${ms / 1000} s, analisi breve + 1 connessione", s.content, ms, veloce + listOf("-http_persistent", "1", "-http_multiple", "0"))
            }
        }
    }
    System.exit(0)
}
