package com.example.discharge.ledger.verification.domain;

/**
 * L3: has the clinical correctness of a value been independently established? Automated text verification
 * can never establish this, so the only value is NOT_ASSESSED. (A future value would require an
 * independent clinical validation source and a deliberate design decision.)
 */
public enum ClinicalValidationState { NOT_ASSESSED }