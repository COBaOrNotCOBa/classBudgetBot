package domain.model

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

data class Parent(
    val telegramId: Long,
    val username: String?,
    val name: String,          // ParentName из таблицы
)

data class Child(
    val key: String,           // текстовое поле Child, которое используем как уникальный ключ
    val name: String,          // обычно совпадает с key
    val className: String? = null
)

enum class DestinationType {
    PHONE,      // перевод по номеру телефона
    ACCOUNT,    // перевод на номер счёта
    OTHER
}


data class Payment(
    val timestamp: Instant,
    val childName: String,
    val parentName: String,
    val amount: BigDecimal,
    val destination: DestinationType,
    val receiptLink: String?,
    val note: String?,
    val confirmed: Boolean,
    val sheetRowNumber: Int,
)

data class Expense(
    val columnIndex: Int,
    val description: String,
    val totalAmount: BigDecimal,
    val date: LocalDate,
    val tag: String,
)

data class Balance(
    val childName: String,
    val amount: BigDecimal
)
