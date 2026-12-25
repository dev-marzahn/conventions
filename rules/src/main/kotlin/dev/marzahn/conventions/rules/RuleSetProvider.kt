@file:Suppress("MatchingDeclarationName")

package dev.marzahn.conventions.rules

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class ConventionsRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")
    override fun instance() = RuleSet(
        ruleSetId,
        listOf(
            ::NewApi,
            ::RestatedDesignValue,
            ::FallbackWithoutCause,
            ::RunBlockingOutsideMain,
            ::StateWrittenDuringLayout,
            ::FreshRememberKey,
            ::MigrationCallsLiveCode,
            ::MeasuredTimeAssertion,
            ::RealTimeWait,
            ::UnresolvedCode,
        ),
    )
}
