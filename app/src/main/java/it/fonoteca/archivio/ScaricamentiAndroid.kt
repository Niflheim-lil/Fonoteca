package it.fonoteca.archivio

import android.app.Application
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.flow.Flow

/**
 * Gli scaricamenti del telefono per le schermate comuni: passano all'Archivio di sempre con l'applicationContext, lo
 * stesso che l'Archivio usa già al suo interno (FonotecaApp e WorkManager).
 */
class ScaricamentiAndroid(private val app: Application) : Scaricamenti {
    override fun archivia(brani: List<Brano>) = Archivio.archivia(app, brani)
    override fun togli(chiave: String) = Archivio.togli(app, chiave)
    override fun stato(): Flow<StatoLavoro> = Archivio.stato(app)
    override fun riprovaMancanti() = Archivio.avviaLavoro(app, sostituisci = true)
}
