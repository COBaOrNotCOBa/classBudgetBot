package sheets

import config.BalancesSheetColumns
import config.SheetsConfig
import domain.model.Balance
import java.math.BigDecimal

class BalancesRepositoryImpl(
    private val sheetsClient: GoogleSheetsClientImpl,
    private val config: SheetsConfig
) : BalancesRepository {

    override fun getAllBalances(): List<Balance> {
        // Читаем диапазон, где:
        // - первый столбец диапазона — имя ребёнка
        // - последний столбец диапазона — баланс
        val values = sheetsClient.readRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = config.balancesRange
        )

        if (values.isEmpty()) return emptyList()

        // если первая строка — заголовки, пропускаем её
        return values
            .drop(1)
            .mapNotNull { row ->
                fun cell(col: Int): String? = row.getOrNull(col)?.trim()
                val childName = cell(BalancesSheetColumns.CHILD_NAME)
                val balanceStr = row.lastOrNull()?.trim()

                if (childName.isNullOrEmpty() || balanceStr.isNullOrEmpty()) {
                    null
                } else {
                    val amount = parseBigDecimal(balanceStr) ?: return@mapNotNull null
                    Balance(
                        childName = childName,
                        amount = amount
                    )
                }
            }
    }

    override fun getBalanceForChild(childName: String): Balance? {
        return getAllBalances()
            .firstOrNull { it.childName == childName }
    }

    private fun parseBigDecimal(raw: String): BigDecimal? {
        // На случай, если в таблице запятая как разделитель
        val normalized = raw.replace(" ", "").replace(",", ".")
        return try {
            BigDecimal(normalized)
        } catch (_: NumberFormatException) {
            null
        }
    }

    override fun getTotalClassBalance(): BigDecimal? {
        // balancesRange у нас вида "Main!B:AL"
        val sheetName = config.balancesRange.substringBefore("!")    // "Main"
        val lastColumn = config.balancesRange.substringAfter(":")    // "AL"

        val range = "$sheetName!${lastColumn}2"  // например: "Main!AL2"

        val rows = sheetsClient.readRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = range
        )

        val cell = rows.firstOrNull()?.firstOrNull()?.trim()
            ?: return null

        return cell.replace(",", ".").toBigDecimalOrNull()
    }
}
