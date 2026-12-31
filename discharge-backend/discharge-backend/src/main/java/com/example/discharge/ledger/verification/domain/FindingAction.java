package com.example.discharge.ledger.verification.domain;

/** What happened to a finding. Human actions need a CLINICIAN actor; system actions use the SYSTEM role. */
public enum FindingAction {
    DETECTED(FindingStatus.OPEN, true, false),
    ACKNOWLEDGED(FindingStatus.ACKNOWLEDGED, false, false),
    CONFIRMED(FindingStatus.CONFIRMED_ISSUE, false, true),
    DISMISSED(FindingStatus.DISMISSED, false, true),
    REOPENED(FindingStatus.OPEN, false, true),
    NO_LONGER_DETECTED(FindingStatus.NO_LONGER_DETECTED, true, true);

    private final FindingStatus resultingStatus;
    private final boolean systemAction;
    private final boolean reasonRequired;

    FindingAction(FindingStatus resultingStatus, boolean systemAction, boolean reasonRequired) {
        this.resultingStatus = resultingStatus;
        this.systemAction = systemAction;
        this.reasonRequired = reasonRequired;
    }

    public FindingStatus resultingStatus() { return resultingStatus; }

    public boolean systemAction() { return systemAction; }

    public boolean reasonRequired() { return reasonRequired; }
}