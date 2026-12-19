package com.moji.xauusd.risk

import com.moji.xauusd.market.Direction
import kotlin.math.abs

data class RiskRewardInput(
    val direction: Direction,
    val entryPrice: Double,
    val stopPrice: Double,
    val target1Price: Double,
    val target2Price: Double,
    val spreadPrice: Double,
    val slippagePricePerSide: Double,
    val commissionPriceEquivalentPerUnit: Double,
    val swapPriceEquivalentPerUnit: Double,
    val riskFreeTriggerR: Double,
    val partialExitFractionAtTarget1: Double
)

data class RiskRewardPlan(
    val direction: Direction,
    val entryPrice: Double,
    val stopPrice: Double,
    val target1Price: Double,
    val target2Price: Double,
    val valid: Boolean,
    val stopDistance: Double,
    val totalRoundTripCost: Double,
    val netRiskPerUnit: Double,
    val target1NetReward: Double,
    val target2NetReward: Double,
    val target1R: Double,
    val target2R: Double,
    val riskFreeTriggerPrice: Double,
    val netBreakEvenStopPrice: Double,
    val partialExitFractionAtTarget1: Double,
    val errors: List<String>
)

object RiskRewardCalculator {
    fun calculate(input: RiskRewardInput): RiskRewardPlan {
        val errors = mutableListOf<String>()
        val values = listOf(
            input.entryPrice, input.stopPrice, input.target1Price, input.target2Price,
            input.spreadPrice, input.slippagePricePerSide,
            input.commissionPriceEquivalentPerUnit, input.swapPriceEquivalentPerUnit, input.riskFreeTriggerR,
            input.partialExitFractionAtTarget1
        )
        if (values.any { !it.isFinite() }) errors += "همه مقادیر باید عدد متناهی باشند."
        if (listOf(input.entryPrice, input.stopPrice, input.target1Price, input.target2Price).any { it <= 0.0 }) {
            errors += "قیمت ورود، حد ضرر و اهداف باید مثبت باشند."
        }
        if (input.direction == Direction.NEUTRAL) errors += "جهت معامله مشخص نیست."
        if (input.spreadPrice < 0 || input.slippagePricePerSide < 0 || input.commissionPriceEquivalentPerUnit < 0) {
            errors += "هزینه‌های اجرا نمی‌توانند منفی باشند."
        }
        if (input.riskFreeTriggerR <= 0.0) errors += "آستانه انتقال به ریسک صفر باید مثبت و صریح باشد."
        if (input.partialExitFractionAtTarget1 !in 0.0..1.0 || input.partialExitFractionAtTarget1 == 0.0 || input.partialExitFractionAtTarget1 == 1.0) {
            errors += "درصد برداشت بخشی باید بین صفر و یک باشد."
        }
        val sign = if (input.direction == Direction.BULLISH) 1.0 else -1.0
        val stopDistance = sign * (input.entryPrice - input.stopPrice)
        val reward1 = sign * (input.target1Price - input.entryPrice)
        val reward2 = sign * (input.target2Price - input.entryPrice)
        if (stopDistance <= 0.0) errors += "حد ضرر در سمت نامعتبر قرار دارد."
        if (reward1 <= 0.0 || reward2 <= reward1) errors += "اهداف سود باید در جهت معامله و TP2 دورتر از TP1 باشند."
        if (input.riskFreeTriggerR > 0.0 && stopDistance > 0.0 &&
            stopDistance * input.riskFreeTriggerR >= reward1
        ) errors += "شرط انتقال به ریسک صفر باید پیش از هدف اول فعال شود."
        val cost = input.spreadPrice + 2.0 * input.slippagePricePerSide + input.commissionPriceEquivalentPerUnit + input.swapPriceEquivalentPerUnit
        val netRisk = stopDistance + cost
        val netReward1 = reward1 - cost
        val netReward2 = reward2 - cost
        if (netRisk <= 0.0) errors += "ریسک خالص پس از هزینه‌ها باید مثبت باشد."
        if (netReward1 <= 0.0 || netReward2 <= 0.0) errors += "هزینه اجرا سود خالص هدف را از بین می‌برد."
        val trigger = input.entryPrice + sign * stopDistance * input.riskFreeTriggerR
        val breakEvenStop = input.entryPrice + sign * cost
        return RiskRewardPlan(
            input.direction, input.entryPrice, input.stopPrice, input.target1Price, input.target2Price,
            errors.isEmpty(), stopDistance, cost, netRisk, netReward1, netReward2,
            if (netRisk > 0.0) netReward1 / netRisk else 0.0,
            if (netRisk > 0.0) netReward2 / netRisk else 0.0,
            trigger, breakEvenStop, input.partialExitFractionAtTarget1, errors
        )
    }
}
