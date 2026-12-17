package com.yadaventerprise.phoneserver.data.network.ddns;

public interface DdnsProvider {
    String id();
    String label();
    /** Build HTTPS URL to call for update. May include query params; secrets must not be logged. */
    String buildUpdateUrl(DdnsConfig config, String ip) throws Exception;
}
