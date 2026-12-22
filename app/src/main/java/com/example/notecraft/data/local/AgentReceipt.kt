package com.example.notecraft.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Query

// One local transaction per user/output. A receipt never contains note text.
@Entity(tableName = "agent_receipts", primaryKeys = ["userId", "outputId"])
data class AgentReceipt(
    val userId: String,
    val outputId: String,
    val ids: String,
    val alarms: String,
    val confirmed: Boolean = false,
)

@Dao
interface AgentReceiptDao {
    @Query("SELECT * FROM agent_receipts WHERE userId=:uid AND outputId=:id")
    suspend fun get(uid: String, id: String): AgentReceipt?

    @Insert
    suspend fun insert(receipt: AgentReceipt)

    @Query("SELECT * FROM agent_receipts WHERE userId=:uid AND confirmed=0")
    suspend fun pending(uid: String): List<AgentReceipt>

    @Query("UPDATE agent_receipts SET alarms='[]' WHERE userId=:uid AND outputId=:id")
    suspend fun scheduled(uid: String, id: String)

    @Query("UPDATE agent_receipts SET confirmed=1 WHERE userId=:uid AND outputId=:id")
    suspend fun confirm(uid: String, id: String)
}
