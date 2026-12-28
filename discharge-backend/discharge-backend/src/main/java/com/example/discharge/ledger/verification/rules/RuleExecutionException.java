package com.example.discharge.ledger.verification.rules;

/** A rule failed. The run must fail; a crashed rule is never treated as "no findings". */
public class RuleExecutionException extends RuntimeException {

    private final String ruleId;

    public RuleExecutionException(String ruleId, Throwable cause) {
        super("Rule " + ruleId + " failed: " + cause.getClass().getSimpleName(), cause);
        this.ruleId = ruleId;
    }

    public String ruleId() {
        return ruleId;
    }
}