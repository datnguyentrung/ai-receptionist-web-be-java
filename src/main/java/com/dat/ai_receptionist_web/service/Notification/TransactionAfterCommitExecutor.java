package com.dat.ai_receptionist_web.service.Notification;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Registers wake and cache callbacks without borrowing another database connection. */
public final class TransactionAfterCommitExecutor {
    private TransactionAfterCommitExecutor() {}

    public static void afterSuccessfulCommit(Runnable action) {
        afterSuccessfulCommit(null, action);
    }

    public static void afterSuccessfulCommit(String key, Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()) {
            action.run();
            return;
        }
        if (key != null && TransactionSynchronizationManager.getSynchronizations().stream()
                .anyMatch(sync -> sync instanceof CommitCallback existing && key.equals(existing.key()))) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new CommitCallback(key, action));
    }

    private record CommitCallback(String key, Runnable action) implements TransactionSynchronization {
        @Override
        public void afterCommit() {
            action.run();
        }
    }
}
