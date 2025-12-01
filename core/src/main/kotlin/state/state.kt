package state

import java.math.BigDecimal
import java.time.LocalDate

sealed class ConversationState() {
    data class PayState(
        val step: PayStep,
        val amount: BigDecimal? = null,
        val destinationRaw: String? = null,
        val receiptLink: String? = null,
        val note: String? = null
    ) : ConversationState()

    enum class PayStep {
        WAITING_FOR_AMOUNT,
        WAITING_FOR_DESTINATION,
        WAITING_FOR_RECEIPT_DECISION,
        WAITING_FOR_RECEIPT_FILE,
        WAITING_FOR_NOTE,
    }

    data class AddExpenseState(
        val step: AddExpenseStep,
        val description: String? = null,
        val totalAmount: BigDecimal? = null,
        val tag: String? = null,
        val date: LocalDate? = null
    ) : ConversationState()

    enum class AddExpenseStep {
        WAITING_FOR_DESCRIPTION,
        WAITING_FOR_AMOUNT,
        WAITING_FOR_TAG,
        WAITING_FOR_DATE,
    }

    data class RequestAccessState(
        val step: RequestAccessStep
    ) : ConversationState()

    enum class RequestAccessStep {
        WAITING_FOR_MESSAGE
    }
}

/**
 * Хранилище состояний пользователей.
 * На первом этапе можно сделать in-memory реализацию.
 */
interface ConversationStateStore {

    fun getState(userId: Long): ConversationState?

    fun setState(userId: Long, state: ConversationState)

    fun clearState(userId: Long)
}
