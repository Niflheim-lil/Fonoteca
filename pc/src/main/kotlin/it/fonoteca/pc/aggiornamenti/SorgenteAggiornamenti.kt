package it.fonoteca.pc.aggiornamenti

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** Un file che arriva: i byte e la lunghezza dichiarata (-1 se non la si conosce). */
class FlussoInstallatore(val ingresso: InputStream, val lunghezza: Long, private val chiusura: Closeable = ingresso) : Closeable {
    override fun close() = chiusura.close()
}

/** Da dove si leggono la "risposta di GitHub" e l'installatore: GitHub vero, oppure una cartella di prova. */
interface SorgenteAggiornamenti {
    /** Il testo JSON di releases/latest. */
    fun ultimo(): String

    /** L'allegato all'indirizzo [url] della risposta. */
    fun apri(url: String): FlussoInstallatore
}

/**
 * GitHub (api.github.com/repos/.../releases/latest), con un client suo: queste richieste non sono di YouTube e non
 * passano dal Vigile. Un codice diverso da 2xx è un errore ("GitHub ha risposto 403"), come sul telefono.
 */
class SorgenteGitHub(private val indirizzo: String, private val client: OkHttpClient = CLIENT) : SorgenteAggiornamenti {
    override fun ultimo(): String =
        client.newCall(Request.Builder().url(indirizzo).header("Accept", "application/vnd.github+json").build()).execute().use {
            if (!it.isSuccessful) throw IOException("GitHub ha risposto ${it.code}")
            it.body.string()
        }

    override fun apri(url: String): FlussoInstallatore {
        val risposta = client.newCall(Request.Builder().url(url).build()).execute()
        if (!risposta.isSuccessful) { risposta.close(); throw IOException("GitHub ha risposto ${risposta.code}") }
        return FlussoInstallatore(risposta.body.byteStream(), risposta.body.contentLength(), risposta)
    }

    private companion object {
        /** L'installatore pesa decine di MB: si aspetta di più a leggere che a collegarsi. */
        val CLIENT: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        }
    }
}

/**
 * La sorgente di prova (-Dbrotify.aggiornamenti.prova=<cartella>, solo con i dati in una cartella di prova): latest.json
 * è la risposta di GitHub, l'installatore è il file della cartella con l'ultimo pezzo del suo indirizzo. Così in
 * Windows Sandbox l'aggiornamento si prova senza pubblicare niente.
 */
class SorgenteCartella(private val cartella: File) : SorgenteAggiornamenti {
    override fun ultimo(): String = File(cartella, "latest.json").readText()

    override fun apri(url: String): FlussoInstallatore {
        // Solo il nome: un indirizzo con "..\" non esce dalla cartella.
        val f = File(cartella, url.substringAfterLast('/').substringAfterLast('\\'))
        if (!f.isFile) throw IOException("nella cartella di prova manca ${f.name}")
        return FlussoInstallatore(f.inputStream(), f.length())
    }
}
