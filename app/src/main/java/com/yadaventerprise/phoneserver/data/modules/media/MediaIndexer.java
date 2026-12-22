package com.yadaventerprise.phoneserver.data.modules.media;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONObject;

/** Rebuilds the Media Server index from the existing FileStore catalogue. */
public final class MediaIndexer {

    private MediaIndexer() {
    }

    public static JSONObject scan(Context context, String projectId, int maxItems) throws Exception {
        Context app = context.getApplicationContext();
        MediaServerStore store = MediaServerStore.get(app);
        int cap = Math.max(MediaServerConfig.MIN_ITEMS,
                Math.min(MediaServerConfig.MAX_ITEMS, maxItems));
        List<Records.ProjectRecord> projects = new ArrayList<>();
        if (projectId == null || projectId.trim().isEmpty()) {
            projects.addAll(ProjectStore.list(app));
        } else {
            projects.add(ProjectStore.require(app, projectId.trim()));
        }
        long now = System.currentTimeMillis();
        Map<String, MediaIndexEntry> deduped = new LinkedHashMap<>();
        int playable = 0;
        for (Records.ProjectRecord project : projects) {
            List<Records.FileRecord> files;
            try {
                files = FileStore.listAll(app, project.id);
            } catch (Exception ignored) {
                continue;
            }
            for (Records.FileRecord file : files) {
                String mime = MediaServerPolicy.mimeFor(file.originalName, file.mimeType);
                if (mime.isEmpty()) continue;
                playable++;
                MediaIndexEntry entry = MediaIndexEntry.create(project.id, file.id,
                        file.originalName, mime, file.sizeBytes, file.checksum, now);
                if (!entry.fileId.isEmpty()) deduped.putIfAbsent(entry.fileId, entry);
            }
        }
        List<MediaIndexEntry> entries = new ArrayList<>(deduped.values());
        entries.sort((a, b) -> a.name.toLowerCase(Locale.US).compareTo(b.name.toLowerCase(Locale.US)));
        boolean truncated = entries.size() > cap;
        if (truncated) entries = new ArrayList<>(entries.subList(0, cap));
        store.saveIndex(entries);

        JSONObject result = new JSONObject();
        result.put("scannedProjects", projects.size());
        result.put("playableFiles", playable);
        result.put("indexed", entries.size());
        result.put("truncated", truncated);
        return result;
    }
}
