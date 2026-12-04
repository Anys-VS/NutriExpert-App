package cl.duoc.nutriexpert.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

// ms-registros (puerto 8082). 409 = otro teléfono cambió el registro antes.
interface RegistrosApi {
    // 200 + todos los registros del usuario, también los eliminados
    @GET("api/registros")
    suspend fun listar(@Query("usuarioId") usuarioId: Long): Response<List<RegistroDto>>

    // 201 nuevo · 200 si ya existía (mismo uuid) · 400 datos inválidos · 409
    @POST("api/registros")
    suspend fun guardar(@Body body: RegistroDto): Response<RegistroDto>

    // 200 actualizado · 400 datos inválidos · 404 no existe · 409
    @PUT("api/registros/{uuid}")
    suspend fun actualizar(@Path("uuid") uuid: String, @Body body: RegistroDto): Response<RegistroDto>

    // 204 borrado · 404 no existe · 409
    @DELETE("api/registros/{uuid}")
    suspend fun borrar(@Path("uuid") uuid: String, @Query("version") version: Long): Response<Unit>
}
