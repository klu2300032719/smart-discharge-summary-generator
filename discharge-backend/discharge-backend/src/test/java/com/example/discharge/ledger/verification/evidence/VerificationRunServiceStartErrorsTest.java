package com.example.discharge.ledger.verification.evidence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.discharge.ledger.verification.domain.VerificationTriggerType;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
import com.example.discharge.ledger.verification.service.*;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/** How VerificationRunService classifies failures of the run-creation/recovery step (pure unit test, no database). */
class VerificationRunServiceStartErrorsTest {

    VerificationRunRecorder recorder = mock(VerificationRunRecorder.class);
    VerificationSnapshotLoader loader = mock(VerificationSnapshotLoader.class);
    VerificationRunService service;

    @BeforeEach
    void setUp() {
        EvidenceRuleConfig cfg = EvidenceRuleConfig.defaults();
        service = new VerificationRunService(recorder, loader, EvidenceRules.ruleSet(cfg), cfg, Clock.systemUTC(), Duration.ofMinutes(15));
    }

    private void startThrows(RuntimeException e) {
        org.mockito.Mockito.doThrow(e).when(recorder).start(anyString(), any(), anyString(), anyString(), anyString(), anyString(), any());
    }

    private VerificationAlreadyRunningException expectAlreadyRunning() {
        return assertThrows(VerificationAlreadyRunningException.class,
                () -> service.run("case-1", VerificationTriggerType.MANUAL, "t"));
    }

    private void assertNothingElseHappened() {
        verify(recorder, never()).fail(anyString(), anyString());
        org.mockito.Mockito.verifyNoInteractions(loader); // never got as far as reading facts
    }

    @Test
    void optimisticLockFailureWhileRecoveringAnAbandonedRunMeansAlreadyRunning() {
        startThrows(new ObjectOptimisticLockingFailureException("VerificationRunEntity", "old-run"));
        when(recorder.activeRunId("case-1")).thenReturn(Optional.of("winner-run"));
        assertEquals("winner-run", expectAlreadyRunning().activeRunId());
        assertNothingElseHappened();
    }

    @Test
    void lockWaitAndDeadlockFailuresMeanAlreadyRunning() {
        startThrows(new CannotAcquireLockException("lock wait timeout"));
        when(recorder.activeRunId("case-1")).thenReturn(Optional.empty());
        assertNull(expectAlreadyRunning().activeRunId()); // winner may already have finished
        startThrows(new DeadlockLoserDataAccessException("deadlock", new RuntimeException()));
        expectAlreadyRunning();
        assertNothingElseHappened();
    }

    @Test
    void uniqueViolationWithAnActiveRunStillMeansAlreadyRunning() {
        startThrows(new DataIntegrityViolationException("duplicate active_key"));
        when(recorder.activeRunId("case-1")).thenReturn(Optional.of("other"));
        assertEquals("other", expectAlreadyRunning().activeRunId());
    }

    @Test
    void integrityViolationWithoutAnActiveRunStillMeansUnknownCase() {
        startThrows(new DataIntegrityViolationException("fk_vrun_case"));
        when(recorder.activeRunId("case-1")).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> service.run("case-1", VerificationTriggerType.MANUAL, "t"));
    }

    @Test
    void unrelatedDatabaseAndProgrammingErrorsAreNotMappedToAlreadyRunning() {
        for (RuntimeException e : new RuntimeException[] {
                new QueryTimeoutException("slow query"),
                new IllegalStateException("bug"),
                new NullPointerException("bug")}) {
            startThrows(e);
            RuntimeException thrown = assertThrows(RuntimeException.class,
                    () -> service.run("case-1", VerificationTriggerType.MANUAL, "t"));
            assertSame(e, thrown);
            assertFalse(thrown instanceof VerificationAlreadyRunningException);
        }
        assertNothingElseHappened();
    }
}
