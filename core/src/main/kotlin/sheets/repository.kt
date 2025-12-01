package sheets

import domain.model.*
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/**
 * Репозиторий привязок родитель–ребёнок (лист ListOfChildren).
 */
interface ChildrenRepository {
    /**
     * Возвращает все строки из листа ListOfChildren.
     * parentId, childName, parentName
     */
    fun getAllMappings(): List<Triple<Long, String, String>>

    /**
     * Добавляет новую привязку родитель–ребёнок в лист ListOfChildren.
     */
    fun addMapping(parentId: Long, childName: String, parentName: String)

    /**
     * Открепляет родителя от ребёнка:
     *  - очищает колонку PARENT_ID,
     *   переносит старый id в архивный столбец (D).
     *
     * @return true, если строка найдена и обновлена.
     */
    fun archiveMapping(parentId: Long, childName: String): Boolean
}

/**
 * Репозиторий приходов (лист с поступлениями).
 */
interface PaymentsRepository {

    fun appendPaymentRow(
        timestamp: Instant,
        childName: String,
        parentName: String,
        amount: BigDecimal,
        receiptLink: String?,
        destination: DestinationType,
        note: String?
    ): Int

    /**
     * Все платежи по родителю (по имени родителя и/или ребёнка).
     * Реальный критерий отфильтруем в реализации.
     */
    fun getPaymentsForParent(
        parentName: String,
        childName: String
    ): List<Payment>

    fun getAllPayments(): List<Payment>

    /**
     * Установить статус подтверждения для строки листа приходов.
     * sheetRowNumber — номер строки в Google Sheets (2,3,...; 1 — заголовок).
     */
    fun setPaymentConfirmed(sheetRowNumber: Int, confirmed: Boolean)
}

/**
 * Репозиторий балансов (основной лист со столбцом AL).
 */
interface BalancesRepository {

    /**
     * Баланс по конкретному ребёнку (по его имени/ключу).
     */
    fun getBalanceForChild(childName: String): Balance?

    /**
     * Балансы по всем детям (по всему диапазону).
     */
    fun getAllBalances(): List<Balance>

    /**
     * Общий баланс по классу (ячейка AL2).
     */
    fun getTotalClassBalance(): BigDecimal?
}

/**
 * Репозиторий расходов (лист расходов).
 */
interface ExpensesRepository {

    /**
     * Находит первый свободный столбец под новый расход, начиная с заданного индекса (например, столбец E).
     */
    fun findFirstFreeExpenseColumn(startColumnIndex: Int): Int

    /**
     * Записывает описание, сумму, дату и тег в заданный столбец
     * (строки 1, 2, 40, 41 по договорённости).
     */
    fun writeExpenseColumn(
        columnIndex: Int,
        description: String,
        totalAmount: BigDecimal,
        date: LocalDate,
        tag: String
    )

    /**
     * Опционально: чтение всех расходов, если понадобится.
     */
    fun getAllExpenses(startColumnIndex: Int): List<Expense>
}
