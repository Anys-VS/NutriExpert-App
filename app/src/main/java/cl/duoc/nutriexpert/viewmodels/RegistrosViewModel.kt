package cl.duoc.nutriexpert.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cl.duoc.nutriexpert.data.AppDatabase
import cl.duoc.nutriexpert.data.RegistroTerreno
import cl.duoc.nutriexpert.data.RegistroTerrenoDao
import cl.duoc.nutriexpert.data.SincronizacionRepository
import cl.duoc.nutriexpert.data.remote.Conectividad
import cl.duoc.nutriexpert.data.remote.RetrofitInstance
import cl.duoc.nutriexpert.domain.EdicionRegistro
import cl.duoc.nutriexpert.domain.Nutrientes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

// Lista de registros de terreno guardados en el teléfono. La usan el Home y el Historial.
// También los sincroniza con ms-registros: al abrir la app, al guardar uno nuevo
// y cada vez que vuelve la señal.
// Dependencias por constructor con valores por defecto: la app usa las reales y las pruebas, mocks.
class RegistrosViewModel @JvmOverloads constructor(
    application: Application,
    private val dao: RegistroTerrenoDao = AppDatabase.obtener(application).registroTerrenoDao(),
    private val sincronizacion: SincronizacionRepository =
        SincronizacionRepository(dao, RetrofitInstance.registrosApi),
    private val conectividad: Conectividad = Conectividad(application)
) : AndroidViewModel(application) {

    private val _registros = MutableStateFlow<List<RegistroTerreno>>(emptyList())
    val registros: StateFlow<List<RegistroTerreno>> = _registros.asStateFlow()

    val conectado: StateFlow<Boolean> = conectividad.conectado

    private val _sincronizando = MutableStateFlow(false)
    val sincronizando: StateFlow<Boolean> = _sincronizando.asStateFlow()

    // Evita dos sincronizaciones a la vez (por ejemplo, al guardar justo cuando vuelve la señal).
    private val enCurso = Mutex()
    private var repetir = false

    private var usuarioId: Long? = null

    init {
        conectividad.iniciar()
        viewModelScope.launch {
            dao.observar().collect { lista ->
                _registros.value = lista
                if (lista.any { !it.sincronizado }) sincronizar()
            }
        }
        viewModelScope.launch {
            conectividad.conectado.collect { hayRed ->
                if (hayRed) sincronizar()
            }
        }
    }

    // Se llama al iniciar o cerrar sesión: baja los registros de ese usuario.
    fun usarSesion(id: Long?) {
        usuarioId = id
        if (id != null) sincronizar()
    }

    fun sincronizar() {
        // Sin red no se intenta. Si hay red pero el servidor no responde, la pasada se corta sola.
        if (!conectividad.conectado.value && !conectividad.hayConexion()) return
        viewModelScope.launch {
            // Ya hay una en curso: se anota para repetirla al terminar y no dejar nada atrás.
            if (!enCurso.tryLock()) {
                repetir = true
                return@launch
            }
            try {
                _sincronizando.value = true
                do {
                    repetir = false
                    val conectado = sincronizacion.sincronizar(usuarioId)
                } while (repetir && conectado)
            } finally {
                _sincronizando.value = false
                enCurso.unlock()
            }
        }
    }

    // Guarda la edición en Room y queda "Pendiente". El collect de dao.observar() ve el
    // cambio y llama a sincronizar(), que lo envía con PUT a ms-registros si hay señal.
    fun actualizar(id: Long, lote: String, metaRendimiento: Double, eficienciaRiego: Double) {
        viewModelScope.launch {
            val actual = dao.buscar(id) ?: return@launch
            val nutrientes = EdicionRegistro.recalcular(
                anterior = Nutrientes(actual.n, actual.p2o5, actual.k2o, actual.cao, actual.mgo),
                metaAnterior = actual.metaRendimiento,
                eficienciaAnterior = actual.eficienciaRiego,
                metaNueva = metaRendimiento,
                eficienciaNueva = eficienciaRiego
            )
            dao.actualizar(
                id = id,
                lote = lote.trim(),
                meta = metaRendimiento,
                eficiencia = eficienciaRiego,
                n = nutrientes.n,
                p2o5 = nutrientes.p2o5,
                k2o = nutrientes.k2o,
                cao = nutrientes.cao,
                mgo = nutrientes.mgo
            )
        }
    }

    // Se oculta en la app, pero no se pierde: queda marcado y se avisa al servidor cuando haya señal.
    fun borrar(id: Long) {
        viewModelScope.launch {
            dao.marcarEliminado(id)
            sincronizar()
        }
    }

    override fun onCleared() {
        conectividad.detener()
        super.onCleared()
    }
}
