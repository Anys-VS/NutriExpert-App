package cl.duoc.nutriexpert.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [Usuario::class, RegistroTerreno::class, CultivoLocal::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun usuarioDao(): UsuarioDao
    abstract fun registroTerrenoDao(): RegistroTerrenoDao
    abstract fun cultivoDao(): CultivoDao

    companion object {
        @Volatile
        private var instancia: AppDatabase? = null

        fun obtener(context: Context): AppDatabase {
            return instancia ?: synchronized(this) {
                instancia ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "nutriexpert.db"
                )
                    // Desde la v3 toda actualización conserva los datos con una migración.
                    .addMigrations(MIGRACION_3_4)
                    // Solo las v1 y v2 (prototipos sin sincronización) se recrean. Si en el futuro
                    // falta una migración, la app falla al abrir en vez de borrar registros.
                    .fallbackToDestructiveMigrationFrom(true, 1, 2)
                    .build().also { instancia = it }
            }
        }
    }
}