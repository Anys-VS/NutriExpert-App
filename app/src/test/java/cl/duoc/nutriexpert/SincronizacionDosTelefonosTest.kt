package cl.duoc.nutriexpert

import android.util.Log
import cl.duoc.nutriexpert.data.RegistroTerreno
import cl.duoc.nutriexpert.data.RegistroTerrenoDao
import cl.duoc.nutriexpert.data.SincronizacionRepository
import cl.duoc.nutriexpert.data.remote.RegistroDto
import cl.duoc.nutriexpert.data.remote.RegistrosApi
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException

// Casos completos con dos teléfonos y un ms-registros en memoria. Comprueban la promesa
// principal: pase lo que pase con la señal, ningún registro se pierde.
class SincronizacionDosTelefonosTest {

    private val servidor = ServidorEnMemoria()
    private val a = Telefono(servidor)
    private val b = Telefono(servidor)

    @Before
    fun preparar() {
        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
    }

    @After
    fun limpiar() = unmockkStatic(Log::class)

    @Test
    fun registrosHechosSinSenal_yLosQueFaltabanDelServidor_quedanTodos() = runTest {
        b.crear("C"); b.crear("D"); b.sincronizar()
        a.crear("A"); a.crear("B") // sin señal: mismos id locales 1 y 2 que el otro teléfono

        a.sincronizar()
        b.sincronizar()

        assertEquals(listOf("A", "B", "C", "D"), a.lotes())
        assertEquals(listOf("A", "B", "C", "D"), b.lotes())
        assertEquals(4, servidor.filas.size)
    }

    @Test
    fun dosEditanElMismoSinSenal_seConservanLasDosVersiones() = runTest {
        a.crear("L-01"); a.sincronizar(); b.sincronizar()
        a.editar("L-01", "de A")
        b.editar("L-01", "de B")

        a.sincronizar()
        b.sincronizar() // conflicto: crea la copia
        b.sincronizar() // la sube (en la app la repite sola RegistrosViewModel)
        a.sincronizar()

        assertEquals(listOf("de A", "de B (copia)"), a.lotes())
        assertEquals(listOf("de A", "de B (copia)"), b.lotes())
    }

    @Test
    fun unoBorraYOtroEdita_laEdicionSobrevive() = runTest {
        a.crear("L-01"); a.sincronizar(); b.sincronizar()
        a.borrar("L-01")
        b.editar("L-01", "editado")

        b.sincronizar(); a.sincronizar()

        assertEquals(listOf("editado"), a.lotes())
        assertEquals(listOf("editado"), b.lotes())
    }

    @Test
    fun llegaPrimeroElBorrado_laEdicionQuedaComoCopia() = runTest {
        a.crear("L-01"); a.sincronizar(); b.sincronizar()
        a.borrar("L-01")
        b.editar("L-01", "editado")

        a.sincronizar()
        b.sincronizar() // conflicto: crea la copia
        b.sincronizar() // la sube (en la app la repite sola RegistrosViewModel)
        a.sincronizar()

        assertEquals(listOf("editado (copia)"), a.lotes())
        assertEquals(listOf("editado (copia)"), b.lotes())
    }

    @Test
    fun borradoSinSenal_noReapareceAlBajar() = runTest {
        a.crear("L-01"); a.sincronizar(); b.sincronizar()
        a.borrar("L-01")

        a.sincronizar(); b.sincronizar()

        assertTrue(a.lotes().isEmpty())
        assertTrue(b.lotes().isEmpty())
        assertEquals(1, servidor.filas.size) // sigue en la base, marcado como eliminado
    }

    @Test
    fun seGuardaPeroSePierdeLaRespuesta_noSeDuplica() = runTest {
        a.crear("L-01")
        servidor.perderRespuesta = true
        assertFalse(a.sincronizar())

        a.sincronizar()

        assertEquals(1, servidor.filas.size)
        assertEquals(listOf("L-01"), a.lotes())
    }

    @Test
    fun seEditaMientrasSeEstabaEnviando_laEdicionNoSePierde() = runTest {
        a.crear("L-01")
        servidor.alGuardar = { a.editar("L-01", "editado") }
        a.sincronizar()
        assertEquals("L-01", servidor.filas.values.single().lote)

        a.sincronizar()

        assertEquals("editado", servidor.filas.values.single().lote)
        assertEquals(listOf("editado"), a.lotes())
    }

    @Test
    fun seBorraLaBaseDelServidor_losTelefonosLaReconstruyen() = runTest {
        a.crear("A"); a.sincronizar()
        b.crear("B"); b.sincronizar(); a.sincronizar()
        servidor.filas.clear()

        repeat(2) { a.sincronizar(); b.sincronizar() }

        assertEquals(listOf("A", "B"), a.lotes())
        assertEquals(listOf("A", "B"), b.lotes())
        assertEquals(2, servidor.filas.size)
    }

    @Test
    fun seRestauraUnRespaldoAntiguoDelServidor_noPisaLoNuevoDelTelefono() = runTest {
        a.crear("original"); a.sincronizar()
        val respaldo = servidor.filas.toMap()
        a.editar("original", "nuevo"); a.sincronizar()
        servidor.filas.clear(); servidor.filas.putAll(respaldo)

        repeat(2) { a.sincronizar() }

        assertEquals(listOf("nuevo"), a.lotes())
        assertEquals("nuevo", servidor.filas.values.single().lote)
    }

    @Test
    fun laFotoDelTelefono_seConservaAlRecibirCambios() = runTest {
        a.crear("L-01", foto = "content://foto"); a.sincronizar(); b.sincronizar()
        b.editar("L-01", "de B"); b.sincronizar()

        a.sincronizar()

        assertEquals("content://foto", a.dao.filas.single().fotoUri)
        assertEquals(listOf("de B"), a.lotes())
    }

    @Test
    fun sincronizarSinNadaNuevo_noEscribeEnElTelefono() = runTest {
        a.crear("L-01"); a.sincronizar(); a.sincronizar()
        val escrituras = a.dao.escrituras

        a.sincronizar()

        assertEquals(escrituras, a.dao.escrituras) // si escribiera, la app sincronizaría sin parar
    }
}

private class Telefono(servidor: RegistrosApi) {
    val dao = RoomEnMemoria()
    private val repository = SincronizacionRepository(dao, servidor)

    suspend fun sincronizar() = repository.sincronizar(1)

    suspend fun crear(lote: String, foto: String = "") = dao.insertar(
        RegistroTerreno(
            usuarioId = 1, cultivo = "Palto", lote = lote, metaRendimiento = 12.0, eficienciaRiego = 85.0,
            n = 1.0, p2o5 = 1.0, k2o = 1.0, cao = 1.0, mgo = 1.0, fotoUri = foto, creadoEn = 1_000L
        )
    )

    suspend fun editar(lote: String, nuevo: String) =
        dao.actualizar(visible(lote).id, nuevo, 14.0, 85.0, 2.0, 2.0, 2.0, 2.0, 2.0)

    suspend fun borrar(lote: String) = dao.marcarEliminado(visible(lote).id)

    fun lotes() = dao.filas.filter { !it.eliminado }.map { it.lote }.sorted()

    private fun visible(lote: String) = dao.filas.single { it.lote == lote && !it.eliminado }
}

// Reemplaza a Room. guardarComoCopia y mezclar son los métodos reales del DAO.
private class RoomEnMemoria : RegistroTerrenoDao {
    val filas = mutableListOf<RegistroTerreno>()
    var escrituras = 0
    private var siguienteId = 1L

    private fun cambiar(id: Long, cambio: (RegistroTerreno) -> RegistroTerreno) {
        filas.replaceAll { if (it.id == id) cambio(it).also { escrituras++ } else it }
    }

    override suspend fun insertar(registro: RegistroTerreno): Long {
        check(filas.none { it.uuid == registro.uuid }) { "uuid repetido" }
        filas += registro.copy(id = siguienteId)
        escrituras++
        return siguienteId++
    }

    override suspend fun reemplazar(registro: RegistroTerreno) = cambiar(registro.id) { registro }
    override fun observar(): Flow<List<RegistroTerreno>> = flowOf(filas.filter { !it.eliminado })
    override suspend fun pendientes() = filas.filter { !it.sincronizado }
    override suspend fun deUsuario(usuarioId: Long) = filas.filter { it.usuarioId == usuarioId }
    override suspend fun buscar(id: Long) = filas.find { it.id == id }

    override suspend fun actualizar(
        id: Long, lote: String, meta: Double, eficiencia: Double,
        n: Double, p2o5: Double, k2o: Double, cao: Double, mgo: Double
    ) = cambiar(id) {
        it.copy(
            lote = lote, metaRendimiento = meta, eficienciaRiego = eficiencia,
            n = n, p2o5 = p2o5, k2o = k2o, cao = cao, mgo = mgo,
            sincronizado = false, cambios = it.cambios + 1
        )
    }

    override suspend fun marcarEliminado(id: Long) =
        cambiar(id) { it.copy(eliminado = true, sincronizado = false, cambios = it.cambios + 1) }

    override suspend fun confirmarEnvio(id: Long, cambiosEnviados: Long, idServidor: Long, version: Long) =
        cambiar(id) {
            it.copy(idServidor = idServidor, version = version, sincronizado = it.cambios == cambiosEnviados)
        }

    override suspend fun confirmarBorrado(id: Long) =
        cambiar(id) { if (it.eliminado) it.copy(sincronizado = true) else it }

    override suspend fun recuperar(id: Long) = cambiar(id) { it.copy(eliminado = false, sincronizado = true) }
}

// Mismas reglas que RegistroService de ms-registros.
private class ServidorEnMemoria : RegistrosApi {
    val filas = linkedMapOf<String, RegistroDto>()
    var perderRespuesta = false
    var alGuardar: (suspend () -> Unit)? = null
    private var siguienteId = 1L

    private fun <T> error(codigo: Int): Response<T> = Response.error(codigo, "{}".toResponseBody(null))
    private fun mismosDatos(x: RegistroDto, y: RegistroDto) = x.lote == y.lote && x.metaRendimiento == y.metaRendimiento

    override suspend fun listar(usuarioId: Long) =
        Response.success(filas.values.filter { it.usuarioId == usuarioId })

    override suspend fun guardar(body: RegistroDto): Response<RegistroDto> {
        val actual = filas[body.uuid]
        val respuesta = if (actual != null) aplicar(actual, body, 0) else {
            val nuevo = body.copy(id = siguienteId++, version = 0, eliminado = false)
            filas[body.uuid!!] = nuevo
            Response.success(201, nuevo)
        }
        alGuardar?.let { alGuardar = null; it() }
        if (perderRespuesta) {
            perderRespuesta = false
            throw IOException("se cortó después de guardar")
        }
        return respuesta
    }

    override suspend fun actualizar(uuid: String, body: RegistroDto): Response<RegistroDto> =
        filas[uuid]?.let { aplicar(it, body, body.version!!) } ?: error(404)

    private fun aplicar(actual: RegistroDto, datos: RegistroDto, version: Long): Response<RegistroDto> {
        if (!actual.eliminado && mismosDatos(actual, datos)) return Response.success(actual)
        if (actual.version != version || actual.eliminado) return error(409)
        val nuevo = datos.copy(id = actual.id, version = version + 1)
        filas[actual.uuid!!] = nuevo
        return Response.success(nuevo)
    }

    override suspend fun borrar(uuid: String, version: Long): Response<Unit> {
        val actual = filas[uuid] ?: return error(404)
        if (!actual.eliminado) {
            if (actual.version != version) return error(409)
            filas[uuid] = actual.copy(eliminado = true, version = version + 1)
        }
        return Response.success(Unit)
    }
}
