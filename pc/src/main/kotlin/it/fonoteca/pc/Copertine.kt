package it.fonoteca.pc

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * Le copertine sul PC: lo stesso Coil del telefono (rete con OkHttp, registrata da sola), con la cache su disco in
 * %LOCALAPPDATA%\Brotify\copertine. L'ImageLoader si sceglie qui e non nel comune, che non lo configura mai.
 */
fun caricatoreCopertine(contesto: PlatformContext, cartella: File = File(cartellaCache(), "copertine")): ImageLoader =
    ImageLoader.Builder(contesto)
        .diskCache { DiskCache.Builder().directory(cartella.toOkioPath()).maxSizeBytes(256L * 1024 * 1024).build() }
        .build()
