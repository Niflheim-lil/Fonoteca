package it.fonoteca.pc.scatti

import it.fonoteca.playlist.FonteBraniPlaylist
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte

/**
 * La ricerca e i consigli della pagina di una playlist propria nelle foto e nelle prove (S3), senza rete: sempre gli
 * stessi brani finti. Nella radio c'è anche "Fuoco" di Ennio Morricone, già nella playlist di prova: non deve comparire
 * fra i consigli.
 */
object BraniPerPlaylistFinti : FonteBraniPlaylist {
    private fun finto(n: Int, titolo: String, artista: String, album: String?, fonte: Fonte = Fonte.YOUTUBE_MUSIC) = Brano(
        fonte, if (fonte == Fonte.SOUNDCLOUD) "https://soundcloud.com/finto/$n" else "pl$n", titolo, listOf(artista), album,
        170 + n * 11, "finto://copertina/pl$n", albumId = album?.let { "MPREbpl$n" },
    )

    private val trovati = listOf(
        finto(1, "Strada di notte", "Le Antenne", "Onde medie"),
        finto(2, "Strade bagnate", "Ruggine", "Ferro vecchio"),
        finto(3, "La strada del ritorno", "I Segnali Lontani", "Onde corte"),
        finto(4, "Strada statale", "Cromo", "Riflessi"),
        finto(5, "Strada (dal vivo)", "Le Antenne", null),
    )
    private val soloSoundCloud = listOf(finto(6, "Strada nuova (demo)", "Ruggine", null, Fonte.SOUNDCLOUD))

    private val radio = listOf(
        finto(10, "Luce lontana", "Le Antenne", "Onde medie"),
        Brano(Fonte.YOUTUBE_MUSIC, "prova9", "Fuoco", listOf("Ennio Morricone"), null, 200, "finto://copertina/prova9"),
        finto(11, "Vetro e neon", "Cromo", "Riflessi"),
        finto(12, "Rumore di fondo", "Ruggine", "Ferro vecchio"),
        finto(13, "Canale 9", "I Segnali Lontani", "Onde corte"),
        finto(14, "Ultima corsa", "Le Antenne", "Onde medie"),
        finto(15, "Specchi", "Cromo", "Riflessi"),
        finto(16, "Carta da zucchero", "Marea", "Sale"),
        finto(17, "Due di notte", "Ruggine", "Ferro vecchio"),
        finto(18, "Antenna sul tetto", "Marea", "Sale"),
        finto(19, "Ritorno a casa", "I Segnali Lontani", "Onde corte"),
    )

    override suspend fun braniYouTube(testo: String): List<Brano> = trovati
    override suspend fun braniSoundCloud(testo: String): List<Brano> = soloSoundCloud
    override suspend fun radio(seme: Brano): List<Brano> = radio
}
