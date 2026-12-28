package com.example.discharge.ledger.domain;

/** Why a revision row exists. Revisions are append-only. */
public enum RevisionAction { EXTRACTED, MANUAL_ENTRY, CORRECTED, APPROVED, REJECTED, FLAGGED, REOPENED }
