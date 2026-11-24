package com.lzx21.schedule.data

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.repository.*
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class BitMessageUpgradeTest {
    @Test fun `upgrade from released BIT schema six keeps event and message drafts`() = runBlocking {
        val context=object:ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getApplicationContext():Context=this
            override fun getDatabasePath(name:String)=File("build/migration-databases",name).absoluteFile
            override fun deleteDatabase(name:String)=SQLiteDatabase.deleteDatabase(getDatabasePath(name))
        }
        val name="bit-message-${UUID.randomUUID()}.db"
        val path=context.getDatabasePath(name);path.parentFile!!.mkdirs()
        val schema=JSONObject(File("schemas/com.lzx21.schedule.data.TimetableDatabase/6.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(path,null).use { old ->
            val entities=schema.getJSONArray("entities")
            repeat(entities.length()) { i ->
                val table=entities.getJSONObject(i);val tableName=table.getString("tableName")
                old.execSQL(table.getString("createSql").replace("\${TABLE_NAME}",tableName))
                val indices=table.optJSONArray("indices")
                repeat(indices?.length() ?: 0) { j -> old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",tableName)) }
            }
            val setup=schema.getJSONArray("setupQueries")
            repeat(setup.length()) { old.execSQL(setup.getString(it)) }
            old.execSQL("INSERT INTO personal_events VALUES ('old-event','原有日程','图书馆',29917440,45,3)")
            old.execSQL("INSERT INTO message_batches VALUES ('old-batch','old-hash','明天开组会','2026-11-19',1,'READY',1,45,NULL)")
            old.execSQL("INSERT INTO message_drafts VALUES ('old-draft','old-batch','人工改过的标题','图书馆',NULL,45,'明天开组会','EVENT','MISSING_TIME',2,NULL,0)")
            old.version=6
        }
        val db=Room.databaseBuilder(context,TimetableDatabase::class.java,name)
            .addMigrations(TimetableDatabase.MIGRATION_6_7,TimetableDatabase.MIGRATION_7_8).build()
        try {
            val events=RoomEventRepository(db)
            val repo=RoomMessageRepository(db,events)
            val inbox=repo.observe().first()
            assertEquals(MessageSource.PASTE,inbox.batches.single().source)
            assertEquals("人工改过的标题",inbox.drafts.single().title)
            assertEquals(2L,inbox.drafts.single().revision)
            assertNull(inbox.drafts.single().start)
            assertEquals(3L,db.personalEventDao().find("old-event")!!.revision)
            assertTrue(repo.enqueue(MessageInput("明天19:00–20:00开组会",LocalDate.of(2026,11,19)),MessageSource.WECHAT,45,0,30))
            assertEquals(1,repo.queued(setOf(MessageSource.WECHAT)).size)
        } finally { db.close();context.deleteDatabase(name) }
    }
}
