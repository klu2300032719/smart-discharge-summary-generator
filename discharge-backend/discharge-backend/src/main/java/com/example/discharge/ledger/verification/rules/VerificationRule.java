package com.example.discharge.ledger.verification.rules;

/**
 * One independently testable check.
 *
 * Contract (checked by architecture tests where possible):
 *  - DETERMINISTIC: the result depends only on the RuleContext. No clock, randomness, network, database,
 *    Spring beans or mutable static state.
 *  - READ-ONLY: a rule never modifies, corrects, approves or rejects anything.
 *  - HONEST: when a rule cannot assess a fact (unsupported language, unparseable value, missing data) it
 *    must emit a NOT_ASSESSED or NOT_APPLICABLE outcome with a reason. It must never report PASS by
 *    default, and must never guess or invent clinical information.
 *  - Findings must carry the rule's own id and version.
 *  - It is a text check. A PASS means "no discrepancy found by this rule", not clinical correctness.
 */
public interface VerificationRule {

    /** Stable id, e.g. "E03". */
    String id();

    /** Bump whenever the logic changes: it is part of finding identity and run reproducibility. */
    String version();

    String description();

    RuleResult evaluate(RuleContext context);
}