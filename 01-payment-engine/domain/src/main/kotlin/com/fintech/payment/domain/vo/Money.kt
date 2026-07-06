package com.fintech.payment.domain.vo

import java.math.BigDecimal
import java.math.RoundingMode

class Money private constructor(
    val amount: BigDecimal,
    val currency: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Money) return false
        return this.currency == other.currency && this.amount.compareTo(other.amount) == 0
    }

    override fun hashCode(): Int {
        return 31 * amount.stripTrailingZeros().hashCode() + currency.hashCode()
    }

    override fun toString(): String = "$amount $currency"

    companion object {
        private const val DEFAULT_SCALE = 4

        fun of(amount: BigDecimal, currency: String): Money {
            require(currency.isNotBlank()) { "Currency cannot be blank" }

            val normalizedAmount = amount.setScale(DEFAULT_SCALE, RoundingMode.HALF_EVEN)

            return Money(normalizedAmount, currency.uppercase())
        }
        fun zero(currency: String): Money = of(BigDecimal.ZERO, currency)
    }

    operator fun plus(other: Money): Money {
        require(this.currency == other.currency) {
            "Cannot add money with different currencies: ${this.currency} and ${other.currency}"
        }

        return Money(
            this.amount + other.amount,
            this.currency
        )
    }

    operator fun minus(other: Money): Money {
        require(this.currency == other.currency) {
            "Cannot subtract money with different currencies: ${this.currency} and ${other.currency}"
        }
        return Money(
            amount = this.amount.subtract(other.amount),
            currency = this.currency
        )
    }

    fun isGreaterThan(other: Money): Boolean {
        require(this.currency == other.currency) { "Cannot compare different currencies" }
        return this.amount > other.amount
    }
    fun isLessThan(other: Money): Boolean {
        require(this.currency == other.currency) { "Cannot compare different currencies" }
        return this.amount < other.amount
    }
    fun isLessThanZero(): Boolean {
        return this.amount < BigDecimal.ZERO
    }

    fun isGreaterThanZero(): Boolean {
        return this.amount > BigDecimal.ZERO
    }
}