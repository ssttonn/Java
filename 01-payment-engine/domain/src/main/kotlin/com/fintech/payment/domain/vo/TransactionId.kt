package com.fintech.payment.domain.vo

@JvmInline
value class TransactionId(val value: String) {
    init {
        require(value.isNotBlank()) {
            "Transaction ID cannot be blank"
        }
    }
}