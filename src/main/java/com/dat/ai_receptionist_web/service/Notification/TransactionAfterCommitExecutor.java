package com.dat.ai_receptionist_web.service.Notification;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Registers wake and cache callbacks without borrowing another database connection. */
public final class TransactionAfterCommitExecutor {
    private TransactionAfterCommitExecutor() {}

    public static void afterSuccessfulCommit(Runnable action) {
        afterSuccessfulCommit(null, action);
    }

    public static boolean isKeyRegistered(String key) {
        if (key == null
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        return TransactionSynchronizationManager.getSynchronizations().stream()
                .anyMatch(sync -> sync instanceof CommitCallback existing && key.equals(existing.key()));
    }

    public static void afterSuccessfulCommit(String key, Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()) {
            action.run();
            return;
        }
        if (isKeyRegistered(key)) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new CommitCallback(key, action));
    }

    public static void afterRollback(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new RollbackCallback(action));
    }

    private record CommitCallback(String key, Runnable action) implements TransactionSynchronization {
        @Override
        public void afterCommit() {
            action.run();
        }
    }

    private record RollbackCallback(Runnable action) implements TransactionSynchronization {
        @Override
        public void afterCompletion(int status) {
            if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                action.run();
            }
        }
    }
}
