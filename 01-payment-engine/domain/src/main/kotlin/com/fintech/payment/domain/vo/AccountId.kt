package com.fintech.payment.domain.vo

@JvmInline
value class AccountId(val value: String) {
    init {
        require(value.isNotBlank()) {
            "Account ID cannot be blank"
        }
    }
}