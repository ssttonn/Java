package com.fintech.payment.domain.entity

import com.fintech.payment.domain.vo.AccountId
import com.fintech.payment.domain.vo.Money

enum class WalletStatus {
    ACTIVE, LOCKED, CLOSED
}

class Wallet(val id: AccountId, var balance: Money, var status: WalletStatus) {
    fun debit(amount: Money) {
        require(status == WalletStatus.ACTIVE) {
            "Wallet is closed or locked"
        }
        require(amount.isGreaterThanZero()) { "Debit amount must be positive" }
        require(!balance.isLessThan(amount))

        this.balance -= amount
    }

    fun credit(amount: Money) {
        require(status == WalletStatus.ACTIVE) {
            "Wallet is closed or locked"
        }

        this.balance += amount
    }
}