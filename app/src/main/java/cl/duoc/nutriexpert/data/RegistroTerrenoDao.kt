package cl.duoc.nutriexpert.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RegistroTerrenoDao {
    @Insert
    suspend fun insertar(registro: RegistroTerreno): Long

    @Update
    suspend fun reemplazar(registro: RegistroTerreno)

    @Query("SELECT * FROM registros_terreno WHERE eliminado = 0 ORDER BY creadoEn DESC")
    fun observar(): Flow<List<RegistroTerreno>>

    // Los que faltan por enviar a ms-registros: nuevos, editados y eliminados.
    @Query("SELECT * FROM registros_terreno WHERE sincronizado = 0 AND usuarioId > 0 ORDER BY creadoEn")
    suspend fun pendientes(): List<RegistroTerreno>

    // Todos los del usuario, también los eliminados: se usa para mezclar con el servidor.
    @Query("SELECT * FROM registros_terreno WHERE usuarioId = :usuarioId")
    suspend fun deUsuario(usuarioId: Long): List<RegistroTerreno>

    @Query("SELECT * FROM registros_terreno WHERE id = :id LIMIT 1")
    suspend fun buscar(id: Long): RegistroTerreno?

    // Edición: cambia los datos y lo deja pendiente. No toca la version: así el servidor
    // sabe sobre qué versión se hizo el cambio.
    @Query(
        "UPDATE registros_terreno SET lote = :lote, metaRendimiento = :meta, eficienciaRiego = :eficiencia, " +
            "n = :n, p2o5 = :p2o5, k2o = :k2o, cao = :cao, mgo = :mgo, " +
            "sincronizado = 0, cambios = cambios + 1 WHERE id = :id"
    )
    suspend fun actualizar(
        id: Long, lote: String, meta: Double, eficiencia: Double,
        n: Double, p2o5: Double, k2o: Double, cao: Double, mgo: Double
    )

    // Deja de verse en la app, pero la fila se conserva. Queda pendiente de avisar al servidor.
    @Query("UPDATE registros_terreno SET eliminado = 1, sincronizado = 0, cambios = cambios + 1 WHERE id = :id")
    suspend fun marcarEliminado(id: Long)

    // El servidor confirmó el envío. Si se editó mientras viajaba (cambios distinto),
    // sigue pendiente y la edición nueva sale en la próxima pasada.
    @Query(
        "UPDATE registros_terreno SET idServidor = :idServidor, version = :version, " +
            "sincronizado = (cambios = :cambiosEnviados) WHERE id = :id"
    )
    suspend fun confirmarEnvio(id: Long, cambiosEnviados: Long, idServidor: Long, version: Long)

    @Query("UPDATE registros_terreno SET sincronizado = 1 WHERE id = :id AND eliminado = 1")
    suspend fun confirmarBorrado(id: Long)

    // Se borró aquí, pero otro teléfono lo editó: vuelve a verse. La descarga trae la edición.
    @Query("UPDATE registros_terreno SET eliminado = 0, sincronizado = 1 WHERE id = :id")
    suspend fun recuperar(id: Long)

    // Conflicto: la edición de este teléfono se guarda como un registro nuevo y el original
    // queda listo para recibir la versión del servidor. Todo o nada (@Transaction).
    @Transaction
    suspend fun guardarComoCopia(id: Long) {
        val original = buscar(id) ?: return
        if (original.eliminado) return // se borró mientras se enviaba: lo resuelve la próxima pasada
        insertar(FusionRegistros.copiaDe(original))
        reemplazar(original.copy(sincronizado = true))
    }

    // Mezcla lo que hay en el servidor con lo del teléfono. Lee y escribe en una sola
    // transacción: una edición hecha durante la descarga no se pisa.
    @Transaction
    suspend fun mezclar(usuarioId: Long, delServidor: List<RegistroTerreno>) {
        FusionRegistros.cambios(deUsuario(usuarioId), delServidor).forEach {
            if (it.id == 0L) insertar(it) else reemplazar(it)
        }
    }
}
