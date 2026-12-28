package com.example.discharge.ledger.domain;

/** Verification status. Every fact starts UNVERIFIED; only a clinician can APPROVE or REJECT. */
public enum FactStatus { UNVERIFIED, FLAGGED, APPROVED, REJECTED }
