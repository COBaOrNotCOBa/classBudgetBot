package sheets

import config.ExpensesSheetRows
import config.SheetsConfig
import domain.model.Expense
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class ExpensesRepositoryImpl(
    private val sheetsClient: GoogleSheetsClientImpl,
    private val config: SheetsConfig
) : ExpensesRepository {

    private val dateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.yyyy")

    override fun findFirstFreeExpenseColumn(startColumnIndex: Int): Int {
        val sheetName = config.expensesSheetName
        val maxColumnsToScan = 50

        val startIndex = startColumnIndex
        val endIndex = startColumnIndex + maxColumnsToScan - 1

        val startLetter = columnIndexToLetter(startIndex)
        val endLetter = columnIndexToLetter(endIndex)

        // Читаем первую строку в диапазоне, например Main!E1:BB1
        val range = "$sheetName!$startLetter${1}:$endLetter${1}"
        val rows = sheetsClient.readRange(config.spreadsheetId, range)
        val headerRow = rows.firstOrNull() ?: emptyList()

        // Ищем первый ПУСТОЙ столбец в этом диапазоне
        val firstEmptyOffset = headerRow.indexOfFirst { cell ->
            cell == null || cell.isBlank()
        }

        return if (firstEmptyOffset >= 0) {
            // Нашли пустую ячейку внутри диапазона → берём её
            startColumnIndex + firstEmptyOffset
        } else {
            // Все просмотренные заняты → ставим следующий справа
            startColumnIndex + headerRow.size
        }
    }

    override fun writeExpenseColumn(
        columnIndex: Int,
        description: String,
        totalAmount: BigDecimal,
        date: LocalDate,
        tag: String
    ) {
        val sheetName = config.expensesSheetName
        val spreadsheetId = config.spreadsheetId

        // 1-я строка — описание
        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = ExpensesSheetRows.DESCRIPTION_ROW,
            columnIndex = columnIndex,
            value = description
        )

        // 2-я строка — сумма
        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = ExpensesSheetRows.AMOUNT_ROW,
            columnIndex = columnIndex,
            value = totalAmount.toPlainString()
        )

        // 40-я строка — дата
        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = ExpensesSheetRows.DATE_ROW,
            columnIndex = columnIndex,
            value = date.format(dateFormatter)
        )

        // 41-я строка — тег
        sheetsClient.writeCell(
            spreadsheetId = spreadsheetId,
            sheetName = sheetName,
            rowIndex = ExpensesSheetRows.TAG_ROW,
            columnIndex = columnIndex,
            value = tag
        )
    }

    override fun getAllExpenses(startColumnIndex: Int): List<Expense> {
        val sheetName = config.expensesSheetName
        val spreadsheetId = config.spreadsheetId
        val maxColumnsToScan = 50

        val startIndex = startColumnIndex
        val endIndex = startColumnIndex + maxColumnsToScan - 1

        val startLetter = columnIndexToLetter(startIndex)
        val endLetter = columnIndexToLetter(endIndex)

        // Читаем первую строку, чтобы понять, сколько реально расходов
        val headerRange = "$sheetName!$startLetter${1}:$endLetter${1}"
        val headerRows = sheetsClient.readRange(spreadsheetId, headerRange)
        val headerRow = headerRows.firstOrNull() ?: emptyList()
        val existingCount = headerRow.size

        if (existingCount == 0) return emptyList()

        val result = mutableListOf<Expense>()

        for (offset in 0 until existingCount) {
            val colIndex = startColumnIndex + offset
            val colLetter = columnIndexToLetter(colIndex)

            val colRange = "$sheetName!$colLetter${1}:$colLetter${41}"
            val colRows = sheetsClient.readRange(spreadsheetId, colRange)

            val description = colRows.getOrNull(0)?.getOrNull(0)?.trim().orEmpty()
            if (description.isEmpty()) {
                continue
            }

            val amountStr = colRows.getOrNull(1)?.getOrNull(0)?.trim().orEmpty()
            val amount = amountStr.toBigDecimalOrNull() ?: continue

            val dateStr = colRows.getOrNull(39)?.getOrNull(0)?.trim().orEmpty()
            val date = runCatching {
                LocalDate.parse(dateStr, dateFormatter)
            }.getOrDefault(LocalDate.MIN)

            val tag = colRows.getOrNull(40)?.getOrNull(0)?.trim().orEmpty()

            result += Expense(
                columnIndex = colIndex,
                description = description,
                totalAmount = amount,
                date = date,
                tag = tag
            )
        }

        return result
    }

    private fun columnIndexToLetter(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (i >= 0) {
            val rem = i % 26
            sb.append(('A'.code + rem).toChar())
            i = i / 26 - 1
        }
        return sb.reverse().toString()
    }
}
