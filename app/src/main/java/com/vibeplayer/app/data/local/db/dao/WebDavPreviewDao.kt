package com.vibeplayer.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction

/** Versioned lookup hint only. No paths, account names, identifiers, filenames or keys. */
@Entity(tableName = "webdav_previews")
data class WebDavPreview(
    @PrimaryKey val versionHash: String,
    val rootHash: String,
    val indexHash: String,
    val metadataHash: String
)

@Dao
interface WebDavPreviewDao {
    @Query("SELECT * FROM webdav_previews WHERE versionHash = :version")
    suspend fun find(version: String): WebDavPreview?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: WebDavPreview)

    @Query("DELETE FROM webdav_previews WHERE rowid <= (SELECT rowid FROM webdav_previews ORDER BY rowid DESC LIMIT 1 OFFSET 4096)")
    suspend fun prune()

    @Transaction
    suspend fun remember(entry: WebDavPreview) {
        insert(entry)
        prune()
    }
}
