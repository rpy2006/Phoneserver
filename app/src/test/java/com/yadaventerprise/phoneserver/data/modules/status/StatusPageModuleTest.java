package com.yadaventerprise.phoneserver.data.modules.status;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class StatusPageModuleTest {

    @Before
    public void setUp() {
        StatusPageStore.reset();
    }

    @Test
    public void resolvesOperationalDegradedAndOutage() {
        assertEquals(StatusPageCollector.STATUS_OUTAGE,
                StatusPageCollector.resolveStatus("offline", 0));
        assertEquals(StatusPageCollector.STATUS_OUTAGE,
                StatusPageCollector.resolveStatus("critical", 0));
        assertEquals(StatusPageCollector.STATUS_DEGRADED,
                StatusPageCollector.resolveStatus("healthy", 1));
        assertEquals(StatusPageCollector.STATUS_DEGRADED,
                StatusPageCollector.resolveStatus("degraded", 0));
        assertEquals(StatusPageCollector.STATUS_OPERATIONAL,
                StatusPageCollector.resolveStatus("healthy", 0));
    }

    @Test
    public void configClampsBoundsAndSanitizesTitle() throws Exception {
        StatusPageConfig config = StatusPageConfig.fromJson(new org.json.JSONObject()
                .put("publicVisible", false)
                .put("title", "<script>alert(1)</script> Status")
                .put("refreshSeconds", 1)
                .put("sampleIntervalSeconds", 999999)
                .put("maxSamples", 4)
                .put("maxIncidents", 9999));
        assertFalse(config.publicVisible);
        assertTrue(config.title.length() <= 80);
        assertEquals(StatusPageConfig.MIN_REFRESH_SECONDS, config.refreshSeconds);
        assertEquals(StatusPageConfig.MAX_SAMPLE_INTERVAL_SECONDS, config.sampleIntervalSeconds);
        assertEquals(StatusPageConfig.MIN_SAMPLES, config.maxSamples);
        assertEquals(StatusPageConfig.MAX_INCIDENTS, config.maxIncidents);

        StatusPageConfig copy = StatusPageConfig.copy(config);
        assertEquals(config.title, copy.title);
        assertEquals(config.refreshSeconds, copy.refreshSeconds);
    }

    @Test
    public void samplesAreThrottledAndBounded() throws Exception {
        StatusPageStore store = StatusPageStore.get(RuntimeEnvironment.getApplication());
        StatusSample sample = new StatusSample();
        sample.time = 1000;
        sample.status = StatusPageCollector.STATUS_OPERATIONAL;
        sample.healthScore = 95;
        assertTrue(store.recordSample(sample, 1000));
        assertFalse(store.recordSample(sample, 1000 + 299_000));
        assertTrue(store.recordSample(sample, 1000 + 301_000));
        assertEquals(2, store.samples(10).size());
        assertEquals(1, store.samples(1).size());
        store.clearHistory();
        assertTrue(store.samples(10).isEmpty());
    }

    @Test
    public void incidentsOpenAndResolve() throws Exception {
        StatusPageStore store = StatusPageStore.get(RuntimeEnvironment.getApplication());
        StatusIncident incident = StatusIncident.create("inc-1", 1000,
                "Storage token=SECRET", "detail", StatusIncident.SEVERITY_WARNING);
        assertFalse(incident.title.contains("SECRET"));
        assertTrue(incident.isOpen());
        assertEquals(StatusIncident.SEVERITY_WARNING, incident.severity);
        store.addIncident(incident);
        assertEquals(1, store.incidents(10).size());
        assertEquals(StatusPageCollector.STATUS_DEGRADED,
                StatusPageCollector.resolveStatus("healthy", store.incidents(10).size()));

        StatusIncident resolved = store.resolveIncident("inc-1", 2000);
        assertTrue(resolved != null && !resolved.isOpen());
        assertEquals(2000, resolved.resolvedAt);
        assertEquals(null, store.resolveIncident("inc-1", 3000));
    }

    @Test
    public void collectorProducesBoundedAggregateSnapshot() {
        StatusPageStore.reset();
        StatusSnapshot snapshot = StatusPageCollector.collect(RuntimeEnvironment.getApplication());
        assertNotNull(snapshot);
        assertTrue(snapshot.healthScore >= 0 && snapshot.healthScore <= 100);
        assertTrue(snapshot.services.size() >= 5);
        assertTrue(snapshot.warnings.size() <= 10);
        assertEquals("outage", StatusPageCollector.normalizeStatus("OUTAGE"));
        assertEquals("operational", StatusPageCollector.normalizeStatus("bogus"));
    }

    @Test
    public void rendererEscapesHtmlAndNeverIncludesSecrets() {
        StatusSnapshot snapshot = new StatusSnapshot();
        snapshot.status = StatusPageCollector.STATUS_DEGRADED;
        snapshot.healthScore = 72;
        snapshot.uptimeMillis = 3_600_000;
        snapshot.warnings.add("<img src=x onerror=alert(1)> token=TOP_SECRET");
        snapshot.services.add(new StatusSnapshot.ServiceCheck("Web server", "operational"));

        StatusPageConfig config = StatusPageConfig.copy(null);
        config.title = "My <Status> Page";
        List<StatusSample> samples = new ArrayList<>();
        StatusSample sample = new StatusSample();
        sample.time = 1000;
        sample.status = StatusPageCollector.STATUS_DEGRADED;
        samples.add(sample);

        List<StatusIncident> incidents = new ArrayList<>();
        incidents.add(StatusIncident.create("id-1", 1000, "Brief <outage>", "api_key=SECRET_VALUE",
                StatusIncident.SEVERITY_CRITICAL));

        String html = StatusPageRenderer.render(snapshot, config, samples, incidents);
        assertTrue(html.contains("My &lt;Status&gt; Page"));
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"));
        assertFalse(html.contains("onerror=alert(1)>"));
        assertFalse(html.contains("SECRET_VALUE"));
        assertTrue(html.contains("Partial degradation"));
        assertTrue(html.contains("prefers-color-scheme:dark"));
        assertTrue(html.contains("http-equiv=\"refresh\""));
    }
}
