package cl.duoc.nutriexpert.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// Una fila por cada registro hecho en terreno: datos del lote, resultado del cálculo y foto.
// Nunca se borra la fila: se marca eliminado para no perder datos al sincronizar.
@Entity(
    tableName = "registros_terreno",
    indices = [Index(value = ["uuid"], unique = true)]
)
data class RegistroTerreno(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val usuarioId: Long,
    val cultivo: String,
    val lote: String,
    val metaRendimiento: Double,   // t/há
    val eficienciaRiego: Double,   // %
    val n: Double,                 // kg/há
    val p2o5: Double,
    val k2o: Double,
    val cao: Double,
    val mgo: Double,
    val fotoUri: String,           // "" si no hay foto
    val creadoEn: Long,
    val sincronizado: Boolean = false, // true cuando ms-registros confirmó que lo guardó
    val idServidor: Long? = null,      // id que entregó ms-registros; null = nunca se ha enviado
    // Identidad del registro en todos los teléfonos y en el servidor. Se crea aquí, sin señal.
    val uuid: String = UUID.randomUUID().toString(),
    // Versión del servidor que conoce este teléfono: si allá ya es otra, alguien lo cambió.
    @ColumnInfo(defaultValue = "0") val version: Long = 0,
    @ColumnInfo(defaultValue = "0") val eliminado: Boolean = false,
    // Sube con cada cambio hecho en este teléfono. Permite saber si se editó mientras se enviaba.
    @ColumnInfo(defaultValue = "0") val cambios: Long = 0
)
