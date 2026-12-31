package com.example.discharge.ledger.verification.domain;

/** Outcome of one rule for one fact. Absence of a finding is not the same as PASS: NOT_ASSESSED is explicit. */
public enum RuleOutcomeStatus { PASS, FINDING, NOT_APPLICABLE, NOT_ASSESSED }