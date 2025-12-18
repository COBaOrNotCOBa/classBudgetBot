package config

data class SheetsConfig(
    val spreadsheetId: String,
    val childrenRange: String,
    val balancesRange: String,
    val incomeRange: String,
    // Лист с расходами (у тебя это тот же Main)
    val expensesSheetName: String,
    // С какого столбца начинаются расходы (0-based: A=0, B=1, ..., E=4)
    val expensesStartColumnIndex: Int,
)

/**
 * Схема листа с приходами (переводами).
 * Используется для чтения/записи строк в incomeRange.
 *
 * Строка выглядит так:
 *  0 - TIMESTAMP
 *  1 - CHILD
 *  2 - PARENT_NAME
 *  3 - AMOUNT
 *  4 - RECEIPT (fileId или префиксированный формат "doc:..." / "photo:...")
 *  5 - DESTINATION (DestinationType.name)
 *  6 - NOTE (комментарий/тег)
 *  7 - STATUS (OK / пусто)
 */
object IncomeSheetColumns {
    const val TIMESTAMP = 0
    const val CHILD = 1
    const val PARENT_NAME = 2
    const val AMOUNT = 3
    const val RECEIPT = 4
    const val DESTINATION = 5
    const val NOTE = 6
    const val STATUS = 7
}

/**
 * Схема листа ListOfChildren.
 * Диапазон childrenRange = "ListOfChildren!A:C"
 *
 *  0 - PARENT_ID (telegramId)
 *  1 - CHILD_NAME
 *  2 - PARENT_NAME
 */
object ChildrenSheetColumns {
    const val PARENT_ID = 0
    const val CHILD_NAME = 1
    const val PARENT_NAME = 2
    const val LAST_SEEN = 4
}

/**
 * Схема листа с балансами.
 * balancesRange, например "Main!B:AL"
 *
 * Здесь индексы даны относительно начала balancesRange.
 * То есть:
 *  0 - CHILD_NAME (столбец B листа)
 *  last - BALANCE (последний столбец диапазона, например AL)
 */
object BalancesSheetColumns {
    const val CHILD_NAME = 0
    // индекс баланса удобнее высчитывать как "последний столбец в строке"
    // поэтому константу не задаём жёстко, а считаем в репозитории.
}

/**
 * Схема листа с расходами.
 * Здесь не столько столбцы, сколько "ключевые строки":
 *
 *  1-я строка  (rowIndex = 0)  - описание расхода
 *  2-я строка  (rowIndex = 1)  - сумма
 *  40-я строка (rowIndex = 39) - дата
 *  41-я строка (rowIndex = 40) - тег
 */
object ExpensesSheetRows {
    const val DESCRIPTION_ROW = 0      // 1-я строка
    const val AMOUNT_ROW = 1          // 2-я строка
    const val DATE_ROW = 39           // 40-я
    const val TAG_ROW = 40            // 41-я
}
