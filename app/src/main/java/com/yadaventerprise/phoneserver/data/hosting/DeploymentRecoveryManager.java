package com.yadaventerprise.phoneserver.data.hosting;

import android.content.Context;

/** Called by the single ServerService lifecycle to reconcile persisted deployments on startup. */
public final class DeploymentRecoveryManager {

    private static volatile DeploymentRecoveryManager instance;

    private final Context app;
    private final DeploymentManager manager;

    private DeploymentRecoveryManager(Context context) {
        this.app = context.getApplicationContext();
        DeploymentStorage storage = DeploymentStorage.get(app);
        DeploymentLogger logger = DeploymentLogger.forContext(app);
        this.manager = new DeploymentManager(app, storage, logger);
    }

    public static DeploymentRecoveryManager get(Context context) {
        if (instance == null) {
            synchronized (DeploymentRecoveryManager.class) {
                if (instance == null) instance = new DeploymentRecoveryManager(context);
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public DeploymentManager manager() {
        return manager;
    }

    /** Reconciles in-flight and backend deployments after app restart. */
    public int recover() {
        int before = manager.storage().list().size();
        manager.recover();
        return before;
    }
}
