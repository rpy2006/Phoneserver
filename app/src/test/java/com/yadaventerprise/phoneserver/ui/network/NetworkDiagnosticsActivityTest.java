package com.yadaventerprise.phoneserver.ui.network;

import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NetworkDiagnosticsActivityTest {

    @Test
    public void formatsObservedResultStatusesAndSummary() throws Exception {
        JSONArray results = new JSONArray();
        results.put(result("dns", "127.0.0.1", "pass", "1 address(es): 127.0.0.1", "", 12, 1000L));
        results.put(result("port", "127.0.0.1:9", "fail", "", "connection refused", 21, 1001L));
        results.put(result("ping", "192.168.1.1", "error", "", "no route", 30, 1002L));

        String summary = NetworkDiagnosticsActivity.formatSummary(results);
        assertTrue(summary.contains("3 checks · 1 pass · 1 fail · 1 error"));
        assertTrue(summary.contains("63 ms of measured check time"));

        JSONObject first = results.optJSONObject(0);
        assertTrue(NetworkDiagnosticsActivity.title(first).contains("DNS"));
        assertTrue(NetworkDiagnosticsActivity.title(first).contains("127.0.0.1"));
        String detail = NetworkDiagnosticsActivity.formatResult(first);
        assertTrue(detail.contains("PASS · 12 ms"));
        assertTrue(detail.contains("127.0.0.1"));
    }

    private static JSONObject result(String type, String target, String status,
                                     String detail, String error, long millis, long checkedAt)
            throws Exception {
        JSONObject json = new JSONObject();
        json.put("type", type);
        json.put("target", target);
        json.put("status", status);
        json.put("detail", detail);
        json.put("error", error);
        json.put("durationMillis", millis);
        json.put("checkedAt", checkedAt);
        return json;
    }
}
