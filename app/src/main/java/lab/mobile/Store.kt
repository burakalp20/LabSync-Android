package lab.mobile

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Process
import lab.Saved
import lab.json

class Store(context: Context) : SQLiteOpenHelper(context, "ekipman.db", null, 1) {
    // Tek tabletin tüm durumunu aynı satırda saklamak için kimliği 1 ile sınırlar.
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE tablet (id INTEGER PRIMARY KEY CHECK (id=1), durum TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // Son kaydı okur. İlk açılışta kayıt yoksa boş bir cihaz durumu oluşturur.
    fun load(): Saved = readableDatabase.rawQuery("SELECT durum FROM tablet WHERE id=1", null).use {
        if (it.moveToFirst()) json.fromJson(it.getString(0), Saved::class.java) else Saved()
    }
    // Sayaç, saat ve kuyruk tek SQLite işleminde yazılır. Böylece yarım kayıt oluşmaz.
    fun write(state: Saved, crash: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val row = ContentValues().apply { put("id", 1); put("durum", json.toJson(state)) }
            // Kapanma deneyinde onaydan önce süreç durur. Yeniden açılışta önceki kayıt okunur.
            db.replaceOrThrow("tablet", null, row)
            if (crash) {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(1)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
