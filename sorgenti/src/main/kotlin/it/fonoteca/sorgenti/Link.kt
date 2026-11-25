package it.fonoteca.sorgenti

import java.net.URI

/** Cosa c'è dietro un link incollato nella ricerca. */
sealed interface Collegamento {
    data class BranoYouTube(val videoId: String) : Collegamento
    data class PlaylistYouTube(val id: String) : Collegamento
    data class AlbumYouTube(val browseId: String) : Collegamento
    data class ArtistaYouTube(val channelId: String) : Collegamento
    data class SoundCloud(val url: String, val set: Boolean) : Collegamento
    data class Spotify(val tipo: String, val id: String) : Collegamento
}

object Link {
    private val idVideo = Regex("^[A-Za-z0-9_-]{11}$")

    /** Riconosce un link (anche con testo intorno, come quando si condivide da un'altra app). Null se non è un link noto. */
    fun riconosci(testo: String): Collegamento? {
        val url = Regex("https?://\\S+").find(testo.trim())?.value?.trimEnd('.', ',', ')') ?: return null
        val u = runCatching { URI(url) }.getOrNull() ?: return null
        val host = u.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        val percorso = u.path.orEmpty().trimEnd('/')
        val param = u.rawQuery.orEmpty().split("&").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()

        return when {
            host == "youtu.be" -> percorso.removePrefix("/").takeIf { it.matches(idVideo) }?.let(Collegamento::BranoYouTube)
            host == "youtube.com" || host == "music.youtube.com" -> when {
                percorso == "/watch" -> param["v"]?.takeIf { it.matches(idVideo) }?.let(Collegamento::BranoYouTube)
                    ?: param["list"]?.let(Collegamento::PlaylistYouTube)
                percorso.startsWith("/shorts/") -> percorso.removePrefix("/shorts/").takeIf { it.matches(idVideo) }?.let(Collegamento::BranoYouTube)
                percorso == "/playlist" -> param["list"]?.let(Collegamento::PlaylistYouTube)
                percorso.startsWith("/browse/MPREb") -> Collegamento.AlbumYouTube(percorso.removePrefix("/browse/"))
                percorso.startsWith("/channel/UC") -> Collegamento.ArtistaYouTube(percorso.removePrefix("/channel/"))
                else -> null
            }
            host == "soundcloud.com" || host == "on.soundcloud.com" -> {
                val parti = percorso.split("/").filter { it.isNotEmpty() }
                if (host == "on.soundcloud.com" && parti.size == 1) Collegamento.SoundCloud(url.substringBefore("?"), set = false)
                else if (parti.size >= 2) Collegamento.SoundCloud("https://soundcloud.com/" + parti.joinToString("/"), set = parti.getOrNull(1) == "sets")
                else null
            }
            host == "open.spotify.com" -> {
                val parti = percorso.split("/").filter { it.isNotEmpty() && !it.startsWith("intl-") }
                if (parti.size >= 2 && parti[0] in setOf("track", "album", "playlist", "artist")) Collegamento.Spotify(parti[0], parti[1]) else null
            }
            else -> null
        }
    }
}
