package domain.service

import config.SheetsConfig
import domain.model.Expense
import sheets.ExpensesRepository
import java.math.BigDecimal
import java.time.LocalDate

class ExpenseServiceImpl(
    private val expensesRepository: ExpensesRepository,
    private val sheetsConfig: SheetsConfig
) : ExpenseService {

    override fun addExpense(
        description: String,
        totalAmount: BigDecimal,
        date: LocalDate,
        tag: String
    ): Expense {
        val startColumnIndex = sheetsConfig.expensesStartColumnIndex
        val columnIndex = expensesRepository.findFirstFreeExpenseColumn(startColumnIndex)

        expensesRepository.writeExpenseColumn(
            columnIndex = columnIndex,
            description = description,
            totalAmount = totalAmount,
            date = date,
            tag = tag
        )

        val all = expensesRepository.getAllExpenses(startColumnIndex)
        return all.firstOrNull { it.columnIndex == columnIndex } ?: Expense(
            columnIndex = columnIndex,
            description = description,
            totalAmount = totalAmount,
            date = date,
            tag = tag
        )
    }

    override fun getAllExpenses(): List<Expense> {
        val startColumnIndex = sheetsConfig.expensesStartColumnIndex
        return expensesRepository.getAllExpenses(startColumnIndex)
    }
}
