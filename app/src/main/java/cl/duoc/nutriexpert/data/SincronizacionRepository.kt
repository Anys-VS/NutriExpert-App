package cl.duoc.nutriexpert.data

import android.util.Log
import cl.duoc.nutriexpert.data.remote.RegistroDto
import cl.duoc.nutriexpert.data.remote.RegistrosApi
import com.google.gson.JsonParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException

// Sincroniza los registros con ms-registros en los dos sentidos: primero sube lo pendiente
// y después baja lo que falta. Es seguro cortarla y repetirla: nada pasa a "Sincronizado"
// hasta que el servidor lo confirma, y el uuid evita duplicados.
class SincronizacionRepository(
    private val dao: RegistroTerrenoDao,
    private val api: RegistrosApi
) {

    // usuarioId = null si no hay sesión: solo se sube. Devuelve false si se cortó la conexión.
    suspend fun sincronizar(usuarioId: Long?): Boolean = withContext(Dispatchers.IO) {
        try {
            dao.pendientes().forEach { subir(it) }
            if (usuarioId != null) bajar(usuarioId)
            true
        } catch (e: IOException) {
            Log.i(TAG, "Sin conexión con ms-registros, se reintentará: ${e.message}")
            false
        } catch (e: JsonParseException) {
            // Respondió algo que no es ms-registros (por ejemplo, el portal de un wifi público).
            Log.w(TAG, "Respuesta inesperada, se reintentará: ${e.message}")
            false
        }
    }

    private suspend fun subir(registro: RegistroTerreno) {
        if (registro.eliminado) subirBorrado(registro) else subirDatos(registro)
    }

    // Nuevo (sin idServidor) → POST. Editado → PUT. Si el servidor no lo tiene (404) → POST.
    private suspend fun subirDatos(registro: RegistroTerreno) {
        val dto = registro.aDto()
        var respuesta: Response<RegistroDto>
        if (registro.idServidor == null) {
            respuesta = api.guardar(dto)
        } else {
            respuesta = api.actualizar(registro.uuid, dto)
            if (respuesta.code() == 404) respuesta = api.guardar(dto)
        }

        val guardado = respuesta.body()
        when {
            respuesta.isSuccessful && guardado?.id != null && guardado.version != null ->
                dao.confirmarEnvio(registro.id, registro.cambios, guardado.id, guardado.version)
            // Otro teléfono lo cambió antes: se conservan las dos versiones.
            respuesta.code() == CONFLICTO -> dao.guardarComoCopia(registro.id)
            // 400 u otro error: queda pendiente para revisarlo.
            else -> Log.w(TAG, "ms-registros rechazó ${registro.uuid}: código ${respuesta.code()}")
        }
    }

    private suspend fun subirBorrado(registro: RegistroTerreno) {
        // Nunca llegó al servidor: no hay nada que avisar.
        if (registro.idServidor == null) {
            dao.confirmarBorrado(registro.id)
            return
        }
        val respuesta = api.borrar(registro.uuid, registro.version)
        when {
            respuesta.isSuccessful || respuesta.code() == 404 -> dao.confirmarBorrado(registro.id)
            // Otro teléfono lo editó: se conserva esa edición en vez de borrarla.
            respuesta.code() == CONFLICTO -> dao.recuperar(registro.id)
            else -> Log.w(TAG, "ms-registros no borró ${registro.uuid}: código ${respuesta.code()}")
        }
    }

    private suspend fun bajar(usuarioId: Long) {
        val respuesta = api.listar(usuarioId)
        val lista = respuesta.body()
        if (!respuesta.isSuccessful || lista == null) {
            Log.w(TAG, "No se pudo descargar: código ${respuesta.code()}")
            return
        }
        val registros = lista.mapNotNull { it.aLocal() }
        // Con una respuesta incompleta no se mezcla: parecería que al servidor le faltan registros.
        if (registros.size != lista.size) {
            Log.w(TAG, "La respuesta de ms-registros no trae uuid o version: no se mezcla")
            return
        }
        dao.mezclar(usuarioId, registros)
    }

    // La foto no se envía en esta etapa: queda solo en el teléfono.
    private fun RegistroTerreno.aDto() = RegistroDto(
        uuid = uuid,
        version = version,
        idLocal = id,
        usuarioId = usuarioId,
        cultivo = cultivo,
        lote = lote,
        metaRendimiento = metaRendimiento,
        eficienciaRiego = eficienciaRiego,
        n = n,
        p2o5 = p2o5,
        k2o = k2o,
        cao = cao,
        mgo = mgo,
        creadoEn = creadoEn
    )

    private fun RegistroDto.aLocal(): RegistroTerreno? {
        return RegistroTerreno(
            usuarioId = usuarioId,
            cultivo = cultivo,
            lote = lote,
            metaRendimiento = metaRendimiento,
            eficienciaRiego = eficienciaRiego,
            n = n,
            p2o5 = p2o5,
            k2o = k2o,
            cao = cao,
            mgo = mgo,
            fotoUri = "",
            creadoEn = creadoEn,
            sincronizado = true,
            idServidor = id ?: return null,
            uuid = uuid ?: return null,
            version = version ?: return null,
            eliminado = eliminado
        )
    }

    private companion object {
        const val TAG = "Sincronizacion"
        const val CONFLICTO = 409
    }
}
