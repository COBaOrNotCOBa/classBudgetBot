package domain.service

import domain.model.*
import sheets.PaymentsRepository
import java.math.BigDecimal
import java.time.Instant

class PaymentServiceImpl(
    private val paymentsRepository: PaymentsRepository
) : PaymentService {

    override fun registerPayment(
        parent: Parent,
        child: Child,
        amount: BigDecimal,
        destination: DestinationType,
        receiptLink: String?,
        note: String?
    ): Int {
        return paymentsRepository.appendPaymentRow(
            timestamp = Instant.now(),
            childName = child.name,
            parentName = parent.name,
            amount = amount,
            receiptLink = receiptLink,
            destination = destination,
            note = note
        )
    }

    override fun getPaymentsForParent(
        parent: Parent,
        child: Child
    ): List<Payment> {
        return paymentsRepository.getPaymentsForParent(
            parentName = parent.name,
            childName = child.name
        )
    }

    override fun getAllPayments(): List<Payment> =
        paymentsRepository.getAllPayments()
}
