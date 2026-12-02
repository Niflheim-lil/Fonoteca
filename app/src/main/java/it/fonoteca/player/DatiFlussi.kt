package it.fonoteca.player

import android.content.Context
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import it.fonoteca.sorgenti.Rete
import java.io.File
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Da dove arrivano i byte dei brani. Ogni indirizzo fonoteca:// si risolve nell'URL vero al momento di caricarlo
 * ([Risolutore]); i brani archiviati sono file locali, lo streaming va in rete passando da una cache su disco.
 *
 * La cache (P4c) è una sola per i due lettori: l'inizio del brano dopo lo carica la precarica e anche il lettore della
 * sessione, che finito di caricare il brano in ascolto comincia da solo il successivo; con la cache comune il secondo
 * lo legge dal disco invece di scaricarlo di nuovo. La chiave di un brano di YouTube non è il suo URL, che cambia a ogni
 * risoluzione, ma brano + formato ([Risolutore.chiaveCache]).
 */
object DatiFlussi {
    /** Circa 30 brani: oltre si tolgono quelli usati meno di recente. */
    private const val MASSIMO_BYTE = 150L * 1024 * 1024
    /**
     * I dati scritti diventano leggibili dall'altro lettore a pezzi di questa misura (con il pezzo predefinito di 5 MB
     * il primo MB caricato dalla precarica resterebbe invisibile finché la precarica non si ferma).
     */
    private const val FRAMMENTO_BYTE = 256L * 1024

    /** Una sola SimpleCache per processo e per cartella (una seconda sulla stessa cartella non si apre): non si chiude mai. */
    @Volatile private var cache: SimpleCache? = null

    private fun cache(ctx: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(File(ctx.cacheDir, "flussi"), LeastRecentlyUsedCacheEvictor(MASSIMO_BYTE), StandaloneDatabaseProvider(ctx))
            .also { cache = it }
    }

    /**
     * La fabbrica dei dati dei lettori. DefaultDataSource manda i file (brani archiviati) al disco senza cache e gli
     * indirizzi http alla cache, che scarica con OkHttp quello che non ha. Con [registra] (build di prova e di misura) i
     * byte scaricati e quelli letti dalla cache finiscono nel registro.
     */
    fun fabbrica(ctx: Context, registra: Boolean): DataSource.Factory {
        val c = cache(ctx.applicationContext)
        val rete = OkHttpDataSource.Factory(Rete.client).setUserAgent(Rete.USER_AGENT_BROWSER)
        val conCache = CacheDataSource.Factory()
            .setCache(c)
            .setUpstreamDataSourceFactory(rete)
            .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(c).setFragmentSize(FRAMMENTO_BYTE))
            // Un errore del disco non ferma il brano: si continua dalla rete.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        if (registra) { rete.setTransferListener(ContatoreRete); conCache.setEventListener(ContatoreRete) }
        return ResolvingDataSource.Factory(DefaultDataSource.Factory(ctx, conCache), Risolutore)
    }
}

/**
 * Byte dei brani (`adb logcat -s Dissolvenza`), solo nelle build di prova e di misura: una riga a ogni richiesta alla
 * rete chiusa (brano, punto di partenza, byte, totale da quando il processo è partito) e una per ogni lettura dalla cache.
 */
private object ContatoreRete : TransferListener, CacheDataSource.EventListener {
    private val inCorso = IdentityHashMap<DataSource, Long>()
    private val totale = AtomicLong()
    private val dallaCache = AtomicLong()

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) synchronized(inCorso) { inCorso[source] = 0L }
    }
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork) return
        synchronized(inCorso) { inCorso[source] = (inCorso[source] ?: 0L) + bytesTransferred }
        totale.addAndGet(bytesTransferred.toLong())
    }
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        val byte = synchronized(inCorso) { inCorso.remove(source) } ?: 0L
        val nome = dataSpec.key ?: "${dataSpec.uri.host}/${dataSpec.uri.lastPathSegment?.take(24)}"
        Log.d("Dissolvenza", "RETE $nome da ${dataSpec.position}: $byte byte (totale ${totale.get()})")
    }

    override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
        Log.d("Dissolvenza", "CACHE letti $cachedBytesRead byte (totale ${dallaCache.addAndGet(cachedBytesRead)}, cache di ${cacheSizeBytes / 1024} KB)")
    }
    override fun onCacheIgnored(reason: Int) {
        Log.d("Dissolvenza", "CACHE ignorata (motivo $reason)")
    }
}
