package cl.duoc.nutriexpert.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// v4: identidad única y versión por registro. Conserva todos los datos del teléfono,
// también los registros que todavía no se han enviado.
val MIGRACION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE registros_terreno ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE registros_terreno ADD COLUMN version INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE registros_terreno ADD COLUMN eliminado INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE registros_terreno ADD COLUMN cambios INTEGER NOT NULL DEFAULT 0")
        // Mismo uuid que ms-registros les da a los registros antiguos (data.sql): así se reconocen.
        db.execSQL("UPDATE registros_terreno SET uuid = 'legacy-' || usuarioId || '-' || id || '-' || creadoEn")
        db.execSQL("CREATE UNIQUE INDEX index_registros_terreno_uuid ON registros_terreno (uuid)")
    }
}
