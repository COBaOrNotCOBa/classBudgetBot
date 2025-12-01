package domain.service

import domain.model.Balance
import domain.model.Child
import sheets.BalancesRepository
import java.math.BigDecimal

class BalanceServiceImpl(
    private val balancesRepository: BalancesRepository
) : BalanceService {

    override fun getBalanceForChild(child: Child): Balance? {
        return balancesRepository.getBalanceForChild(child.name)
    }

    override fun getAllBalances(): List<Balance> {
        return balancesRepository.getAllBalances()
    }

    override fun getTotalClassBalance(): BigDecimal? =
        balancesRepository.getTotalClassBalance()
}
