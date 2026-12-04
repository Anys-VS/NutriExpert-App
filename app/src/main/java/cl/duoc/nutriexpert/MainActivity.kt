package cl.duoc.nutriexpert

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import cl.duoc.nutriexpert.data.ClimaCache
import cl.duoc.nutriexpert.data.ClimaRepository
import cl.duoc.nutriexpert.data.remote.RetrofitInstance
import cl.duoc.nutriexpert.model.HomeUiState
import cl.duoc.nutriexpert.model.RegistroResumen
import cl.duoc.nutriexpert.navigation.NavigationEvent
import cl.duoc.nutriexpert.navigation.Screen
import cl.duoc.nutriexpert.ui.BienvenidaScreen
import cl.duoc.nutriexpert.ui.CalculoNutricionalScreen
import cl.duoc.nutriexpert.ui.HistorialScreen
import cl.duoc.nutriexpert.ui.HomeScreen
import cl.duoc.nutriexpert.ui.formatoFecha
import cl.duoc.nutriexpert.ui.LoginScreen
import cl.duoc.nutriexpert.ui.RegistroScreen
import cl.duoc.nutriexpert.ui.SplashScreen
import cl.duoc.nutriexpert.ui.theme.NutriExpertTheme
import cl.duoc.nutriexpert.viewmodels.AuthViewModel
import cl.duoc.nutriexpert.viewmodels.ClimaViewModel
import cl.duoc.nutriexpert.viewmodels.MainViewModel
import cl.duoc.nutriexpert.viewmodels.RegistrosViewModel
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NutriExpertTheme {
                val viewModel: MainViewModel = viewModel()
                val authViewModel: AuthViewModel = viewModel()
                val registrosViewModel: RegistrosViewModel = viewModel()
                // Se crea con su repositorio: Retrofit (internet) + caché del teléfono.
                val climaViewModel: ClimaViewModel = viewModel {
                    ClimaViewModel(ClimaRepository(RetrofitInstance.climaApi, ClimaCache(applicationContext)))
                }
                val navController = rememberNavController()

                val sesion by authViewModel.sesion.collectAsState()
                val todosLosRegistros by registrosViewModel.registros.collectAsState()
                val conectado by registrosViewModel.conectado.collectAsState()
                val sincronizando by registrosViewModel.sincronizando.collectAsState()
                // Cada usuario ve solo sus registros.
                val registros = todosLosRegistros.filter { it.usuarioId == sesion?.id }

                // Al entrar un usuario se bajan sus registros de ms-registros.
                LaunchedEffect(sesion?.id) { registrosViewModel.usarSesion(sesion?.id) }

                LaunchedEffect(Unit) {
                    viewModel.navigationEvents.collectLatest { event ->
                        when (event) {
                            is NavigationEvent.NavigateTo ->
                                navController.navigate(event.route.route) {
                                    launchSingleTop = true
                                }
                            is NavigationEvent.NavigateAndClear ->
                                navController.navigate(event.route.route) {
                                    popUpTo(navController.graph.id) { inclusive = true }
                                    launchSingleTop = true
                                }
                            NavigationEvent.PopBackStack ->
                                navController.popBackStack()
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = Screen.Splash.route
                ) {
                    composable(Screen.Splash.route) {
                        // Se borra del historial: "atrás" desde la bienvenida no vuelve al splash.
                        SplashScreen(onTerminar = { viewModel.navigateAndClear(Screen.Bienvenida) })
                    }
                    composable(Screen.Bienvenida.route) {
                        BienvenidaScreen(
                            onIniciarSesion = { viewModel.navigateTo(Screen.Login) },
                            onRegistrarme = { viewModel.navigateTo(Screen.Registro) }
                        )
                    }
                    composable(Screen.Login.route) {
                        LoginScreen(
                            authViewModel = authViewModel,
                            onVolver = { viewModel.popBackStack() },
                            onIrARegistro = { viewModel.navigateTo(Screen.Registro) },
                            onLoginExitoso = { viewModel.navigateAndClear(Screen.Home) }
                        )
                    }
                    composable(Screen.Registro.route) {
                        RegistroScreen(
                            authViewModel = authViewModel,
                            onVolver = { viewModel.popBackStack() },
                            onIrALogin = { viewModel.navigateTo(Screen.Login) },
                            onRegistroExitoso = { viewModel.navigateAndClear(Screen.Home) }
                        )
                    }
                    composable(Screen.Home.route) {
                        val clima by climaViewModel.uiState.collectAsState()
                        // Al volver la señal se consulta de nuevo si no había datos o eran los guardados.
                        LaunchedEffect(conectado) {
                            if (conectado && (clima.clima == null || clima.desdeCache)) {
                                climaViewModel.cargarClima()
                            }
                        }
                        HomeScreen(
                            state = HomeUiState(
                                nombre = sesion?.nombre.orEmpty(),
                                rol = sesion?.rol.orEmpty(),
                                pendientes = registros.count { !it.sincronizado },
                                conectado = conectado,
                                sincronizando = sincronizando,
                                ultimosRegistros = registros.take(3).map {
                                    RegistroResumen(
                                        id = it.id,
                                        cultivo = it.cultivo,
                                        lote = it.lote,
                                        fecha = formatoFecha(it.creadoEn),
                                        sincronizado = it.sincronizado
                                    )
                                }
                            ),
                            onNuevoRegistro = { viewModel.navigateTo(Screen.CalculoNutricional) },
                            onVerHistorial = { viewModel.navigateTo(Screen.Historial) },
                            onSincronizar = { registrosViewModel.sincronizar() },
                            clima = clima,
                            onReintentarClima = { climaViewModel.cargarClima() },
                            onCerrarSesion = {
                                authViewModel.cerrarSesion()
                                // A la bienvenida y no al login: desde ahí "atrás" cierra la app.
                                viewModel.navigateAndClear(Screen.Bienvenida)
                            }
                        )
                    }
                    composable(Screen.CalculoNutricional.route) {
                        CalculoNutricionalScreen(
                            usuarioId = sesion?.id ?: 0,
                            // Al guardar vuelve al Home, que ya muestra el registro nuevo.
                            onGuardado = { viewModel.popBackStack() },
                            onVolver = { viewModel.popBackStack() }
                        )
                    }
                    composable(Screen.Historial.route) {
                        HistorialScreen(
                            registros = registros,
                            onBorrar = { id -> registrosViewModel.borrar(id) },
                            onActualizar = { id, lote, meta, eficiencia ->
                                registrosViewModel.actualizar(id, lote, meta, eficiencia)
                            },
                            onVolver = { viewModel.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
