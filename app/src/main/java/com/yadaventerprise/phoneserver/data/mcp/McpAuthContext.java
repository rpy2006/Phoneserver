package com.yadaventerprise.phoneserver.data.mcp;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Resolved caller for an MCP request. Never derived from model output. */
public final class McpAuthContext {
    public final String actor;
    public final String ownerId;
    public final String projectId;
    public final Set<String> permissions;
    public final boolean canWrite;
    public final boolean admin;
    public final boolean exposeDestructiveTools;

    public McpAuthContext(String actor, String ownerId, String projectId,
                          Set<String> permissions, boolean canWrite, boolean admin,
                          boolean exposeDestructiveTools) {
        this.actor = actor == null ? "anonymous" : actor;
        this.ownerId = ownerId == null ? "" : ownerId;
        this.projectId = projectId == null || projectId.isEmpty() ? null : projectId;
        this.permissions = permissions == null ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(permissions));
        this.canWrite = canWrite;
        this.admin = admin;
        this.exposeDestructiveTools = exposeDestructiveTools;
    }

    public boolean can(String permission) {
        return admin || (permission != null && permissions.contains(permission));
    }
}
