package com.wmm.ledger.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray

@Entity(tableName = "question_turns", indices = [Index("conversation")])
internal data class SavedTurn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversation: String,
    val provider: String,
    val time: Long,
    val question: String,
    val reply: String?,
    val error: String?,
    val referencesJson: String,
    val truncated: Boolean,
) {
    fun answer() = reply?.let { text ->
        val rows = JSONArray(referencesJson)
        LedgerAnswer(text, List(rows.length()) { index ->
            val row = rows.getJSONArray(index)
            LedgerReference(QuerySource.valueOf(row.getString(0)), row.getString(1))
        }, truncated)
    }

    companion object {
        fun create(conversation: String, provider: Provider, question: String, answer: LedgerAnswer?, error: String?) =
            SavedTurn(conversation = conversation, provider = provider.name, time = System.currentTimeMillis(),
                question = question, reply = answer?.text, error = error,
                referencesJson = JSONArray(answer?.evidence.orEmpty().map {
                    JSONArray().put(it.source.name).put(it.id)
                }).toString(), truncated = answer?.evidenceTruncated == true)
    }
}

internal data class Conversation(val conversation: String, val title: String, val updated: Long, val count: Int)

@Dao
internal interface ConversationDao {
    @Query("""SELECT t.conversation, t.question AS title, g.updated, g.count FROM question_turns t
        JOIN (SELECT conversation, MIN(id) AS firstId, MAX(time) AS updated, COUNT(*) AS count
              FROM question_turns GROUP BY conversation) g ON t.id = g.firstId ORDER BY g.updated DESC, t.id DESC""")
    fun history(): Flow<List<Conversation>>

    @Query("SELECT * FROM question_turns WHERE conversation = :id ORDER BY id")
    suspend fun load(id: String): List<SavedTurn>

    @Insert suspend fun append(turn: SavedTurn)
    @Query("DELETE FROM question_turns WHERE conversation = :id") suspend fun delete(id: String)
    @Query("DELETE FROM question_turns") suspend fun clear()
}
