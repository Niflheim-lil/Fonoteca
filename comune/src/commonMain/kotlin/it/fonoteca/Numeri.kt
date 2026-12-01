package it.fonoteca

/**
 * Il numero con la parola giusta: "1 brano", "3 brani", "0 brani". Prima ovunque "1 brani" (riscontro della verifica
 * della patch 0.9). [uno] vale per uno solo, [tanti] per tutti gli altri numeri.
 */
fun conNumero(n: Int, uno: String, tanti: String): String = if (n == 1) "1 $uno" else "$n $tanti"
