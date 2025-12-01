package sheets

import config.IncomeSheetColumns
import config.SheetsConfig
import domain.model.DestinationType
import domain.model.Payment
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class PaymentsRepositoryImpl(
    private val sheetsClient: GoogleSheetsClientImpl,
    private val config: SheetsConfig
) : PaymentsRepository {

    private val formatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
    private val zoneId: ZoneId = ZoneId.systemDefault()

    override fun appendPaymentRow(
        timestamp: Instant,
        childName: String,
        parentName: String,
        amount: BigDecimal,
        receiptLink: String?,
        destination: DestinationType,
        note: String?
    ): Int {
        val timestampString = formatter
            .withZone(zoneId)
            .format(timestamp)

        val row = MutableList<Any?>(IncomeSheetColumns.STATUS + 1) { "" }

        row[IncomeSheetColumns.TIMESTAMP]   = timestampString
        row[IncomeSheetColumns.CHILD]       = childName
        row[IncomeSheetColumns.PARENT_NAME] = parentName
        row[IncomeSheetColumns.AMOUNT]      = amount.toPlainString()
        row[IncomeSheetColumns.RECEIPT]     = receiptLink ?: ""
        row[IncomeSheetColumns.DESTINATION] = destination.name
        row[IncomeSheetColumns.NOTE]        = note ?: ""
        row[IncomeSheetColumns.STATUS]      = ""   // изначально не подтверждён

        val existingRows = sheetsClient.readRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = config.incomeRange
        )
        val sheetRowNumber = existingRows.size + 1

        sheetsClient.appendRowToRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = config.incomeRange,
            values = listOf(row)
        )

        return sheetRowNumber
    }


    override fun getPaymentsForParent(
        parentName: String,
        childName: String
    ): List<Payment> {
        // ВАЖНО: игнорируем parentName, берём все платежи по ребёнку
        return getAllPayments()
            .filter { it.childName == childName }
    }

    override fun getAllPayments(): List<Payment> {
        val rawRows: List<List<String?>> = sheetsClient.readRange(
            spreadsheetId = config.spreadsheetId,
            rangeA1 = config.incomeRange
        )

        if (rawRows.isEmpty()) return emptyList()

        return rawRows
            .drop(1) // заголовок
            .mapIndexedNotNull { index, row ->
                val sheetRowNumber = index + 2 // 2-я строка в листе

                fun cell(col: Int): String? = row.getOrNull(col)?.trim()

                val tsStr    = cell(IncomeSheetColumns.TIMESTAMP)
                val child    = cell(IncomeSheetColumns.CHILD)
                val parent   = cell(IncomeSheetColumns.PARENT_NAME)
                val amountStr= cell(IncomeSheetColumns.AMOUNT)
                val receipt  = cell(IncomeSheetColumns.RECEIPT)
                val destStr  = cell(IncomeSheetColumns.DESTINATION)
                val note     = cell(IncomeSheetColumns.NOTE)
                val statusStr= cell(IncomeSheetColumns.STATUS)

                if (child.isNullOrEmpty() || parent.isNullOrEmpty() || amountStr.isNullOrEmpty()) {
                    return@mapIndexedNotNull null
                }

                val amount = amountStr.toBigDecimalOrNull() ?: return@mapIndexedNotNull null

                val destination = destStr
                    ?.let { runCatching { DestinationType.valueOf(it) }.getOrNull() }
                    ?: DestinationType.OTHER

                val confirmed = statusStr.equals("OK", ignoreCase = true) ||
                        statusStr.equals("YES", ignoreCase = true) ||
                        statusStr.equals("TRUE", ignoreCase = true)

                val timestamp = tsStr
                    ?.let {
                        runCatching {
                            LocalDateTime.parse(it, formatter)
                                .atZone(zoneId)
                                .toInstant()
                        }.getOrNull()
                    }
                    ?: Instant.EPOCH

                Payment(
                    timestamp = timestamp,
                    childName = child,
                    parentName = parent,
                    amount = amount,
                    destination = destination,
                    receiptLink = receipt?.ifEmpty { null },
                    note = note?.ifEmpty { null },
                    confirmed = confirmed,
                    sheetRowNumber = sheetRowNumber
                )
            }
    }

    override fun setPaymentConfirmed(sheetRowNumber: Int, confirmed: Boolean) {
        val spreadsheetId = config.spreadsheetId

        // incomeRange вида "Лист!A:H"
        val sheetName = config.incomeRange.substringBefore("!")
        val lastColumn = config.incomeRange.substringAfter(":") // например "H"

        val range = "$sheetName!$lastColumn$sheetRowNumber"

        val value = if (confirmed) "OK" else ""

        sheetsClient.writeRange(
            spreadsheetId = spreadsheetId,
            rangeA1 = range,
            values = listOf(listOf<Any?>(value))
        )
    }
}
