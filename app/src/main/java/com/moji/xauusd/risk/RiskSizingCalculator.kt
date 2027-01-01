package com.moji.xauusd.risk

import com.moji.xauusd.market.Direction
import kotlin.math.abs
import kotlin.math.floor

/**
 * Broker-specific lot sizing. Tick value and contract increments must be supplied by the user
 * from the exact account's contract specification; no universal XAUUSD contract is assumed.
 */
data class RiskSizingInput(
    val direction: Direction,
    val accountBalance: Double,
    val riskPercent: Double,
    val entryPrice: Double,
    val stopPrice: Double,
    /** Full spread expressed as an XAUUSD price distance. */
    val spreadPrice: Double,
    /** Adverse slippage per side, expressed as an XAUUSD price distance. */
    val slippagePricePerSide: Double,
    val tickSize: Double,
    /** Monetary value of one tick for one full lot, in the account currency. */
    val tickValuePerLot: Double,
    val roundTripCommissionPerLot: Double,
    val swapRiskBufferPerLot: Double,
    val minimumLot: Double,
    val lotStep: Double,
    val maximumLot: Double
)

data class RiskSizingPlan(
    val valid: Boolean,
    val riskBudget: Double,
    val stopDistancePrice: Double,
    val executionBufferPrice: Double,
    val riskPerLot: Double,
    val rawLotSize: Double?,
    val suggestedLotSize: Double?,
    val estimatedLossAtStop: Double?,
    val estimatedRiskPercent: Double?,
    val cappedByMaximumLot: Boolean,
    val errors: List<String>
)

object RiskSizingCalculator {
    fun calculate(input: RiskSizingInput): RiskSizingPlan {
        val errors = mutableListOf<String>()
        val values = listOf(
            input.accountBalance, input.riskPercent, input.entryPrice, input.stopPrice,
            input.spreadPrice, input.slippagePricePerSide, input.tickSize,
            input.tickValuePerLot, input.roundTripCommissionPerLot, input.swapRiskBufferPerLot,
            input.minimumLot, input.lotStep, input.maximumLot
        )
        if (values.any { !it.isFinite() }) errors += "همهٔ ورودی‌ها باید عدد متناهی باشند."
        if (input.direction == Direction.NEUTRAL) errors += "جهت معامله باید خرید یا فروش باشد."
        if (input.accountBalance <= 0.0) errors += "موجودی حساب باید مثبت باشد."
        if (input.riskPercent <= 0.0 || input.riskPercent > 100.0) {
            errors += "درصد ریسک باید بزرگ‌تر از صفر و حداکثر ۱۰۰ باشد."
        }
        if (input.entryPrice <= 0.0 || input.stopPrice <= 0.0) {
            errors += "قیمت ورود و حد ضرر باید مثبت باشند."
        }
        if (input.spreadPrice < 0.0 || input.slippagePricePerSide < 0.0 ||
            input.roundTripCommissionPerLot < 0.0 || input.swapRiskBufferPerLot < 0.0
        ) errors += "هزینه‌ها و بافرهای اجرا نمی‌توانند منفی باشند."
        if (input.tickSize <= 0.0 || input.tickValuePerLot <= 0.0) {
            errors += "اندازه و ارزش تیک باید از مشخصات دقیق قرارداد بروکر وارد شوند."
        }
        if (input.minimumLot <= 0.0 || input.lotStep <= 0.0 ||
            input.maximumLot < input.minimumLot
        ) errors += "حداقل لات، گام لات یا حداکثر لات نامعتبر است."

        val stopDistance = abs(input.entryPrice - input.stopPrice)
        if (input.direction == Direction.BULLISH && input.stopPrice >= input.entryPrice) {
            errors += "در خرید، حد ضرر باید پایین‌تر از ورود باشد."
        }
        if (input.direction == Direction.BEARISH && input.stopPrice <= input.entryPrice) {
            errors += "در فروش، حد ضرر باید بالاتر از ورود باشد."
        }
        if (stopDistance <= 0.0) errors += "فاصلهٔ حد ضرر باید مثبت باشد."

        val budget = input.accountBalance * input.riskPercent / 100.0
        val buffer = input.spreadPrice + 2.0 * input.slippagePricePerSide
        val riskPerLot = if (input.tickSize > 0.0 && input.tickValuePerLot > 0.0) {
            ((stopDistance + buffer) / input.tickSize) * input.tickValuePerLot +
                input.roundTripCommissionPerLot + input.swapRiskBufferPerLot
        } else 0.0
        if (!riskPerLot.isFinite() || riskPerLot <= 0.0) {
            errors += "زیان برآوردی هر لات معتبر نیست."
        }

        if (errors.isNotEmpty()) {
            return RiskSizingPlan(
                valid = false,
                riskBudget = budget.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                stopDistancePrice = stopDistance.takeIf { it.isFinite() } ?: 0.0,
                executionBufferPrice = buffer.takeIf { it.isFinite() } ?: 0.0,
                riskPerLot = riskPerLot.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                rawLotSize = null,
                suggestedLotSize = null,
                estimatedLossAtStop = null,
                estimatedRiskPercent = null,
                cappedByMaximumLot = false,
                errors = errors.distinct()
            )
        }

        val rawLots = budget / riskPerLot
        if (!rawLots.isFinite() || rawLots <= 0.0) {
            errors += "حجم محاسبه‌شده معتبر نیست."
            return RiskSizingPlan(false, budget, stopDistance, buffer, riskPerLot,
                null, null, null, null, false, errors)
        }

        // Always round down to the broker's lot step so the chosen size never exceeds
        // the stated risk budget due only to lot-step rounding.
        val cappedRaw = minOf(rawLots, input.maximumLot)
        val stepCount = floor(cappedRaw / input.lotStep + 1e-10)
        val lots = stepCount * input.lotStep
        val normalizedLots = lots.coerceAtMost(input.maximumLot)
        if (normalizedLots + 1e-10 < input.minimumLot) {
            errors += "حجم مجاز از حداقل لات بروکر کمتر است؛ با این فاصلهٔ حد ضرر معامله رد می‌شود."
            return RiskSizingPlan(
                valid = false,
                riskBudget = budget,
                stopDistancePrice = stopDistance,
                executionBufferPrice = buffer,
                riskPerLot = riskPerLot,
                rawLotSize = rawLots,
                suggestedLotSize = null,
                estimatedLossAtStop = null,
                estimatedRiskPercent = null,
                cappedByMaximumLot = false,
                errors = errors
            )
        }
        val actualLoss = normalizedLots * riskPerLot
        val actualRiskPercent = actualLoss / input.accountBalance * 100.0
        if (actualLoss > budget + maxOf(1e-8, budget * 1e-9)) {
            errors += "حجم گرد‌شده از بودجهٔ ریسک عبور می‌کند؛ محاسبه رد شد."
        }
        return RiskSizingPlan(
            valid = errors.isEmpty(),
            riskBudget = budget,
            stopDistancePrice = stopDistance,
            executionBufferPrice = buffer,
            riskPerLot = riskPerLot,
            rawLotSize = rawLots,
            suggestedLotSize = normalizedLots.takeIf { errors.isEmpty() },
            estimatedLossAtStop = actualLoss.takeIf { errors.isEmpty() },
            estimatedRiskPercent = actualRiskPercent.takeIf { errors.isEmpty() },
            cappedByMaximumLot = rawLots > input.maximumLot,
            errors = errors
        )
    }
}
