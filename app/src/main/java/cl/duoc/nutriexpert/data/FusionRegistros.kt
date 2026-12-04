package cl.duoc.nutriexpert.data

import java.util.UUID

// Decide cómo mezclar los registros del servidor con los del teléfono sin perder datos.
// Son funciones puras (sin Room ni Retrofit): se prueban con JUnit.
object FusionRegistros {

    // Devuelve solo las filas que hay que escribir en Room (id = 0 → insertar, si no → reemplazar).
    fun cambios(locales: List<RegistroTerreno>, remotos: List<RegistroTerreno>): List<RegistroTerreno> {
        val remotoPorUuid = remotos.associateBy { it.uuid }
        val uuidLocales = locales.map { it.uuid }.toSet()

        val nuevos = remotos.filter { it.uuid !in uuidLocales && !it.eliminado }
        val existentes = locales.mapNotNull { resolver(it, remotoPorUuid[it.uuid]) }
        return nuevos + existentes
    }

    // null = no hay nada que cambiar en el teléfono.
    private fun resolver(local: RegistroTerreno, remoto: RegistroTerreno?): RegistroTerreno? = when {
        // Tiene cambios sin enviar: nunca se pisa. Se resuelve al subirlo.
        !local.sincronizado -> null

        // El servidor no lo tiene. Como allá nada se borra de verdad, le falta (por ejemplo,
        // se reinició su base): se vuelve a enviar en vez de quitarlo del teléfono.
        remoto == null ->
            if (local.eliminado) null
            else local.copy(sincronizado = false, idServidor = null, version = 0)

        // Otro teléfono lo cambió o lo eliminó: se toma lo del servidor. La foto solo existe aquí.
        remoto.version > local.version ->
            remoto.copy(id = local.id, fotoUri = local.fotoUri, cambios = local.cambios)

        // El servidor volvió a una versión anterior (se restauró un respaldo): se le reenvía la de aquí.
        remoto.version < local.version ->
            local.copy(sincronizado = false, idServidor = remoto.idServidor, version = remoto.version)

        // Se borró aquí antes de saber que el servidor ya lo tenía: falta avisarle.
        local.eliminado && !remoto.eliminado ->
            local.copy(sincronizado = false, idServidor = remoto.idServidor)

        else -> null
    }

    // Copia con identidad propia para guardar una edición que chocó con la de otro teléfono.
    fun copiaDe(original: RegistroTerreno): RegistroTerreno = original.copy(
        id = 0,
        uuid = UUID.randomUUID().toString(),
        lote = if (original.lote.endsWith(MARCA_COPIA)) original.lote else original.lote + MARCA_COPIA,
        idServidor = null,
        version = 0,
        sincronizado = false,
        cambios = 0
    )

    private const val MARCA_COPIA = " (copia)"
}
