package com.fintech.payment.domain.entity

import com.fintech.payment.domain.vo.AccountId
import com.fintech.payment.domain.vo.Money
import com.fintech.payment.domain.vo.TransactionId
import java.time.Instant

enum class TransactionStatus {
    PENDING, COMPLETED, FAILED, ROLLED_BACK
}

class LedgerEntry (
    val transactionId: TransactionId,
    val sourceAccountId: AccountId,
    val destinationAccountId: AccountId,
    val amount: Money,
    status: TransactionStatus,
    val createdAt: Instant = Instant.now()
){

    var status: TransactionStatus = status
        private set

    fun markCompleted() {
        require(status == TransactionStatus.PENDING) {
            "Only PENDING transactions can be completed"
        }

        this.status = TransactionStatus.COMPLETED
    }

    fun markFailed() {
        require(status == TransactionStatus.PENDING) {
            "Only PENDING transactions can be failed"
        }
        this.status = TransactionStatus.FAILED
    }

    fun markRolledBack() {
       require(status == TransactionStatus.COMPLETED || status == TransactionStatus.FAILED) {
           "Only COMPLETED or FAILED transactions can be rolled back"
       }
        this.status = TransactionStatus.PENDING
    }

    override fun equals(other: Any?): Boolean {
        if (this == other) return true
        if (other !is LedgerEntry) return false

        return transactionId == other.transactionId
    }

    override fun hashCode(): Int = transactionId.hashCode()
}