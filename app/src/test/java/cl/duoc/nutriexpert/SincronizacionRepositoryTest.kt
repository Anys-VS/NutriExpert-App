package cl.duoc.nutriexpert

import android.util.Log
import cl.duoc.nutriexpert.data.RegistroTerreno
import cl.duoc.nutriexpert.data.RegistroTerrenoDao
import cl.duoc.nutriexpert.data.SincronizacionRepository
import cl.duoc.nutriexpert.data.remote.RegistroDto
import cl.duoc.nutriexpert.data.remote.RegistrosApi
import com.google.gson.JsonSyntaxException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException

// Se simulan Room (dao) y ms-registros (api). Se prueba qué se envía y qué se hace con cada respuesta.
class SincronizacionRepositoryTest {

    private val dao = mockk<RegistroTerrenoDao>(relaxed = true)
    private val api = mockk<RegistrosApi>()
    private val repository = SincronizacionRepository(dao, api)

    private fun registro(id: Long = 7, idServidor: Long? = null, eliminado: Boolean = false) = RegistroTerreno(
        id = id, usuarioId = 1, cultivo = "Palto", lote = "L-01",
        metaRendimiento = 12.0, eficienciaRiego = 85.0,
        n = 84.7, p2o5 = 28.2, k2o = 112.9, cao = 42.4, mgo = 21.2,
        fotoUri = "", creadoEn = 1_000L, idServidor = idServidor,
        uuid = "uuid-$id", version = 2, eliminado = eliminado, cambios = 4
    )

    private fun dto(uuid: String? = "uuid-7", version: Long? = 3) = RegistroDto(
        id = 15, uuid = uuid, version = version, idLocal = 1, usuarioId = 1, cultivo = "Palto", lote = "L-01",
        metaRendimiento = 12.0, eficienciaRiego = 85.0,
        n = 84.7, p2o5 = 28.2, k2o = 112.9, cao = 42.4, mgo = 21.2, creadoEn = 1_000L
    )

    private fun <T> error(codigo: Int): Response<T> =
        Response.error(codigo, """{"error":"x"}""".toResponseBody(null))

    private fun hayPendiente(vararg registros: RegistroTerreno) {
        coEvery { dao.pendientes() } returns registros.toList()
    }

    // android.util.Log no existe en la JVM: se reemplaza por uno que no hace nada.
    @Before
    fun preparar() {
        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        coEvery { api.listar(any()) } returns Response.success(emptyList())
    }

    @After
    fun limpiar() = unmockkStatic(Log::class)

    // ---------- Subir ----------

    @Test
    fun registroNuevo_seEnviaConPost() = runTest {
        hayPendiente(registro())
        coEvery { api.guardar(any()) } returns Response.success(dto())

        repository.sincronizar(null)

        coVerify { api.guardar(match { it.uuid == "uuid-7" }) }
        coVerify { dao.confirmarEnvio(7, 4, 15, 3) }
    }

    @Test
    fun registroEditado_seEnviaConPutYLaVersionQueConocia() = runTest {
        hayPendiente(registro(idServidor = 15))
        coEvery { api.actualizar("uuid-7", any()) } returns Response.success(dto())

        repository.sincronizar(null)

        coVerify { api.actualizar("uuid-7", match { it.version == 2L }) }
        coVerify(exactly = 0) { api.guardar(any()) }
    }

    @Test
    fun siElServidorNoLoTiene_seVuelveACrear() = runTest {
        hayPendiente(registro(idServidor = 15))
        coEvery { api.actualizar(any(), any()) } returns error(404)
        coEvery { api.guardar(any()) } returns Response.success(dto(version = 0))

        repository.sincronizar(null)

        coVerify { dao.confirmarEnvio(7, 4, 15, 0) }
    }

    @Test
    fun siOtroTelefonoLoCambio_seGuardaUnaCopia() = runTest {
        hayPendiente(registro(idServidor = 15))
        coEvery { api.actualizar(any(), any()) } returns error(409)

        repository.sincronizar(null)

        coVerify { dao.guardarComoCopia(7) }
        coVerify(exactly = 0) { dao.confirmarEnvio(any(), any(), any(), any()) }
    }

    @Test
    fun siElServidorRechazaUno_quedaPendienteYSigueConLosDemas() = runTest {
        hayPendiente(registro(7), registro(8))
        coEvery { api.guardar(match { it.uuid == "uuid-7" }) } returns error(400)
        coEvery { api.guardar(match { it.uuid == "uuid-8" }) } returns Response.success(dto("uuid-8"))

        repository.sincronizar(null)

        coVerify(exactly = 0) { dao.confirmarEnvio(7, any(), any(), any()) }
        coVerify { dao.confirmarEnvio(8, any(), any(), any()) }
    }

    // ---------- Borrar ----------

    @Test
    fun borrado_seAvisaAlServidorConLaVersion() = runTest {
        hayPendiente(registro(idServidor = 15, eliminado = true))
        coEvery { api.borrar("uuid-7", 2) } returns Response.success(Unit)

        repository.sincronizar(null)

        coVerify { dao.confirmarBorrado(7) }
    }

    @Test
    fun borradoDeUnoQueOtroEdito_seRecupera() = runTest {
        hayPendiente(registro(idServidor = 15, eliminado = true))
        coEvery { api.borrar(any(), any()) } returns error(409)

        repository.sincronizar(null)

        coVerify { dao.recuperar(7) }
    }

    @Test
    fun borradoQueElServidorNoPudoHacer_quedaPendiente() = runTest {
        hayPendiente(registro(idServidor = 15, eliminado = true))
        coEvery { api.borrar(any(), any()) } returns error(500)

        repository.sincronizar(null)

        coVerify(exactly = 0) { dao.confirmarBorrado(any()) }
    }

    @Test
    fun borradoDeUnoNuncaEnviado_noLlamaAlServidor() = runTest {
        hayPendiente(registro(eliminado = true))

        repository.sincronizar(null)

        coVerify { dao.confirmarBorrado(7) }
        coVerify(exactly = 0) { api.borrar(any(), any()) }
    }

    // ---------- Bajar ----------

    @Test
    fun primeroSubeYDespuesBaja() = runTest {
        hayPendiente(registro())
        coEvery { api.guardar(any()) } returns Response.success(dto())
        coEvery { api.listar(1) } returns Response.success(listOf(dto()))

        assertTrue(repository.sincronizar(1))

        coVerifyOrder {
            api.guardar(any())
            api.listar(1)
            dao.mezclar(1, match { it.single().uuid == "uuid-7" && it.single().sincronizado })
        }
    }

    @Test
    fun sinSesion_noBajaNada() = runTest {
        hayPendiente()

        repository.sincronizar(null)

        coVerify(exactly = 0) { api.listar(any()) }
    }

    @Test
    fun siLaDescargaFalla_noSeMezcla() = runTest {
        hayPendiente()
        coEvery { api.listar(1) } returns error(500)

        repository.sincronizar(1)

        coVerify(exactly = 0) { dao.mezclar(any(), any()) }
    }

    @Test
    fun siLaRespuestaVieneIncompleta_noSeMezcla() = runTest {
        hayPendiente()
        coEvery { api.listar(1) } returns Response.success(listOf(dto(), dto(uuid = null)))

        repository.sincronizar(1)

        coVerify(exactly = 0) { dao.mezclar(any(), any()) }
    }

    // ---------- Sin conexión ----------

    @Test
    fun siSeCortaLaConexion_seDetieneYNoBaja() = runTest {
        hayPendiente(registro(7), registro(8))
        coEvery { api.guardar(any()) } throws IOException("sin red")

        assertFalse(repository.sincronizar(1))

        coVerify(exactly = 1) { api.guardar(any()) }
        coVerify(exactly = 0) { api.listar(any()) }
    }

    @Test
    fun siRespondeAlgoQueNoEsElServidor_laAppNoSeCae() = runTest {
        hayPendiente()
        coEvery { api.listar(1) } throws JsonSyntaxException("portal de wifi")

        assertFalse(repository.sincronizar(1))
    }
}
