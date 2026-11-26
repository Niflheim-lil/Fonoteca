package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.importa.ImportaSpotify
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Solo variante "misura": prova di carico dell'importazione da Spotify (compito 20) con 2000 piaciuti VERI.
 * Raccoglie brani veri da YouTube Music (ricerche per artista), scrive uno zip nel formato di Spotify
 * (YourLibrary.json, Playlist1.json, StreamingHistory_music_0.json) e avvia l'importazione.
 * adb shell am broadcast -n it.fonoteca.misura/it.fonoteca.misura.SeminaSpotify --ei quanti 2000
 */
class SeminaSpotify : BroadcastReceiver() {
    private val artisti = listOf(
        "salmo", "lucio dalla", "maneskin", "marracash", "franco battiato", "pino daniele", "vasco rossi", "ligabue",
        "fabrizio de andre", "lucio battisti", "mina", "adriano celentano", "zucchero", "eros ramazzotti", "laura pausini",
        "tiziano ferro", "jovanotti", "negramaro", "subsonica", "afterhours", "baustelle", "calcutta", "tommaso paradiso",
        "thegiornalisti", "cesare cremonini", "max pezzali", "883", "gemitaiz", "madman", "noyz narcos", "fabri fibra",
        "guè", "sfera ebbasta", "lazza", "ultimo", "mahmood", "blanco", "elodie", "annalisa", "geolier", "tedua",
        "caparezza", "articolo 31", "j-ax", "frankie hi-nrg", "neffa", "daniele silvestri", "niccolò fabi", "max gazzè",
        "carmen consoli", "elisa", "giorgia", "gianna nannini", "loredana bertè", "renato zero", "claudio baglioni",
        "antonello venditti", "francesco de gregori", "rino gaetano", "paolo conte", "fred buscaglione", "domenico modugno",
        "the beatles", "queen", "pink floyd", "led zeppelin", "the rolling stones", "david bowie", "radiohead", "coldplay",
        "u2", "nirvana", "foo fighters", "red hot chili peppers", "arctic monkeys", "the strokes", "oasis", "blur",
        "daft punk", "massive attack", "portishead", "bjork", "kendrick lamar", "kanye west", "eminem", "drake",
        "the weeknd", "beyonce", "rihanna", "adele", "taylor swift", "billie eilish", "dua lipa", "ed sheeran",
        "bruno mars", "michael jackson", "prince", "stevie wonder", "marvin gaye", "aretha franklin", "bob marley",
        "bob dylan", "leonard cohen", "johnny cash", "elvis presley", "frank sinatra", "miles davis", "john coltrane",
        "ac dc", "metallica", "iron maiden", "black sabbath", "deep purple", "the doors", "jimi hendrix", "the clash",
        "ramones", "the cure", "depeche mode", "new order", "joy division", "the smiths", "tame impala", "justice",
    )

    override fun onReceive(context: Context, intent: Intent) {
        val quanti = intent.getIntExtra("quanti", 2000)
        val app = context.applicationContext as FonotecaApp
        app.ambito.launch {
            runCatching {
                val ytm = YouTubeMusic()
                val insieme = Semaphore(4)
                val trovati = coroutineScope {
                    artisti.map { a -> async { insieme.withPermit { runCatching { ytm.cercaBrani(a) }.getOrDefault(emptyList()) } } }.awaitAll()
                }.flatten().distinctBy { "${it.titolo.lowercase()}|${it.artisti.firstOrNull()?.lowercase()}" }.take(quanti)
                Log.i("Carico", "Raccolti ${trovati.size} brani veri per lo zip di prova")
                val zip = File(context.cacheDir, "spotify-prova.zip")
                scriviZip(zip, trovati)
                ImportaSpotify.daZip(context, Uri.fromFile(zip))
                Log.i("Carico", "Importazione di prova avviata: ${trovati.size} piaciuti")
            }.onFailure { Log.w("Carico", "Semina Spotify non riuscita", it) }
        }
    }

    private fun voce(b: Brano) = buildJsonObject {
        put("artist", b.artisti.firstOrNull().orEmpty()); put("album", b.album.orEmpty()); put("track", b.titolo); put("uri", "spotify:track:prova${b.id}")
    }

    private fun scriviZip(f: File, brani: List<Brano>) {
        val libreria = buildJsonObject {
            putJsonArray("tracks") { brani.forEach { add(voce(it)) } }
            putJsonArray("albums") {}
        }
        val playlist = buildJsonObject {
            putJsonArray("playlists") {
                brani.chunked(100).take(3).forEachIndexed { i, l ->
                    addJsonObject {
                        put("name", "Prova ${i + 1}")
                        putJsonArray("items") {
                            l.forEach { b ->
                                addJsonObject {
                                    putJsonObject("track") { put("trackName", b.titolo); put("artistName", b.artisti.firstOrNull().orEmpty()); put("albumName", b.album.orEmpty()); put("trackUri", "spotify:track:prova${b.id}") }
                                }
                            }
                        }
                    }
                }
            }
        }
        val giorno = 86_400_000L
        val adesso = System.currentTimeMillis()
        val cronologia = buildJsonArray {
            brani.take(50).forEachIndexed { i, b ->
                repeat(10 - i / 6) { k ->
                    addJsonObject {
                        put("endTime", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(adesso - (k * 3 + i % 5) * giorno)))
                        put("artistName", b.artisti.firstOrNull().orEmpty()); put("trackName", b.titolo); put("msPlayed", 150_000)
                    }
                }
            }
        }
        ZipOutputStream(f.outputStream()).use { z ->
            fun file(n: String, t: String) { z.putNextEntry(ZipEntry("Spotify Account Data/$n")); z.write(t.toByteArray()); z.closeEntry() }
            file("YourLibrary.json", libreria.toString())
            file("Playlist1.json", playlist.toString())
            file("StreamingHistory_music_0.json", cronologia.toString())
        }
    }
}
