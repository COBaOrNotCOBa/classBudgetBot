package domain.service

import domain.model.*
import java.math.BigDecimal
import java.time.LocalDate

interface ChildrenService {

    fun getChildByParent(telegramId: Long): Child?

    fun getParentsByChild(childName: String): List<Parent>

    fun getAllParentChildMappings(): List<Pair<Parent, Child>>

    fun getParentByTelegramId(telegramId: Long): Parent?
}

interface PaymentService {

    /**
     * Регистрирует новый платёж (вызов из /pay).
     * Внутри:
     *  - формирует сущность Payment,
     *  - пишет строку в лист поступлений.
     */
    fun registerPayment(
        parent: Parent,
        child: Child,
        amount: BigDecimal,
        destination: DestinationType,
        receiptLink: String?,
        note: String?
    ): Int

    /**
     * Список всех платежей для родителя по его ребёнку.
     */
    fun getPaymentsForParent(
        parent: Parent,
        child: Child
    ): List<Payment>

    fun getAllPayments(): List<Payment>
}

interface BalanceService {

    /**
     * Баланс по конкретному ребёнку.
     */
    fun getBalanceForChild(child: Child): Balance?

    /**
     * Балансы по всем детям.
     */
    fun getAllBalances(): List<Balance>

    /**
     * Общий баланс по классу (строка AL2).
     */
    fun getTotalClassBalance(): BigDecimal?
}

interface ExpenseService {

    /**
     * Добавляет новую статью расхода в виде нового столбца:
     *  - описание в строку 1
     *  - сумму в строку 2
     *  - дату в строку 40
     *  - тег в строку 41.
     */
    fun addExpense(
        description: String,
        totalAmount: BigDecimal,
        date: LocalDate,
        tag: String
    ): Expense

    fun getAllExpenses(): List<Expense>
}
