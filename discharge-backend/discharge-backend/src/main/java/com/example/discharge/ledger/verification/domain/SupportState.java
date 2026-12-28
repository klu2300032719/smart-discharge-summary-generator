package com.example.discharge.ledger.verification.domain;

/**
 * L2: does the located text state the value (textual claim only)? TEXTUALLY_SUPPORTED never means the
 * value is clinically correct.
 */
public enum SupportState { UNSUPPORTED, AMBIGUOUS, TEXTUALLY_SUPPORTED, NOT_ASSESSED }